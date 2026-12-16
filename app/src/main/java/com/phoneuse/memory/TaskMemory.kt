package com.phoneuse.memory

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.phoneuse.chat.ChatDb
import com.phoneuse.chat.ConversationSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** What a pending item becomes when its 10-minute delay is over. */
enum class PendingKind { MEMORY, SKILL }

/** Where the fact came from: the user's own words, the task's verified actions, or text read elsewhere (tainted). */
enum class Provenance { USER, ACTION, THIRD_PARTY }

/** One item in the 10-minute delayed save queue (DESIGN-TASK-MEMORY.md §2). */
data class PendingMemory(
    val id: Long,
    val kind: PendingKind,
    val text: String,
    val confidence: Confidence,
    val provenance: Provenance,
    val targetKey: String? = null,
    val dueAt: Long,
    val createdAt: Long,
    val sourceTaskId: Long? = null,
    val memoryKind: MemoryKind = MemoryKind.ME,
    val conversationId: Long? = null,
    val origin: String? = null,
    val date: String? = null,
    val due: String? = null,
    val skillName: String? = null,
    val skillApp: String? = null,
    val skillSteps: List<String> = emptyList(),
)

data class NewPending(
    val kind: PendingKind,
    val text: String,
    val confidence: Confidence = Confidence.GUESS,
    val provenance: Provenance = Provenance.ACTION,
    val targetKey: String? = null,
    val dueAt: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val sourceTaskId: Long? = null,
    val memoryKind: MemoryKind = MemoryKind.ME,
    val conversationId: Long? = null,
    val origin: String? = null,
    val date: String? = null,
    val due: String? = null,
    val skillName: String? = null,
    val skillApp: String? = null,
    val skillSteps: List<String> = emptyList(),
)

/** A repeated procedure learned from a successful task, shown to later tasks as reference material only. */
data class Skill(
    val id: Long,
    val name: String,
    val app: String?,
    val steps: List<String>,
    val sourceTaskId: Long?,
    val createdAt: Long,
)

/** What a finished task did; the next task sees the last one or two as context. */
data class TaskSummary(
    val id: Long,
    val goal: String,
    val status: String,
    val summary: String,
    val conversationId: Long?,
    val startedAt: Long,
    val endedAt: Long,
)

interface PendingStore {
    fun observePending(): Flow<List<PendingMemory>>
    suspend fun pending(): List<PendingMemory>
    suspend fun add(item: NewPending): Long
    suspend fun update(id: Long, text: String, dueAt: Long, targetKey: String?)
    suspend fun deletePending(id: Long): Boolean
    suspend fun deleteForTask(taskId: Long): Int
    suspend fun deletePendingCreatedBetween(from: Long, to: Long): Int
    suspend fun deleteAllPending()
}

interface SkillStore {
    fun observeSkills(): Flow<List<Skill>>
    suspend fun skills(): List<Skill>
    suspend fun save(name: String, app: String?, steps: List<String>, sourceTaskId: Long?): Long
    suspend fun delete(id: Long): Boolean
    suspend fun deleteCreatedBetween(from: Long, to: Long): Int
    suspend fun deleteAllSkills()
    suspend fun top(query: String, limit: Int = 3): List<Skill>
}

interface TaskStore {
    suspend fun record(task: TaskSummary)
    suspend fun recent(limit: Int = 2): List<TaskSummary>
    suspend fun deleteAllTasks()
}

interface TaskSaveStore {
    suspend fun record(memoryId: Long, taskId: Long, at: Long)
    suspend fun memoryIdsSavedBetween(from: Long, to: Long): List<Long>
    suspend fun deleteBetween(from: Long, to: Long)
    suspend fun deleteAllSaves()
}

/**
 * The delayed save queue (DESIGN-TASK-MEMORY.md §3.1–3.5): certain facts go to memory at once, inferred facts and
 * skills wait 10 minutes; a reversal cancels recent queued items and removes memories the recent tasks saved; a
 * failed task cancels what it queued; flush commits due items idempotently and never commits a secret.
 */
