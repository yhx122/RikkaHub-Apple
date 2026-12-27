package me.rerere.rikkahub.ui.components.migration

import androidx.compose.runtime.Composable

const val MAX_CAPSULE_ATTACHMENT_READ_BYTES = 64L * 1024 * 1024

/** Reads only small, app-private attachment files for capsule export. */
fun interface CapsuleAttachmentByteReader {
    suspend fun read(sourceUrl: String): ByteArray?
}

@Composable
expect fun rememberPlatformCapsuleAttachmentByteReader(): CapsuleAttachmentByteReader
