package me.rerere.rikkahub.ui.components.migration

import androidx.compose.runtime.Composable

/** Platform boundary that asks the user for a destination and writes one complete capsule ZIP. */
fun interface PlatformCapsuleArchiveSaver {
    suspend fun save(suggestedFileName: String, archiveBytes: ByteArray)
}

/** A user canceled the system save destination picker. */
class CapsuleArchiveSaveCancelledException : Exception("Archive save was cancelled")

/** Remembers the platform implementation that presents an explicit user-selected save location. */
@Composable
expect fun rememberPlatformCapsuleArchiveSaver(): PlatformCapsuleArchiveSaver
