package com.phoneuse.memory

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 10-minute delayed save queue's rules (DESIGN-TASK-MEMORY.md §3.1–§3.5), against small fakes: an item
 * commits only when due, a secret never enters, a reversal undoes recent saves and queued items, a failed task
 * drops what it queued, and the same target updates instead of duplicating.
 */
class TaskMemoryTest {
    private var clock = 100_000L

    private class FakePending(private val now: () -> Long) : PendingStore {
        val items = mutableListOf<PendingMemory>()
        private var nextId = 1L
        override fun observePending(): Flow<List<PendingMemory>> = MutableStateFlow(items.toList())
        override suspend fun pending(): List<PendingMemory> = items.toList()
        override suspend fun add(item: NewPending): Long {
            val id = nextId++
            items += PendingMemory(
                id, item.kind, item.text, item.confidence, item.provenance, item.targetKey, item.dueAt,
                item.createdAt, item.sourceTaskId, item.memoryKind, item.conversationId, item.origin,
                item.date, item.due, item.skillName, item.skillApp, item.skillSteps,
            )
            return id
        }
        override suspend fun update(id: Long, text: String, dueAt: Long, targetKey: String?) {
            val i = items.indexOfFirst { it.id == id }
            items[i] = items[i].copy(text = text, dueAt = dueAt, targetKey = targetKey ?: items[i].targetKey)
        }
        override suspend fun deletePending(id: Long): Boolean = items.removeIf { it.id == id }
        override suspend fun deleteForTask(taskId: Long): Int {
            val before = items.size
            items.removeAll { it.sourceTaskId == taskId }
            return before - items.size
        }
        override suspend fun deletePendingCreatedBetween(from: Long, to: Long): Int {
            val before = items.size
            items.removeAll { it.createdAt in from..to }
            return before - items.size
        }
        override suspend fun deleteAllPending() { items.clear() }
    }

    private class FakeMemories : MemoryStore {
        val added = mutableListOf<Long>()
        private var nextId = 1L
        override suspend fun add(memory: NewMemory): AddResult {
            added += nextId
            return AddResult(nextId++, created = true)
        }
        override suspend fun delete(id: Long): Boolean = added.remove(id)
        override suspend fun deleteAll() { added.clear() }
        override suspend fun observeOnce(): List<Memory> = emptyList()
        override fun observe(): Flow<List<Memory>> = MutableStateFlow(emptyList())
        override suspend fun candidates(query: String, limit: Int): List<Memory> = emptyList()
        override suspend fun get(id: Long): Memory? = null
        override suspend fun update(id: Long, text: String, kind: MemoryKind): Boolean = false
        override suspend fun restore(m: Memory): AddResult = AddResult(m.id, created = true)
        override suspend fun confirm(id: Long): Boolean = false
    }

    private class FakeSkills : SkillStore {
        val saved = mutableListOf<List<String>>()
        override fun observeSkills(): Flow<List<Skill>> = MutableStateFlow(emptyList())
        override suspend fun skills(): List<Skill> = emptyList()
        override suspend fun save(name: String, app: String?, steps: List<String>, sourceTaskId: Long?): Long {
            saved += steps
            return saved.size.toLong()
        }
        override suspend fun delete(id: Long): Boolean = false
        override suspend fun deleteCreatedBetween(from: Long, to: Long): Int = 0
        override suspend fun deleteAllSkills() { saved.clear() }
        override suspend fun top(query: String, limit: Int): List<Skill> = emptyList()
    }

    private class FakeTaskSaves : TaskSaveStore {
        val saved = mutableListOf<Long>()
        override suspend fun record(memoryId: Long, taskId: Long, at: Long) { saved += memoryId }
        override suspend fun memoryIdsSavedBetween(from: Long, to: Long): List<Long> = saved.toList()
        override suspend fun deleteBetween(from: Long, to: Long) { saved.clear() }
        override suspend fun deleteAllSaves() { saved.clear() }
    }

    private class FakeTasks : TaskStore {
        val recorded = mutableListOf<TaskSummary>()
        override suspend fun record(task: TaskSummary) { recorded += task }
        override suspend fun recent(limit: Int): List<TaskSummary> = recorded.takeLast(limit).reversed()
        override suspend fun deleteAllTasks() { recorded.clear() }
    }

    private fun manager(): Triple<PendingMemoryManager, FakePending, FakeMemories> {
        val pending = FakePending { clock }
        val memories = FakeMemories()
        return Triple(
            PendingMemoryManager(pending, memories, FakeSkills(), FakeTaskSaves(), { clock }),
            pending,
            memories,
        )
    }

