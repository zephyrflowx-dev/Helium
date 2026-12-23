package com.helium.assistant.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class ChatMessageEntity(
    val id: Long = 0,
    val role: String, // "user" or "assistant"
    val text: String,
    val actionLabel: String? = null,
    val isCloud: Boolean = false,
    val canRetryCloud: Boolean = false,
    val originalUserQuery: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

data class NoteEntity(
    val id: Long = 0,
    val content: String,
    val createdAt: Long = System.currentTimeMillis()
)

class HeliumDb(context: Context) : SQLiteOpenHelper(context, "helium.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                role TEXT NOT NULL,
                text TEXT NOT NULL,
                action_label TEXT,
                is_cloud INTEGER NOT NULL DEFAULT 0,
                can_retry_cloud INTEGER NOT NULL DEFAULT 0,
                original_user_query TEXT,
                timestamp INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                content TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun insertMessage(msg: ChatMessageEntity): Long {
        val cv = ContentValues().apply {
            put("role", msg.role)
            put("text", msg.text)
            put("action_label", msg.actionLabel)
            put("is_cloud", if (msg.isCloud) 1 else 0)
            put("can_retry_cloud", if (msg.canRetryCloud) 1 else 0)
            put("original_user_query", msg.originalUserQuery)
            put("timestamp", msg.timestamp)
        }
        return writableDatabase.insert("messages", null, cv)
    }

    fun getMessages(limit: Int = 200): List<ChatMessageEntity> {
        val list = mutableListOf<ChatMessageEntity>()
        readableDatabase.rawQuery(
            "SELECT id, role, text, action_label, is_cloud, can_retry_cloud, original_user_query, timestamp " +
                "FROM messages ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ChatMessageEntity(
                        id = c.getLong(0),
                        role = c.getString(1),
                        text = c.getString(2),
                        actionLabel = c.getString(3),
                        isCloud = c.getInt(4) == 1,
                        canRetryCloud = c.getInt(5) == 1,
                        originalUserQuery = c.getString(6),
                        timestamp = c.getLong(7)
                    )
                )
            }
        }
        return list.reversed()
    }

    fun clearMessages() {
        writableDatabase.delete("messages", null, null)
    }

    fun saveNote(content: String): Long {
        val cv = ContentValues().apply {
            put("content", content.trim())
            put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insert("notes", null, cv)
    }

    fun searchNotes(query: String): List<NoteEntity> {
        val list = mutableListOf<NoteEntity>()
        val q = query.trim()
        val cursor = if (q.isEmpty()) {
            readableDatabase.rawQuery(
                "SELECT id, content, created_at FROM notes ORDER BY created_at DESC LIMIT 20",
                null
            )
        } else {
            val words = q.split(Regex("\\s+")).filter { it.length >= 2 }
            if (words.isEmpty()) {
                readableDatabase.rawQuery(
                    "SELECT id, content, created_at FROM notes WHERE content LIKE ? ORDER BY created_at DESC LIMIT 10",
                    arrayOf("%$q%")
                )
            } else {
                val where = words.joinToString(" OR ") { "content LIKE ?" }
                val args = words.map { "%$it%" }.toTypedArray()
                readableDatabase.rawQuery(
                    "SELECT id, content, created_at FROM notes WHERE $where ORDER BY created_at DESC LIMIT 10",
                    args
                )
            }
        }
        cursor.use { c ->
            while (c.moveToNext()) {
                list.add(NoteEntity(id = c.getLong(0), content = c.getString(1), createdAt = c.getLong(2)))
            }
        }
        return list
    }

    fun deleteNote(id: Long) {
        writableDatabase.delete("notes", "id = ?", arrayOf(id.toString()))
    }
}
