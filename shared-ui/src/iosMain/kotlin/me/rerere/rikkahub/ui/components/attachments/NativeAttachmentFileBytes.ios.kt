@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import kotlinx.cinterop.readBytes
import platform.Foundation.NSFileManager

/** Reads a file through NSData and copies its immutable native buffer into Kotlin-owned memory. */
internal fun readAttachmentFileBytes(path: String): ByteArray? {
    val data = NSFileManager.defaultManager.contentsAtPath(path) ?: return null
    return readAttachmentDataBytes(data)
}

internal fun readAttachmentDataBytes(data: platform.Foundation.NSData): ByteArray? {
    if (data.length == 0uL || data.length > Int.MAX_VALUE.toULong()) return null
    return data.bytes?.readBytes(data.length.toInt())
}
