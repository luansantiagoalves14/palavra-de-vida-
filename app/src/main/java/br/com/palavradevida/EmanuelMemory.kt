package br.com.palavradevida

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Closeable
import java.util.UUID

data class EmanuelMemoryEntry(
    val id: Long,
    val category: String,
    val key: String,
    val value: String,
    val createdAt: Long,
    val updatedAt: Long
)

class EmanuelMemory(context: Context) : Closeable {

    private val helper = MemoryDatabase(context.applicationContext)

    @Synchronized
    fun remember(
        key: String,
        value: String,
        category: String = "general"
    ): Boolean {
        if (key.isBlank() || value.isBlank()) return false
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("memory_key", key.trim())
            put("memory_value", value)
            put("category", category)
            put("created_at", now)
            put("updated_at", now)
        }
        return try {
            helper.writableDatabase.insertWithOnConflict(
                "memories", null, values, SQLiteDatabase.CONFLICT_REPLACE
            ) != -1L
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Salva mensagens de USER e EMANUEL na mesma memória SQLite,
     * independentemente de o aplicativo estar online ou offline.
     */
    @Synchronized
    fun saveChatMessage(role: String, content: String): Boolean {
        val normalizedRole = role.trim().uppercase()
        if (normalizedRole != "USER" && normalizedRole != "EMANUEL") return false
        if (content.isBlank()) return false

        val now = System.currentTimeMillis()
        val uniqueKey = "chat_${now}_${UUID.randomUUID()}"
        val values = ContentValues().apply {
            put("memory_key", uniqueKey)
            put("memory_value", "$normalizedRole\n$content")
            put("category", "chat")
            put("created_at", now)
            put("updated_at", now)
        }
        return try {
            helper.writableDatabase.insertOrThrow("memories", null, values) != -1L
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun recall(key: String): EmanuelMemoryEntry? {
        val cursor = helper.readableDatabase.query(
            "memories", null, "memory_key = ?", arrayOf(key.trim()),
            null, null, null
        )
        cursor.use {
            if (!it.moveToFirst()) return null
            return EmanuelMemoryEntry(
                id = it.getLong(it.getColumnIndexOrThrow("id")),
                key = it.getString(it.getColumnIndexOrThrow("memory_key")),
                value = it.getString(it.getColumnIndexOrThrow("memory_value")),
                category = it.getString(it.getColumnIndexOrThrow("category")),
                createdAt = it.getLong(it.getColumnIndexOrThrow("created_at")),
                updatedAt = it.getLong(it.getColumnIndexOrThrow("updated_at"))
            )
        }
    }

    @Synchronized
    fun recallAll(): List<EmanuelMemoryEntry> {
        val result = mutableListOf<EmanuelMemoryEntry>()
        helper.readableDatabase.rawQuery(
            "SELECT * FROM memories ORDER BY updated_at DESC, id DESC", null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    EmanuelMemoryEntry(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        key = cursor.getString(cursor.getColumnIndexOrThrow("memory_key")),
                        value = cursor.getString(cursor.getColumnIndexOrThrow("memory_value")),
                        category = cursor.getString(cursor.getColumnIndexOrThrow("category")),
                        createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
                        updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at"))
                    )
                )
            }
        }
        return result
    }

    @Synchronized
    fun recallByCategory(category: String): List<EmanuelMemoryEntry> {
        val result = mutableListOf<EmanuelMemoryEntry>()
        helper.readableDatabase.query(
            "memories", null, "category = ?", arrayOf(category),
            null, null, "created_at ASC, id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    EmanuelMemoryEntry(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        key = cursor.getString(cursor.getColumnIndexOrThrow("memory_key")),
                        value = cursor.getString(cursor.getColumnIndexOrThrow("memory_value")),
                        category = cursor.getString(cursor.getColumnIndexOrThrow("category")),
                        createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
                        updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at"))
                    )
                )
            }
        }
        return result
    }

    @Synchronized
    fun forget(key: String): Boolean {
        return helper.writableDatabase.delete(
            "memories", "memory_key = ?", arrayOf(key.trim())
        ) > 0
    }

    @Synchronized
    fun forgetCategory(category: String): Int {
        return helper.writableDatabase.delete(
            "memories", "category = ?", arrayOf(category)
        )
    }

    @Synchronized
    fun clear(): Boolean {
        return try {
            helper.writableDatabase.delete("memories", null, null)
            true
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun count(): Int {
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM memories", null
        ).use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    override fun close() {
        helper.close()
    }
}

private class MemoryDatabase(context: Context) :
    SQLiteOpenHelper(context, "emanuel_memory.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                memory_key TEXT NOT NULL UNIQUE,
                memory_value TEXT NOT NULL,
                category TEXT NOT NULL DEFAULT 'general',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE INDEX index_memories_category
            ON memories(category)
            """.trimIndent()
        )
    }

    override fun onUpgrade(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int
    ) {
        // Não apagar memórias existentes.
    }
}
