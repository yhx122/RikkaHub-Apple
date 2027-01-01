package me.rerere.rikkahub.shared.core.migration

sealed interface AndroidFullBackupSqliteDecodeResult {
    data class Valid(val conversations: List<AndroidFullBackupConversationRows>) : AndroidFullBackupSqliteDecodeResult
    data class Invalid(val issues: List<String>) : AndroidFullBackupSqliteDecodeResult
}

/** Reads the app-owned Android Room database snapshot without opening the current app database. */
expect object AndroidFullBackupSqliteDecoder {
    fun decode(databaseBytes: ByteArray, walBytes: ByteArray?): AndroidFullBackupSqliteDecodeResult
}
