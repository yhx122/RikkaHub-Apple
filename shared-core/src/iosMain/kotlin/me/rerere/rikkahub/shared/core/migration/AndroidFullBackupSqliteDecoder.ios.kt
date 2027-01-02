@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.shared.core.migration

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSUUID
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dataWithBytes
import me.rerere.rikkahub.shared.core.migration.sqlite.SQLITE_DONE
import me.rerere.rikkahub.shared.core.migration.sqlite.SQLITE_FLOAT
import me.rerere.rikkahub.shared.core.migration.sqlite.SQLITE_INTEGER
import me.rerere.rikkahub.shared.core.migration.sqlite.SQLITE_NULL
import me.rerere.rikkahub.shared.core.migration.sqlite.SQLITE_OPEN_READONLY
import me.rerere.rikkahub.shared.core.migration.sqlite.SQLITE_OPEN_URI
import me.rerere.rikkahub.shared.core.migration.sqlite.SQLITE_ROW
import me.rerere.rikkahub.shared.core.migration.sqlite.SQLITE_TEXT
import me.rerere.rikkahub.shared.core.memory.MemoryFile
import me.rerere.rikkahub.shared.core.migration.sqlite.SQLITE_BLOB
import cnames.structs.sqlite3
import cnames.structs.sqlite3_stmt
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_close_v2
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_column_bytes
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_column_count
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_column_double
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_column_int64
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_column_name
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_column_text
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_column_type
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_db_readonly
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_finalize
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_open_v2
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_prepare_v2
import me.rerere.rikkahub.shared.core.migration.sqlite.sqlite3_step
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads the supplied backup snapshot through Apple's system SQLite. A private temporary directory
 * holds the extracted database/WAL pair; the source ZIP bytes and any application database are
 * never opened or modified. SQLite opens the pair read-only and immutable, so it merges committed
 * WAL frames without creating or checkpointing sidecar files. The temporary directory is removed
 * before this method returns.
 */
