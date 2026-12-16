package com.phoneuse.security

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** What kind of sensitive value a vault entry holds. The model sees the kind, never the value. */
enum class SecretKind(val wire: String, private val en: String, private val ko: String) {
    ADDRESS("address", "Address", "주소"),
    CARD("card", "Card", "카드"),
    ACCOUNT("account", "Account", "계좌"),
    ID("id", "ID number", "신분증·번호"),
    OTHER("other", "Other", "기타"),
    ;

    val label: String get() = com.phoneuse.i18n.tr(en, ko)

    companion object {
        fun fromWire(s: String?): SecretKind? = entries.firstOrNull { it.wire == s?.trim()?.lowercase() } ?: entries.firstOrNull { it.name == s?.trim()?.uppercase() }
    }
}

/** How often the app asks before a vault value is filled into a field. */
enum class SecretPolicy(val wire: String, private val en: String, private val ko: String) {
    ASK_EVERY_TIME("ask_every_time", "Ask every time", "매번 확인"),
    ASK_ONCE_PER_TASK("ask_once_per_task", "Ask once per task", "태스크당 한 번"),
    ALLOW("allow", "Allow without asking", "바로 허용"),
    ;

    val label: String get() = com.phoneuse.i18n.tr(en, ko)

    companion object {
        fun fromWire(s: String?): SecretPolicy? = entries.firstOrNull { it.wire == s?.trim()?.lowercase() } ?: entries.firstOrNull { it.name == s?.trim()?.uppercase() }
    }
}

/** A vault entry's metadata; the value stays sealed and is only opened by [SecretVaultStore.value]. */
data class SecretEntry(
    val id: Long,
    val label: String,
    val kind: SecretKind,
    val policy: SecretPolicy,
    val createdAt: Long,
    val lastUsedAt: Long?,
)

/** One use of a vault entry: when, in which app, for which task and target field. */
data class SecretUse(val id: Long, val secretId: Long, val usedAt: Long, val packageName: String?, val taskId: Long?, val target: String?)

/**
 * Encrypted storage for sensitive values (DESIGN-TASK-MEMORY.md §3.4). Separate database from the general memory
 * store, values sealed with [SecretBox] (Android Keystore AES-GCM); listings never decrypt.
 */
interface SecretVaultStore {
    fun observe(): Flow<List<SecretEntry>>
    suspend fun list(): List<SecretEntry>
    suspend fun get(id: Long): SecretEntry?
    suspend fun put(label: String, kind: SecretKind, value: String, policy: SecretPolicy = SecretPolicy.ASK_EVERY_TIME): Long
    suspend fun update(id: Long, label: String, kind: SecretKind, policy: SecretPolicy, value: String? = null): Boolean
    suspend fun delete(id: Long): Boolean
    suspend fun deleteAll()
    /** The decrypted value; null when the entry is gone or cannot be opened. Never log or return this to the model. */
    suspend fun value(id: Long): String?
    suspend fun recordUse(id: Long, packageName: String?, taskId: Long?, target: String?, at: Long = System.currentTimeMillis())
    suspend fun uses(id: Long, limit: Int = 20): List<SecretUse>
}

/** Masked preview for the vault screen: only the last four characters ever show. */
object VaultMask {
    fun of(value: String?): String = when {
        value.isNullOrEmpty() -> "••••"
        value.length <= 4 -> "••••"
        else -> "•••• " + value.takeLast(4)
    }
}

