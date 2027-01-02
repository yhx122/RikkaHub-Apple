package me.rerere.rikkahub.shared.core.migration

sealed interface AndroidFullBackupSqliteDecodeResult {
    data class Valid(
        val conversations: List<AndroidFullBackupConversationRows>,
        val memoryFiles: List<AndroidFullBackupMemoryRow> = emptyList(),
        /** Original Room favorites are retained for a later platform import step. */
        val favorites: List<AndroidFullBackupFavoriteRow> = emptyList(),
    ) : AndroidFullBackupSqliteDecodeResult
    data class Invalid(val issues: List<String>) : AndroidFullBackupSqliteDecodeResult
}

/** App-owned `memory_file` Room row retained for the Apple memory import step. */
data class AndroidFullBackupMemoryRow(
    val assistantId: String,
    val path: String,
    val content: String,
    val updatedAt: Long,
)

/** App-owned Room favorite record; JSON payloads remain opaque and lossless. */
data class AndroidFullBackupFavoriteRow(
    val id: String,
    val type: String,
    val refKey: String,
    val refJson: String,
    val snapshotJson: String,
    val metaJson: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val unknownFields: kotlinx.serialization.json.JsonObject = kotlinx.serialization.json.JsonObject(emptyMap()),
)

/** Reads the app-owned Android Room database snapshot without opening the current app database. */
expect object AndroidFullBackupSqliteDecoder {
    fun decode(databaseBytes: ByteArray, walBytes: ByteArray?): AndroidFullBackupSqliteDecodeResult
}