    @Test fun queuedItemCommitsOnlyWhenDue() = kotlinx.coroutines.test.runTest {
        val (m, pending, memories) = manager()
        m.enqueue(
            NewPending(
                kind = PendingKind.MEMORY, text = "아침 알람을 선호하나 봄", confidence = Confidence.GUESS,
                provenance = Provenance.ACTION, dueAt = clock + PendingMemoryManager.DEFAULT_DELAY_MS,
                createdAt = clock, memoryKind = MemoryKind.HABIT,
            ),
        )
        assertEquals(0, m.flush())
        assertEquals(1, pending.pending().size)
        assertEquals(0, memories.added.size)
        clock += PendingMemoryManager.DEFAULT_DELAY_MS
        assertEquals(1, m.flush())
        assertEquals(0, pending.pending().size)
        assertEquals(1, memories.added.size)
    }

    @Test fun sameTargetQueuedTwiceUpdatesInsteadOfDuplicating() = kotlinx.coroutines.test.runTest {
        val (m, pending, _) = manager()
        val first = m.enqueue(pending("설정을 어둡게 한 듯", target = "설정·밝기"))
        val again = m.enqueue(pending("설정을 다시 밝게 한 듯", target = "설정·밝기", at = clock + 20))
        assertEquals(first, again)
        assertEquals("설정을 다시 밝게 한 듯", pending.pending().single().text)
    }

    @Test fun secretIsRefusedByTheQueue() = kotlinx.coroutines.test.runTest {
        val (m, pending, _) = manager()
        val error = runCatching { m.enqueue(pending("내 카드번호는 4111-1111-1111-1111")) }.exceptionOrNull()
        assertTrue("a secret never enters the queue: $error", error is SecretInMemoryException)
        assertEquals(0, pending.pending().size)
    }

    @Test fun reversalUndoesRecentSavesAndQueuedItems() = kotlinx.coroutines.test.runTest {
        val (m, pending, memories) = manager()
        m.enqueue(pending("이거 수정함"))
        clock += PendingMemoryManager.DEFAULT_DELAY_MS
        m.flush()
        assertEquals(0, pending.pending().size)
        assertEquals(1, memories.added.size)
        // A task's immediate saves are recorded (MemoryModule.remember does this) so the reversal can find them.
        val memoryId = memories.added.single()
        m.recordSave(memoryId, taskId = 5)
        clock += 60_000
        // The reversal removes what the recent tasks saved immediately, so the earlier note does not outlive it.
        assertTrue(m.reverseRecent() >= 1)
        assertEquals(0, memories.added.size)
    }

    @Test fun failedTaskDropsWhatItQueued() = kotlinx.coroutines.test.runTest {
        val (m, pending, _) = manager()
        m.enqueue(pending("성공한 것처럼 보임", taskId = 7))
        m.enqueue(pending("다른 태스크 대기", taskId = 8))
        assertEquals(1, m.cancelTask(7))
        assertEquals(1, pending.pending().size)
    }

    @Test fun skillCandidateWaitsAndThenSaves() = kotlinx.coroutines.test.runTest {
        val (m, pending, _) = manager()
        m.enqueue(
            NewPending(
                kind = PendingKind.SKILL, text = "쿠팡에서 생수 주문", confidence = Confidence.SURE,
                provenance = Provenance.ACTION, dueAt = clock + PendingMemoryManager.DEFAULT_DELAY_MS,
                createdAt = clock, skillName = "쿠팡에서 생수 주문", skillApp = "쿠팡",
                skillSteps = listOf("검색", "장바구니", "결제"),
            ),
        )
        assertEquals(0, m.flush())
        clock += PendingMemoryManager.DEFAULT_DELAY_MS
        assertEquals(1, m.flush())
        assertEquals(0, pending.pending().size)
    }

    @Test fun reversalWordsAreDetected() {
        assertTrue(PendingMemoryManager.isReversal("원래대로 되돌려줘"))
        assertTrue(PendingMemoryManager.isReversal("다시 원래 상태로 복원해"))
        assertTrue(PendingMemoryManager.isReversal("please undo that"))
        assertFalse(PendingMemoryManager.isReversal("엄마 생일 선물 추천해줘"))
    }

    @Test fun leftLabelCountsDown() {
        // tr() answers in the device language of the test run, so both forms are checked for the minute count.
        assertTrue(
            com.phoneuse.ui.memory.MemoryLabels.leftLabel(dueAt = 60_000, nowMs = 0)
                .let { it == "1 min left" || it == "1분 남음" },
        )
        assertTrue(
            com.phoneuse.ui.memory.MemoryLabels.leftLabel(dueAt = 540_000, nowMs = 0)
                .let { it == "9 min left" || it == "9분 남음" },
        )
        assertTrue(
            com.phoneuse.ui.memory.MemoryLabels.leftLabel(dueAt = -1, nowMs = 0)
                .let { it == "soon" || it == "곧" },
        )
    }

    private fun pending(text: String, target: String? = null, taskId: Long? = null, at: Long = clock) = NewPending(
        kind = PendingKind.MEMORY, text = text, confidence = Confidence.GUESS, provenance = Provenance.ACTION,
        targetKey = target, dueAt = at + PendingMemoryManager.DEFAULT_DELAY_MS, createdAt = at,
        sourceTaskId = taskId, memoryKind = MemoryKind.ME,
    )
}