/** [SecretVaultStore] on its own `vault.db`, encrypted with [SecretBox] (Keystore by default). */
class SqliteSecretVault(
    context: Context,
    private val box: SecretBox = KeystoreSecretBox("phoneuse_vault"),
) : SecretVaultStore {
    private val helper = VaultDb(context.applicationContext)
    private val version = MutableStateFlow(0L)

    override fun observe(): Flow<List<SecretEntry>> = version.map { list() }.flowOn(Dispatchers.IO)

    override suspend fun list(): List<SecretEntry> = withContext(Dispatchers.IO) {
        helper.readable.rawQuery("SELECT $COLUMNS FROM secrets ORDER BY created_at DESC, id DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(entry(c)) }
        }
    }

    override suspend fun get(id: Long): SecretEntry? = withContext(Dispatchers.IO) {
        helper.readable.rawQuery("SELECT $COLUMNS FROM secrets WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) entry(c) else null
        }
    }

    override suspend fun put(label: String, kind: SecretKind, value: String, policy: SecretPolicy): Long = write { w ->
        val clean = label.trim().take(60)
        require(clean.isNotEmpty()) { "label required" }
        require(value.isNotEmpty()) { "value required" }
        val sealed = box.seal(value)
        val now = System.currentTimeMillis()
        w.insertOrThrow("secrets", null, ContentValues().apply {
            put("label", clean)
            put("kind", kind.name)
            put("value", sealed)
            put("policy", policy.name)
            put("created_at", now)
        })
    }

    override suspend fun update(id: Long, label: String, kind: SecretKind, policy: SecretPolicy, value: String?): Boolean = write { w ->
        val clean = label.trim().take(60)
        if (clean.isEmpty()) return@write false
        val values = ContentValues().apply {
            put("label", clean)
            put("kind", kind.name)
            put("policy", policy.name)
        }
        if (!value.isNullOrEmpty()) values.put("value", box.seal(value))
        w.update("secrets", values, "id = ?", arrayOf(id.toString())) > 0
    }

    override suspend fun delete(id: Long): Boolean = write { w ->
        w.delete("secret_use", "secret_id = ?", arrayOf(id.toString()))
        w.delete("secrets", "id = ?", arrayOf(id.toString())) > 0
    }

    override suspend fun deleteAll() {
        write { w ->
            w.delete("secret_use", null, null)
            w.delete("secrets", null, null)
        }
    }

    override suspend fun value(id: Long): String? = withContext(Dispatchers.IO) {
        val sealed = helper.readable.rawQuery("SELECT value FROM secrets WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: return@withContext null
        box.open(sealed)
    }

    override suspend fun recordUse(id: Long, packageName: String?, taskId: Long?, target: String?, at: Long) {
        write { w ->
            w.update("secrets", ContentValues().apply { put("last_used_at", at) }, "id = ?", arrayOf(id.toString()))
            w.insertOrThrow("secret_use", null, ContentValues().apply {
                put("secret_id", id)
                put("used_at", at)
                packageName?.let { put("package", it) }
                taskId?.let { put("task_id", it) }
                target?.let { put("target", it.take(80)) }
            })
        }
    }

    override suspend fun uses(id: Long, limit: Int): List<SecretUse> = withContext(Dispatchers.IO) {
        helper.readable.rawQuery(
            "SELECT id, secret_id, used_at, package, task_id, target FROM secret_use WHERE secret_id = ? ORDER BY used_at DESC, id DESC LIMIT ?",
            arrayOf(id.toString(), limit.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        SecretUse(
                            c.getLong(0), c.getLong(1), c.getLong(2), c.getString(3),
                            if (c.isNull(4)) null else c.getLong(4), c.getString(5),
                        ),
                    )
                }
            }
        }
    }

    private fun entry(c: Cursor) = SecretEntry(
        id = c.getLong(0),
        label = c.getString(1),
        kind = SecretKind.entries.firstOrNull { it.name == c.getString(2) } ?: SecretKind.OTHER,
        policy = SecretPolicy.entries.firstOrNull { it.name == c.getString(3) } ?: SecretPolicy.ASK_EVERY_TIME,
        createdAt = c.getLong(4),
        lastUsedAt = if (c.isNull(5)) null else c.getLong(5),
    )

    private suspend fun <T> write(block: (SQLiteDatabase) -> T): T = withContext(Dispatchers.IO) {
        val w = helper.writable
        w.beginTransaction()
        val result = try {
            block(w).also { w.setTransactionSuccessful() }
        } finally {
            w.endTransaction()
        }
        version.update { it + 1 }
        result
    }

    private class VaultDb(context: Context) : SQLiteOpenHelper(context, NAME, null, 1) {
        val readable: SQLiteDatabase get() = readableDatabase
        val writable: SQLiteDatabase get() = writableDatabase

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE secrets (id INTEGER PRIMARY KEY AUTOINCREMENT, label TEXT NOT NULL, kind TEXT NOT NULL, " +
                    "value TEXT NOT NULL, policy TEXT NOT NULL, created_at INTEGER NOT NULL, last_used_at INTEGER)",
            )
            db.execSQL(
                "CREATE TABLE secret_use (id INTEGER PRIMARY KEY AUTOINCREMENT, secret_id INTEGER NOT NULL, " +
                    "used_at INTEGER NOT NULL, package TEXT, task_id INTEGER, target TEXT)",
            )
            db.execSQL("CREATE INDEX idx_secret_use_secret ON secret_use(secret_id)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private companion object {
        const val NAME = "vault.db"
        const val COLUMNS = "id, label, kind, policy, created_at, last_used_at"
    }
}
