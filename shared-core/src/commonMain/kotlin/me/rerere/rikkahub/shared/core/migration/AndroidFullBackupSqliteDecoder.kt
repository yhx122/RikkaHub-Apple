package me.rerere.rikkahub.shared.core.migration

sealed interface AndroidFullBackupSqliteDecodeResult {
    data class Valid(
        val conversations: List<AndroidFullBackupConversationRows>,
        val memoryFiles: List<AndroidFullBackupMemoryRow> = emptyList(),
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

/** Reads the app-owned Android Room database snapshot without opening the current app database. */
expect object AndroidFullBackupSqliteDecoder {
    fun decode(databaseBytes: ByteArray, walBytes: ByteArray?): AndroidFullBackupSqliteDecodeResult
}