actual object AndroidFullBackupSqliteDecoder {
    private const val DEFAULT_MAX_ROWS = 100_000
    private const val DEFAULT_MAX_TOTAL_TEXT_BYTES = 128L * 1024 * 1024
    private const val DEFAULT_MAX_CELL_BYTES = 16 * 1024 * 1024
    private const val DEFAULT_MAX_DATABASE_BYTES = 512L * 1024 * 1024
    private const val DEFAULT_MAX_WAL_BYTES = 512L * 1024 * 1024

    private const val SQLITE_CONVERSATION_TABLE = "conversationentity"
    private const val SQLITE_NODE_TABLE = "message_node"
    private const val READ_ONLY_FLAGS = SQLITE_OPEN_READONLY or SQLITE_OPEN_URI

    actual fun decode(databaseBytes: ByteArray, walBytes: ByteArray?): AndroidFullBackupSqliteDecodeResult =
        decodeBounded(
            databaseBytes,
            walBytes,
            DEFAULT_MAX_ROWS,
            DEFAULT_MAX_TOTAL_TEXT_BYTES,
            DEFAULT_MAX_CELL_BYTES,
            DEFAULT_MAX_DATABASE_BYTES,
            DEFAULT_MAX_WAL_BYTES,
        )

    private fun decodeBounded(
        databaseBytes: ByteArray,
        walBytes: ByteArray?,
        maxRows: Int,
        maxTotalTextBytes: Long,
        maxCellBytes: Int,
        maxDatabaseBytes: Long,
        maxWalBytes: Long,
    ): AndroidFullBackupSqliteDecodeResult {
        if (databaseBytes.isEmpty()) return invalid("backup database is empty")
        if (maxRows <= 0 || maxTotalTextBytes <= 0 || maxCellBytes <= 0 || maxDatabaseBytes <= 0 || maxWalBytes <= 0) {
            return invalid("backup database limits are invalid")
        }
        if (databaseBytes.size.toLong() > maxDatabaseBytes || (walBytes?.size?.toLong() ?: 0L) > maxWalBytes) {
            return invalid("backup database exceeds supported size limits")
        }

        val directory = "${NSTemporaryDirectory().trimEnd('/')}/rikkahub-import-${NSUUID().UUIDString.lowercase()}"
        val databasePath = "$directory/rikka_hub.db"
        val walPath = "$databasePath-wal"
        val manager = NSFileManager.defaultManager
        var database: CPointer<sqlite3>? = null
        var result: AndroidFullBackupSqliteDecodeResult = invalid("backup SQLite database is invalid")

        try {
            check(manager.createDirectoryAtPath(directory, withIntermediateDirectories = false, attributes = null, error = null)) {
                "Could not create private backup decode directory"
            }
            writeExclusive(manager, databasePath, databaseBytes)
            if (walBytes != null && walBytes.isNotEmpty()) writeExclusive(manager, walPath, walBytes)

            val uri = (NSURL.fileURLWithPath(databasePath).absoluteString
                ?: throw BackupSqliteDecodeFailure("backup database path is invalid")) + "?mode=ro&immutable=1"
            memScoped {
                val pointer = alloc<CPointerVar<sqlite3>>()
                val openCode = sqlite3_open_v2(uri.cstr.ptr, pointer.ptr, READ_ONLY_FLAGS, null)
                database = pointer.value
                val openedReadOnly = database?.let { sqlite3_db_readonly(it, "main".cstr.ptr) == 1 } == true
                if (openCode != 0 || database == null || !openedReadOnly) {
                    throw BackupSqliteDecodeFailure("backup SQLite database cannot be opened read-only")
                }
            }

            val budget = DecodeBudget(maxRows, maxTotalTextBytes, maxCellBytes)
            val conversationRows = readRows(database!!, "SELECT * FROM $SQLITE_CONVERSATION_TABLE ORDER BY is_pinned DESC, update_at DESC", budget)
            val nodeRows = readRows(database!!, "SELECT * FROM $SQLITE_NODE_TABLE ORDER BY conversation_id, node_index", budget)
            val hasFolderTable = readRows(
                database!!,
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'conversation_folder'",
                budget,
            ).isNotEmpty()
            val folderRows = if (hasFolderTable) {
                readRows(database!!, "SELECT * FROM conversation_folder ORDER BY sort_index, create_at", budget)
            } else {
                emptyList()
            }
            val hasMemoryTable = readRows(
                database!!,
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'memory_file'",
                budget,
            ).isNotEmpty()
            val memoryRows = if (hasMemoryTable) {
                readRows(database!!, "SELECT * FROM memory_file ORDER BY assistant_id, path", budget).map { it.toMemoryRow() }
            } else emptyList()
            val hasFavoritesTable = readRows(
                database!!,
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'favorites'",
                budget,
            ).isNotEmpty()
            val favoriteRows = if (hasFavoritesTable) {
                readRows(database!!, "SELECT * FROM favorites ORDER BY created_at, id", budget).map { it.toFavoriteRow() }
            } else emptyList()
            if (memoryRows.any { MemoryFile.normalizePath(it.path) == null || it.assistantId.isBlank() || it.content.encodeToByteArray().size > MemoryFile.MAX_BYTES } ||
                memoryRows.map { it.assistantId to it.path }.distinct().size != memoryRows.size
            ) throw BackupSqliteDecodeFailure("backup database contains invalid memory file rows")
            val mappedFavorites = AndroidFullBackupRoomRowsMapper.mapFavorites(favoriteRows)
                ?: throw BackupSqliteDecodeFailure("backup database contains invalid or duplicate favorite rows")
            val mapped = AndroidFullBackupRoomRowsMapper.map(
                conversations = conversationRows.map { it.toConversationEntityRow() },
                messageNodes = nodeRows.map { it.toMessageNodeRow() },
                folders = folderRows.map { it.toFolderRow() },
            ) ?: throw BackupSqliteDecodeFailure("backup database contains orphaned nodes or duplicate conversation IDs")
            result = AndroidFullBackupSqliteDecodeResult.Valid(mapped, memoryRows, mappedFavorites)
        } catch (failure: BackupSqliteDecodeFailure) {
            result = invalid(failure.message ?: "backup SQLite database is invalid")
        } catch (_: Exception) {
            result = invalid("backup SQLite database is invalid or exceeds supported limits")
        } finally {
            database?.let { sqlite3_close_v2(it) }
            if (manager.fileExistsAtPath(directory) && !manager.removeItemAtPath(directory, error = null)) {
                result = invalid("temporary backup database cleanup failed")
            }
        }
        return result
    }

    private fun readRows(database: CPointer<sqlite3>, sql: String, budget: DecodeBudget): List<SqlRow> = memScoped {
        val statementPointer = alloc<CPointerVar<sqlite3_stmt>>()
        val prepareCode = sqlite3_prepare_v2(database, sql.cstr.ptr, -1, statementPointer.ptr, null)
        val statement = statementPointer.value
            ?: throw BackupSqliteDecodeFailure("backup database is missing a required table")
        if (prepareCode != 0) {
            sqlite3_finalize(statement)
            throw BackupSqliteDecodeFailure("backup database schema is not supported")
        }
        try {
            val columns = sqlite3_column_count(statement)
            if (columns !in 1..256) throw BackupSqliteDecodeFailure("backup database schema has an invalid column count")
            val rows = mutableListOf<SqlRow>()
            while (true) {
                when (sqlite3_step(statement)) {
                    SQLITE_ROW -> {
                        budget.addRow()
                        val values = LinkedHashMap<String, JsonElement>(columns)
                        repeat(columns) { index ->
                            val name = sqlite3_column_name(statement, index)?.toKString()
                                ?: throw BackupSqliteDecodeFailure("backup database contains an invalid column name")
                            if (values.put(name.lowercase(), readValue(statement, index, budget)) != null) {
                                throw BackupSqliteDecodeFailure("backup database contains duplicate column names")
                            }
                        }
                        rows += SqlRow(values)
                    }
                    SQLITE_DONE -> break
                    else -> throw BackupSqliteDecodeFailure("backup database could not be read")
                }
            }
            rows
        } finally {
            sqlite3_finalize(statement)
        }
    }

    private fun readValue(statement: CPointer<sqlite3_stmt>, index: Int, budget: DecodeBudget): JsonElement =
        when (sqlite3_column_type(statement, index)) {
            SQLITE_NULL -> JsonNull
            SQLITE_INTEGER -> JsonPrimitive(sqlite3_column_int64(statement, index))
            SQLITE_FLOAT -> {
                val value = sqlite3_column_double(statement, index)
                if (!value.isFinite()) throw BackupSqliteDecodeFailure("backup database contains a non-finite number")
                JsonPrimitive(value)
            }
            SQLITE_TEXT -> {
                val length = sqlite3_column_bytes(statement, index)
                budget.addText(length)
                if (length == 0) JsonPrimitive("") else {
                    val pointer = sqlite3_column_text(statement, index)
                        ?: throw BackupSqliteDecodeFailure("backup database contains invalid text")
                    val text = try {
                        pointer.reinterpret<kotlinx.cinterop.ByteVar>().readBytes(length)
                            .decodeToString(throwOnInvalidSequence = true)
                    } catch (_: Exception) {
                        throw BackupSqliteDecodeFailure("backup database contains invalid UTF-8 text")
                    }
                    JsonPrimitive(text)
                }
            }
            SQLITE_BLOB -> throw BackupSqliteDecodeFailure("backup database contains an unsupported binary column")
            else -> throw BackupSqliteDecodeFailure("backup database contains an unsupported value")
        }

    private fun SqlRow.toConversationEntityRow(): OriginalConversationEntityRow {
        val known = setOf(
            "id", "assistant_id", "title", "nodes", "create_at", "update_at", "suggestions", "is_pinned",
            "custom_system_prompt", "mode_injection_ids", "lorebook_ids", "workspace_cwd", "folder_id", "config", "preview",
        )
        return OriginalConversationEntityRow(
            id = requiredString("id"),
            assistantId = requiredString("assistant_id"),
            title = requiredString("title"),
            legacyNodesJson = optionalString("nodes", "[]"),
            createAtEpochMillis = requiredLong("create_at"),
            updateAtEpochMillis = requiredLong("update_at"),
            chatSuggestionsJson = optionalString("suggestions", "[]"),
            isPinned = optionalLong("is_pinned", 0L) != 0L,
            customSystemPrompt = optionalString("custom_system_prompt", ""),
            modeInjectionIdsJson = optionalString("mode_injection_ids", "[]"),
            lorebookIdsJson = optionalString("lorebook_ids", "[]"),
            workspaceCwd = optionalString("workspace_cwd", ""),
            folderId = optionalString("folder_id", ""),
            configJson = optionalString("config", ""),
            preview = optionalString("preview", ""),
            unknownFields = JsonObject(values.filterKeys { it !in known }),
        )
    }

    private fun SqlRow.toMessageNodeRow(): OriginalMessageNodeRow {
        val known = setOf("id", "conversation_id", "node_index", "messages", "select_index")
        return OriginalMessageNodeRow(
            id = requiredString("id"),
            conversationId = requiredString("conversation_id"),
            nodeIndex = requiredLong("node_index").toIntChecked("node_index"),
            messagesJson = requiredString("messages"),
            selectIndex = requiredLong("select_index").toIntChecked("select_index"),
            unknownFields = JsonObject(values.filterKeys { it !in known }),
        )
    }

    private fun SqlRow.toFolderRow(): AndroidFullBackupFolderRow = AndroidFullBackupFolderRow(
        id = requiredString("id"),
        assistantId = requiredString("assistant_id"),
        name = requiredString("name"),
        sortIndex = optionalLong("sort_index", 0L)!!.toIntChecked("sort_index"),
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
            val value = values[name] ?: throw BackupSqliteDecodeFailure("backup database is missing $name")
            if (value === JsonNull) throw BackupSqliteDecodeFailure("backup database is missing $name")
            val primitive = value as? JsonPrimitive
                ?: throw BackupSqliteDecodeFailure("backup database has an invalid $name value")
            if (!primitive.isString) throw BackupSqliteDecodeFailure("backup database has an invalid $name value")
            return primitive.content
        }

        fun optionalString(name: String, default: String): String {
            val value = values[name] ?: return default
            if (value === JsonNull) return default
            val primitive = value as? JsonPrimitive
                ?: throw BackupSqliteDecodeFailure("backup database has an invalid $name value")
            if (!primitive.isString) throw BackupSqliteDecodeFailure("backup database has an invalid $name value")
            return primitive.content
        }

        fun requiredLong(name: String): Long = optionalLong(name, null)
            ?: throw BackupSqliteDecodeFailure("backup database is missing $name")

        fun optionalLong(name: String, default: Long?): Long? {
            val value = values[name] ?: return default
            if (value === JsonNull) return default
            val primitive = value as? JsonPrimitive
                ?: throw BackupSqliteDecodeFailure("backup database has an invalid $name value")
            return primitive.content.toLongOrNull()
                ?: throw BackupSqliteDecodeFailure("backup database has an invalid $name value")
        }
    }

    private class DecodeBudget(
        private val maxRows: Int,
        private val maxTotalTextBytes: Long,
        private val maxCellBytes: Int,
    ) {
        private var rows = 0
        private var textBytes = 0L

        fun addRow() {
            if (++rows > maxRows) throw BackupSqliteDecodeFailure("backup database contains too many rows")
        }

        fun addText(size: Int) {
            if (size < 0 || size > maxCellBytes || textBytes + size > maxTotalTextBytes) {
                throw BackupSqliteDecodeFailure("backup database text exceeds supported limits")
            }
            textBytes += size.toLong()
        }
    }

    private class BackupSqliteDecodeFailure(message: String) : Exception(message)

    private fun Long.toIntChecked(field: String): Int {
        if (this !in Int.MIN_VALUE..Int.MAX_VALUE) throw BackupSqliteDecodeFailure("backup database has an invalid $field value")
        return toInt()
    }

    private fun writeExclusive(manager: NSFileManager, path: String, bytes: ByteArray) {
        if (manager.fileExistsAtPath(path)) throw BackupSqliteDecodeFailure("temporary backup path already exists")
        val data = if (bytes.isEmpty()) {
            NSData.dataWithBytes(bytes = null, length = 0u)
        } else {
            bytes.usePinned { pinned -> NSData.dataWithBytes(bytes = pinned.addressOf(0), length = bytes.size.toULong()) }
        }
        if (!manager.createFileAtPath(path, contents = data, attributes = null)) {
            throw BackupSqliteDecodeFailure("temporary backup file could not be written")
        }
    }

    private fun invalid(issue: String) = AndroidFullBackupSqliteDecodeResult.Invalid(listOf(issue))
}
