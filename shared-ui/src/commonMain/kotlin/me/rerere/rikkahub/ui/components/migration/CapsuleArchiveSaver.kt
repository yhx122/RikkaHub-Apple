package me.rerere.rikkahub.ui.components.migration

import androidx.compose.runtime.Composable

/** Platform boundary that asks the user for a destination and writes one complete capsule ZIP. */
fun interface PlatformCapsuleArchiveSaver {
    suspend fun save(suggestedFileName: String, archiveBytes: ByteArray)
}

/** A user canceled the system save destination picker. */
class CapsuleArchiveSaveCancelledException : Exception("Archive save was cancelled")

internal fun capsuleArchiveSuggestedFileName(value: String): String {
    val leaf = value.substringAfterLast('/').substringAfterLast('\\')
    val safe = buildString { leaf.forEach { char ->
        append(if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char == '.' || char == '_' || char == '-') char else '_')
    } }.trim('.')
    if (safe.isBlank()) return "conversation-capsule.zip"
    val bounded = safe.take(160)
    return if (bounded.endsWith(".zip", ignoreCase = true)) bounded else "${bounded.take(156)}.zip"
}

/** Remembers the platform implementation that presents an explicit user-selected save location. */
@Composable
expect fun rememberPlatformCapsuleArchiveSaver(): PlatformCapsuleArchiveSaver