class PendingMemoryManager(
    private val pending: PendingStore,
    private val memories: MemoryStore,
    private val skills: SkillStore,
    private val taskSaves: TaskSaveStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    fun observe(): Flow<List<PendingMemory>> = pending.observePending()

    /** Queues [item], merging it into a same-target or same-text pending item (latest wins). */
    suspend fun enqueue(item: NewPending): Long {
        MemorySecrets.refusal(item.text)?.let { throw SecretInMemoryException(it) }
        val existing = pending.pending()
        val match = existing.firstOrNull {
            item.kind == PendingKind.MEMORY && item.targetKey != null && it.kind == PendingKind.MEMORY && it.targetKey == item.targetKey
        } ?: existing.firstOrNull { it.kind == item.kind && MemoryStore.sameText(it.text, item.text) }
        if (match != null) {
            pending.update(match.id, item.text, item.dueAt, item.targetKey ?: match.targetKey)
            return match.id
        }
        return pending.add(item)
    }

    /** Commits every item due at [now]; returns how many were committed. A failure keeps the item for the next flush. */
    suspend fun flush(now: Long = clock()): Int {
        var committed = 0
        for (p in pending.pending().filter { it.dueAt <= now }.sortedBy { it.dueAt }) {
            try {
                if (MemorySecrets.refusal(p.text) != null) {
                    pending.deletePending(p.id)
                    continue
                }
                if (p.kind == PendingKind.MEMORY) {
                    memories.add(NewMemory(p.text, p.memoryKind, p.confidence, p.conversationId, p.origin, p.date, p.due))
                } else if (p.skillSteps.isNotEmpty()) {
                    skills.save(p.skillName?.takeIf { it.isNotBlank() } ?: p.text.take(60), p.skillApp, p.skillSteps, p.sourceTaskId)
                }
                pending.deletePending(p.id)
                committed++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The item stays queued for the next flush; the caller (a run start, app foreground, the
                // periodic flush) reports what was committed.
            }
        }
        return committed
    }

    suspend fun cancel(id: Long): Boolean = pending.deletePending(id)

    /** A failed or cancelled task promotes nothing it queued. */
    suspend fun cancelTask(taskId: Long): Int = pending.deleteForTask(taskId)

    suspend fun recordSave(memoryId: Long, taskId: Long) = taskSaves.record(memoryId, taskId, clock())

    /**
     * A reversal ("원래대로", "되돌려", "undo") cancels what recent tasks queued and removes the memories they saved
     * immediately, so the earlier "fixed it" note does not outlive the undo.
     */
    suspend fun reverseRecent(now: Long = clock(), windowMs: Long = REVERSAL_WINDOW_MS): Int {
        val from = now - windowMs
        var changed = pending.deletePendingCreatedBetween(from, now)
        changed += skills.deleteCreatedBetween(from, now)
        for (id in taskSaves.memoryIdsSavedBetween(from, now)) {
            if (memories.delete(id)) changed++
        }
        taskSaves.deleteBetween(from, now)
        return changed
    }

    companion object {
        private const val TAG = "PendingMemory"
        const val DEFAULT_DELAY_MS = 10 * 60 * 1000L

        /** How far back a reversal reaches: what a task queued or saved inside this window undone (§3.1). */
        const val REVERSAL_WINDOW_MS = 30 * 60 * 1000L

        /** Short reversal phrases, ko/en; matched against the whole request (§3.1). */
        private val REVERSAL = Regex("원래대로|되돌려|되돌리|다시 원래|복원해|undo|revert|put ?it ?back", RegexOption.IGNORE_CASE)

        /** Whether this request's text asks to undo the recent tasks. */
        fun isReversal(text: String): Boolean = REVERSAL.containsMatchIn(text.take(120))
    }
}

/** [PendingStore], [SkillStore], [TaskStore] and [TaskSaveStore] on chat.db (schema v11). */
class SqliteTaskStore(context: Context) : PendingStore, SkillStore, TaskStore, TaskSaveStore {
    private val db = ChatDb.get(context)
    private val version = MutableStateFlow(0L)

    private val stepsCodec = ListSerializer(String.serializer())

    // ---- pending queue ----------------------------------------------------------------------------

    override fun observePending(): Flow<List<PendingMemory>> =
        version.map { readPending("SELECT $PENDING_COLUMNS FROM pending_memories ORDER BY due_at ASC, id ASC") }
            .flowOn(Dispatchers.IO)

    override suspend fun pending(): List<PendingMemory> = withContext(Dispatchers.IO) {
        readPending("SELECT $PENDING_COLUMNS FROM pending_memories ORDER BY due_at ASC, id ASC")
    }

    override suspend fun add(item: NewPending): Long = write { w ->
        w.insertOrThrow("pending_memories", null, ContentValues().apply {
            put("kind", item.kind.name)
            put("text", MemoryStore.clean(item.text))
            put("confidence", item.confidence.name)
            put("provenance", item.provenance.name)
            item.targetKey?.let { put("target_key", it) }
            put("due_at", item.dueAt)
            put("created_at", item.createdAt)
            item.sourceTaskId?.let { put("source_task_id", it) }
            put("memory_kind", item.memoryKind.name)
            item.conversationId?.let { put("conversation_id", it) }
            item.origin?.let { put("origin", it) }
            item.date?.let { put("date", it) }
            item.due?.let { put("due", it) }
            item.skillName?.let { put("skill_name", it) }
            item.skillApp?.let { put("skill_app", it) }
            if (item.skillSteps.isNotEmpty()) put("skill_steps", Json.encodeToString(stepsCodec, item.skillSteps))
        })
    }

    override suspend fun update(id: Long, text: String, dueAt: Long, targetKey: String?) {
        write { w ->
            w.update("pending_memories", ContentValues().apply {
                put("text", MemoryStore.clean(text))
                put("due_at", dueAt)
                if (targetKey != null) put("target_key", targetKey)
            }, "id = ?", arrayOf(id.toString()))
        }
    }

    override suspend fun deletePending(id: Long): Boolean = write { w ->
        w.delete("pending_memories", "id = ?", arrayOf(id.toString())) > 0
    }

    override suspend fun deleteForTask(taskId: Long): Int = write { w ->
        w.delete("pending_memories", "source_task_id = ?", arrayOf(taskId.toString()))
    }

    override suspend fun deletePendingCreatedBetween(from: Long, to: Long): Int = write { w ->
        w.delete("pending_memories", "created_at BETWEEN ? AND ?", arrayOf(from.toString(), to.toString()))
    }

    override suspend fun deleteAllPending() {
        write { w -> w.delete("pending_memories", null, null) }
    }

    private fun readPending(sql: String): List<PendingMemory> =
        db.readable.rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(pending(c)) } }

    private fun pending(c: Cursor) = PendingMemory(
        id = c.getLong(0),
        kind = PendingKind.entries.firstOrNull { it.name == c.getString(1) } ?: PendingKind.MEMORY,
        text = c.getString(2),
        confidence = Confidence.entries.firstOrNull { it.name == c.getString(3) } ?: Confidence.GUESS,
        provenance = Provenance.entries.firstOrNull { it.name == c.getString(4) } ?: Provenance.ACTION,
        targetKey = c.getString(5),
        dueAt = c.getLong(6),
        createdAt = c.getLong(7),
        sourceTaskId = if (c.isNull(8)) null else c.getLong(8),
        memoryKind = MemoryKind.entries.firstOrNull { it.name == c.getString(9) } ?: MemoryKind.ME,
        conversationId = if (c.isNull(10)) null else c.getLong(10),
        origin = c.getString(11),
        date = c.getString(12),
        due = c.getString(13),
        skillName = c.getString(14),
        skillApp = c.getString(15),
        skillSteps = c.getString(16)?.let { raw -> runCatching { Json.decodeFromString(stepsCodec, raw) }.getOrDefault(emptyList()) }.orEmpty(),
    )

    // ---- skills -----------------------------------------------------------------------------------

    override fun observeSkills(): Flow<List<Skill>> =
        version.map { readSkills("SELECT $SKILL_COLUMNS FROM skills ORDER BY created_at DESC, id DESC") }.flowOn(Dispatchers.IO)

    override suspend fun skills(): List<Skill> = withContext(Dispatchers.IO) {
        readSkills("SELECT $SKILL_COLUMNS FROM skills ORDER BY created_at DESC, id DESC")
    }

    override suspend fun save(name: String, app: String?, steps: List<String>, sourceTaskId: Long?): Long = write { w ->
        val clean = MemoryStore.clean(name).take(120)
        val encoded = Json.encodeToString(stepsCodec, steps.map { MemoryStore.clean(it) }.filter { it.isNotEmpty() })
        val existing = w.rawQuery("SELECT id FROM skills WHERE lower(name) = lower(?) LIMIT 1", arrayOf(clean)).use { c ->
            if (c.moveToFirst()) c.getLong(0) else null
        }
        if (existing != null) {
            w.update("skills", ContentValues().apply {
                put("app", app)
                put("steps", encoded)
                put("source_task_id", sourceTaskId)
                put("created_at", System.currentTimeMillis())
            }, "id = ?", arrayOf(existing.toString()))
            existing
        } else {
            w.insertOrThrow("skills", null, ContentValues().apply {
                put("name", clean)
                put("app", app)
                put("steps", encoded)
                put("source_task_id", sourceTaskId)
                put("created_at", System.currentTimeMillis())
            })
        }
    }

    override suspend fun delete(id: Long): Boolean = write { w -> w.delete("skills", "id = ?", arrayOf(id.toString())) > 0 }

    override suspend fun deleteCreatedBetween(from: Long, to: Long): Int = write { w ->
        w.delete("skills", "created_at BETWEEN ? AND ?", arrayOf(from.toString(), to.toString()))
    }

    override suspend fun deleteAllSkills() {
        write { w -> w.delete("skills", null, null) }
    }

    override suspend fun top(query: String, limit: Int): List<Skill> {
        val all = skills()
        if (all.isEmpty()) return emptyList()
        val terms = MemoryText.terms(query)
        if (terms.isEmpty()) return all.take(limit)
        val scored = all.map { s ->
            val hay = (s.name + " " + (s.app ?: "") + " " + s.steps.joinToString(" ")).lowercase()
            s to terms.count { it.lowercase() in hay }
        }.filter { it.second > 0 }.sortedByDescending { it.second }
        return scored.take(limit).map { it.first }
    }

    private fun readSkills(sql: String): List<Skill> =
        db.readable.rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(skill(c)) } }

    private fun skill(c: Cursor) = Skill(
        id = c.getLong(0),
        name = c.getString(1),
        app = c.getString(2),
        steps = runCatching { Json.decodeFromString(stepsCodec, c.getString(3)) }.getOrDefault(emptyList()),
        sourceTaskId = if (c.isNull(4)) null else c.getLong(4),
        createdAt = c.getLong(5),
    )

    // ---- tasks ------------------------------------------------------------------------------------

    override suspend fun record(task: TaskSummary) {
        write { w ->
            w.insertOrThrow("tasks", null, ContentValues().apply {
                put("id", task.id)
                put("goal", task.goal.take(200))
                put("status", task.status)
                put("summary", task.summary.take(2000))
                task.conversationId?.let { put("conversation_id", it) }
                put("started_at", task.startedAt)
                put("ended_at", task.endedAt)
            })
            // Only the last 20 summaries are kept.
            w.execSQL("DELETE FROM tasks WHERE id NOT IN (SELECT id FROM tasks ORDER BY ended_at DESC, id DESC LIMIT 20)")
        }
    }

    override suspend fun recent(limit: Int): List<TaskSummary> = withContext(Dispatchers.IO) {
        db.readable.rawQuery(
            "SELECT id, goal, status, summary, conversation_id, started_at, ended_at FROM tasks ORDER BY ended_at DESC, id DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        TaskSummary(
                            c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
                            if (c.isNull(4)) null else c.getLong(4), c.getLong(5), c.getLong(6),
                        ),
                    )
                }
            }
        }
    }

    override suspend fun deleteAllTasks() {
        write { w -> w.delete("tasks", null, null) }
    }

    // ---- immediate saves of a task (for reversal) --------------------------------------------------

    override suspend fun record(memoryId: Long, taskId: Long, at: Long) {
        write { w ->
            w.insertOrThrow("task_saves", null, ContentValues().apply {
                put("memory_id", memoryId)
                put("task_id", taskId)
                put("saved_at", at)
            })
        }
    }

    override suspend fun memoryIdsSavedBetween(from: Long, to: Long): List<Long> = withContext(Dispatchers.IO) {
        db.readable.rawQuery(
            "SELECT memory_id FROM task_saves WHERE saved_at BETWEEN ? AND ?", arrayOf(from.toString(), to.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
    }

    override suspend fun deleteBetween(from: Long, to: Long) {
        write { w -> w.delete("task_saves", "saved_at BETWEEN ? AND ?", arrayOf(from.toString(), to.toString())) }
    }

    override suspend fun deleteAllSaves() {
        write { w -> w.delete("task_saves", null, null) }
    }

    private suspend fun <T> write(block: (SQLiteDatabase) -> T): T = withContext(Dispatchers.IO) {
        val w = db.writable
        w.beginTransaction()
        val result = try {
            block(w).also { w.setTransactionSuccessful() }
        } finally {
            w.endTransaction()
        }
        version.update { it + 1 }
        result
    }

    private companion object {
        const val PENDING_COLUMNS =
            "id, kind, text, confidence, provenance, target_key, due_at, created_at, source_task_id, " +
                "memory_kind, conversation_id, origin, date, due, skill_name, skill_app, skill_steps"
        const val SKILL_COLUMNS = "id, name, app, steps, source_task_id, created_at"
    }
}
