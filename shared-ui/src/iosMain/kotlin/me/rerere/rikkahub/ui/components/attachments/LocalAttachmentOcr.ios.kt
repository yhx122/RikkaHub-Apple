@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.document.StagedImageAttachment
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Vision.VNImageRequestHandler
import platform.Vision.VNRecognizeTextRequest
import platform.Vision.VNRecognizedText
import platform.Vision.VNRecognizedTextObservation
import platform.Vision.VNRequestTextRecognitionLevelAccurate

/**
 * Runs on-device OCR for an image already copied into this app's private attachment store.
 * Returns recognized text (possibly empty); returns null for invalid, inaccessible, or unreadable input.
 * This deliberately does not accept security-scoped external URLs or arbitrary file:// paths.
 */
object LocalAttachmentOcr {
    suspend fun recognize(uri: String): String? = withContext(Dispatchers.Default) {
        try {
            val fileUrl = NSURL.URLWithString(uri) ?: return@withContext null
            if (!fileUrl.isFileURL() || fileUrl.host != null || fileUrl.query != null || fileUrl.fragment != null) {
                return@withContext null
            }
            val path = fileUrl.path ?: return@withContext null
            val resolvedUrl = NSURL.fileURLWithPath(path).URLByResolvingSymlinksInPath() ?: return@withContext null
            val resolvedPath = resolvedUrl.path ?: return@withContext null
            val support = NSSearchPathForDirectoriesInDomains(
                NSApplicationSupportDirectory,
                NSUserDomainMask,
                true,
            ).firstOrNull() as? String ?: return@withContext null
            val roots = listOf("$support/RikkaHub/Attachments", "$support/RikkaHub/CapsuleAttachments/files")
                .map {
                    val rootUrl = NSURL.fileURLWithPath(it).URLByResolvingSymlinksInPath() ?: return@withContext null
                    rootUrl.path ?: return@withContext null
                }
            if (roots.none { isStrictDescendantPath(resolvedPath, it) }) return@withContext null

            val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(resolvedPath, error = null)
                ?: return@withContext null
            val byteCount = (attributes["NSFileSize"] as? NSNumber)?.longLongValue ?: return@withContext null
            if (!isValidPickedImageSize(byteCount)) return@withContext null
            val bytes = readAttachmentFileBytes(resolvedPath) ?: return@withContext null
            if (bytes.size.toLong() != byteCount) return@withContext null
            val mediaType = StagedImageAttachment.sniffMediaType(bytes) ?: return@withContext null
            if (mediaType !in SUPPORTED_VISION_IMAGE_TYPES) return@withContext null

            val request = VNRecognizeTextRequest(completionHandler = null)
            request.recognitionLevel = VNRequestTextRecognitionLevelAccurate
            request.usesLanguageCorrection = true
            val handler = VNImageRequestHandler(uRL = NSURL.fileURLWithPath(resolvedPath), options = emptyMap<Any?, Any?>())
            handler.performRequests(listOf(request), error = null)
            val observations = request.results ?: return@withContext ""
            observations.mapNotNull { observation ->
                val recognized = observation as? VNRecognizedTextObservation ?: return@mapNotNull null
                (recognized.topCandidates(1u).firstOrNull() as? VNRecognizedText)
                    ?.string?.takeIf { it.isNotBlank() }
            }.joinToString("\n")
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private val SUPPORTED_VISION_IMAGE_TYPES = setOf(
        "image/png", "image/jpeg", "image/gif", "image/webp", "image/heic", "image/heif", "image/avif",
    )
}
