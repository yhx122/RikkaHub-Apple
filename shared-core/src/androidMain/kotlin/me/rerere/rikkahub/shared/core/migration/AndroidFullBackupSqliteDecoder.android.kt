package me.rerere.rikkahub.shared.core.migration

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.UUID
import me.rerere.rikkahub.shared.core.memory.MemoryFile

/** Decodes a private temporary copy of the supplied backup, never the installed Room database. */
actual object AndroidFullBackupSqliteDecoder {
    private const val MAX_BYTES = 512L * 1024 * 1024
    private const val MAX_ROWS = 100_000
    private const val MAX_CELL_BYTES = 16 * 1024 * 1024
    private const val MAX_TOTAL_TEXT_BYTES = 128L * 1024 * 1024

    actual fun decode(databaseBytes: ByteArray, walBytes: ByteArray?): AndroidFullBackupSqliteDecodeResult {
        if (databaseBytes.isEmpty()) return invalid("backup database is empty")
        if (databaseBytes.size.toLong() > MAX_BYTES || (walBytes?.size?.toLong() ?: 0L) > MAX_BYTES) {
            return invalid("backup database exceeds supported size limits")
        }
        val directory = File(System.getProperty("java.io.tmpdir"), "rikkahub-import-${UUID.randomUUID()}")
        var database: SQLiteDatabase? = null
        return try {
            if (!directory.mkdir()) return invalid("could not create private backup decode directory")
            val dbFile = File(directory, "rikka_hub.db")
            dbFile.writeBytes(databaseBytes)
            if (walBytes != null && walBytes.isNotEmpty()) File(directory, "rikka_hub.db-wal").writeBytes(walBytes)
            database = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val budget = Budget()
            val conversations = readRows(database, "SELECT * FROM conversationentity ORDER BY is_pinned DESC, update_at DESC", budget)
            val nodes = readRows(database, "SELECT * FROM message_node ORDER BY conversation_id, node_index", budget)
            val folders = if (tableExists(database, "conversation_folder")) {
                readRows(database, "SELECT * FROM conversation_folder ORDER BY sort_index, create_at", budget)
            } else {
                emptyList()
            }
            val memoryRows = if (tableExists(database, "memory_file")) {
                readRows(database, "SELECT * FROM memory_file ORDER BY assistant_id, path", budget).map { it.toMemoryRow() }
            } else emptyList()
            val favoriteRows = if (tableExists(database, "favorites")) {
                readRows(database, "SELECT * FROM favorites ORDER BY created_at, id", budget).map { it.toFavoriteRow() }
            } else emptyList()
            if (memoryRows.any { MemoryFile.normalizePath(it.path) == null || it.assistantId.isBlank() || it.content.encodeToByteArray().size > MemoryFile.MAX_BYTES } ||
                memoryRows.map { it.assistantId to it.path }.distinct().size != memoryRows.size
            ) return invalid("backup database contains invalid memory file rows")
            val mappedFavorites = AndroidFullBackupRoomRowsMapper.mapFavorites(favoriteRows)
                ?: return invalid("backup database contains invalid or duplicate favorite rows")
            val mapped = AndroidFullBackupRoomRowsMapper.map(
                conversations = conversations.map { it.toConversation() },
                messageNodes = nodes.map { it.toMessageNode() },
                folders = folders.map { it.toFolder() },
            ) ?: return invalid("backup database contains orphaned nodes or duplicate conversation IDs")
            AndroidFullBackupSqliteDecodeResult.Valid(mapped, memoryRows, mappedFavorites)
        } catch (_: Exception) {
            invalid("backup SQLite database is invalid or exceeds supported limits")
        } finally {
            database?.close()
            directory.deleteRecursively()
        }
    }

    private fun tableExists(database: SQLiteDatabase, table: String): Boolean =
        database.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(table)).use {
            it.moveToFirst()
        }

    private fun readRows(database: SQLiteDatabase, sql: String, budget: Budget): List<SqlRow> {
        val rows = mutableListOf<SqlRow>()
        database.rawQuery(sql, null).use { cursor ->
            val columns = cursor.columnNames
            if (columns.isEmpty() || columns.size > 256) throw IllegalArgumentException("invalid schema")
            while (cursor.moveToNext()) {
                budget.row()
                val values = linkedMapOf<String, JsonElement>()
                columns.forEachIndexed { index, name ->
                    if (values.containsKey(name.lowercase())) throw IllegalArgumentException("duplicate column")
                    values[name.lowercase()] = cursor.readValue(index, budget)
                }
                rows += SqlRow(values)
            }
        }
        return rows
    }

    private fun Cursor.readValue(index: Int, budget: Budget): JsonElement = when (getType(index)) {
        Cursor.FIELD_TYPE_NULL -> JsonNull
        Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(getLong(index))
        Cursor.FIELD_TYPE_FLOAT -> getDouble(index).takeIf { it.isFinite() }?.let(::JsonPrimitive)
            ?: throw IllegalArgumentException("non-finite number")
        Cursor.FIELD_TYPE_STRING -> getString(index).also { budget.text(it.toByteArray(Charsets.UTF_8).size) }.let(::JsonPrimitive)
        Cursor.FIELD_TYPE_BLOB -> throw IllegalArgumentException("unsupported binary column")
        else -> throw IllegalArgumentException("unsupported value")
    }

    private fun SqlRow.toConversation(): OriginalConversationEntityRow {
        val known = setOf("id", "assistant_id", "title", "nodes", "create_at", "update_at", "suggestions", "is_pinned", "custom_system_prompt", "mode_injection_ids", "lorebook_ids", "workspace_cwd", "folder_id", "config", "preview")
        return OriginalConversationEntityRow(
            id = requiredString("id"), assistantId = requiredString("assistant_id"), title = requiredString("title"),
            legacyNodesJson = optionalString("nodes", "[]"), createAtEpochMillis = requiredLong("create_at"),
            updateAtEpochMillis = requiredLong("update_at"), chatSuggestionsJson = optionalString("suggestions", "[]"),
            isPinned = optionalLong("is_pinned", 0) != 0L, customSystemPrompt = optionalString("custom_system_prompt", ""),
            modeInjectionIdsJson = optionalString("mode_injection_ids", "[]"), lorebookIdsJson = optionalString("lorebook_ids", "[]"),
            workspaceCwd = optionalString("workspace_cwd", ""), folderId = optionalString("folder_id", ""),
            configJson = optionalString("config", ""), preview = optionalString("preview", ""),
            unknownFields = JsonObject(values.filterKeys { it !in known }),
        )
    }

    private fun SqlRow.toMessageNode(): OriginalMessageNodeRow {
        val known = setOf("id", "conversation_id", "node_index", "messages", "select_index")
        return OriginalMessageNodeRow(
            id = requiredString("id"), conversationId = requiredString("conversation_id"),
            nodeIndex = requiredLong("node_index").toIntChecked(), messagesJson = requiredString("messages"),
            selectIndex = requiredLong("select_index").toIntChecked(), unknownFields = JsonObject(values.filterKeys { it !in known }),
        )
    }

    private fun SqlRow.toFolder(): AndroidFullBackupFolderRow = AndroidFullBackupFolderRow(
        id = requiredString("id"),
        assistantId = requiredString("assistant_id"),
        name = requiredString("name"),
        sortIndex = optionalLong("sort_index", 0L)!!.toIntChecked(),
        createAt = requiredLong("create_at"),
    )

    private fun SqlRow.toMemoryRow(): AndroidFullBackupMemoryRow = AndroidFullBackupMemoryRow(
        assistantId = requiredString("assistant_id"),
        path = requiredString("path"),
        content = requiredString("content"),
        updatedAt = requiredLong("updated_at"),
    )

    private fun SqlRow.toFavoriteRow(): AndroidFullBackupFavoriteRow {
        val known = setOf("id", "type", "ref_key", "ref_json", "snapshot_json", "meta_json", "created_at", "updated_at")
        return AndroidFullBackupFavoriteRow(
            id = requiredString("id"),
            type = requiredString("type"),
            refKey = requiredString("ref_key"),
            refJson = requiredString("ref_json"),
            snapshotJson = requiredString("snapshot_json"),
            metaJson = optionalString("meta_json", "").let { if (values["meta_json"] == null || values["meta_json"] === JsonNull) null else it },
            createdAt = requiredLong("created_at"),
            updatedAt = requiredLong("updated_at"),
            unknownFields = JsonObject(values.filterKeys { it !in known }),
        )
    }

    private data class SqlRow(val values: Map<String, JsonElement>) {
        fun requiredString(name: String): String {
            val value = values[name] ?: throw IllegalArgumentException("missing $name")
            if (value === JsonNull) throw IllegalArgumentException("missing $name")
            val primitive = value as? JsonPrimitive ?: throw IllegalArgumentException("invalid $name")
            if (!primitive.isString) throw IllegalArgumentException("invalid $name")
            return primitive.content
        }
        fun optionalString(name: String, fallback: String): String {
            val value = values[name] ?: return fallback
            if (value === JsonNull) return fallback
            val primitive = value as? JsonPrimitive ?: throw IllegalArgumentException("invalid $name")
            if (!primitive.isString) throw IllegalArgumentException("invalid $name")
            return primitive.content
        }
        fun requiredLong(name: String): Long = optionalLong(name, null) ?: throw IllegalArgumentException("missing $name")
        fun optionalLong(name: String, fallback: Long?): Long? {
            val value = values[name] ?: return fallback
            if (value === JsonNull) return fallback
            return (value as? JsonPrimitive)?.content?.toLongOrNull() ?: throw IllegalArgumentException("invalid $name")
        }
    }

    private class Budget {
        private var rows = 0
        private var textBytes = 0L
        fun row() { if (++rows > MAX_ROWS) throw IllegalArgumentException("too many rows") }
        fun text(size: Int) {
            if (size > MAX_CELL_BYTES || textBytes + size > MAX_TOTAL_TEXT_BYTES) throw IllegalArgumentException("too much text")
            textBytes += size
        }
    }

    private fun Long.toIntChecked(): Int = takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
        ?: throw IllegalArgumentException("integer overflow")

    private fun invalid(issue: String) = AndroidFullBackupSqliteDecodeResult.Invalid(listOf(issue))
}
