package me.rerere.rikkahub.shared.core.migration

import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException

/** App-private Android attachment storage with bounded, reversible batches. */
class AndroidConversationCapsuleFileStore(
    filesDir: File,
    private val maxAttachmentBytes: Long = DEFAULT_MAX_ATTACHMENT_BYTES,
    private val maxBatchBytes: Long = DEFAULT_MAX_BATCH_BYTES,
    private val maxAttachmentCount: Int = DEFAULT_MAX_ATTACHMENT_COUNT,
) : ConversationCapsuleFileStore {
    private val appFilesRoot = filesDir.canonicalFile
    private val storageRoot = File(appFilesRoot, "rikkahub/capsule-attachments")
    private val stagingRoot = File(storageRoot, ".staging")
    private val finalRoot = File(storageRoot, "files")

    init {
        require(maxAttachmentBytes > 0 && maxBatchBytes > 0 && maxAttachmentCount > 0)
    }

    override suspend fun stageBatch(
        attachments: List<ConversationCapsuleAttachment>,
    ): ConversationCapsuleStagedFiles {
        cleanAbandonedStagingOnce()
        require(attachments.size <= maxAttachmentCount) { "Attachment batch exceeds the supported count" }
        require(attachments.map { it.sourceUrl }.distinct().size == attachments.size) {
            "Attachment batch contains duplicate source URLs"
        }
        var totalBytes = 0L
        attachments.forEach { attachment ->
            require(attachment.sourceUrl.startsWith("file://") && !attachment.sourceUrl.contains('\u0000') &&
                attachment.fileName.isNotBlank() && !attachment.fileName.contains('\u0000')
            ) {
                "Attachment metadata is invalid"
            }
            val size = attachment.bytes.size.toLong()
            require(size <= maxAttachmentBytes) { "Attachment exceeds the supported size" }
            totalBytes += size
            require(totalBytes <= maxBatchBytes) { "Attachment batch exceeds the supported size" }
        }

        val batchId = UUID.randomUUID().toString()
        val stageDir = contained(stagingRoot, File(stagingRoot, batchId))
        createDirectory(stageDir)
        val staged = linkedMapOf<String, Pair<File, File>>()
        try {
            attachments.forEach { attachment ->
                val token = UUID.randomUUID().toString()
                val stageFile = contained(stageDir, File(stageDir, token))
                val finalFile = contained(finalRoot, File(finalRoot, token))
                FileOutputStream(stageFile).use { stream ->
                    stream.write(attachment.bytes)
                    stream.fd.sync()
                }
                staged[attachment.sourceUrl] = stageFile to finalFile
            }
            return StagedBatch(stageDir, staged)
        } catch (cancelled: CancellationException) {
            deleteIfPresent(stageDir)
            throw cancelled
        } catch (_: Exception) {
            deleteIfPresent(stageDir)
            throw IllegalStateException("Could not stage conversation attachments")
        }
    }

    private fun cleanAbandonedStagingOnce() {
        synchronized(cleanupLock) {
            val safeStagingRoot = contained(appFilesRoot, stagingRoot)
            val rootPath = safeStagingRoot.canonicalPath
            if (rootPath in cleanedRoots) return
            if (safeStagingRoot.exists()) {
                safeStagingRoot.listFiles().orEmpty().forEach { candidate ->
                    val id = candidate.name
                    if (UUID_PATTERN.matches(id) && candidate.isDirectory) {
                        val safe = runCatching { contained(safeStagingRoot, candidate) }.getOrNull()
                        if (safe != null) deleteIfPresent(safe)
                    }
                }
            }
            cleanedRoots += rootPath
        }
    }

    private fun createDirectory(directory: File) {
        val safe = contained(appFilesRoot, directory)
        check(safe.isDirectory || safe.mkdirs()) { "Could not prepare app-private attachment storage" }
        contained(appFilesRoot, safe)
    }

    private fun contained(root: File, candidate: File): File {
        val rootPath = root.canonicalPath.trimEnd(File.separatorChar)
        val candidatePath = candidate.canonicalPath
        check(candidatePath.startsWith(rootPath + File.separator)) { "Attachment path is outside app storage" }
        return File(candidatePath)
    }

    private fun deleteIfPresent(target: File) {
        val safe = contained(appFilesRoot, target)
        if (safe.exists()) check(safe.deleteRecursively()) { "Could not clean staged conversation attachments" }
    }

    private inner class StagedBatch(
        private val stageDir: File,
        private val paths: Map<String, Pair<File, File>>,
    ) : ConversationCapsuleStagedFiles {
        private var finished = false
        private var committed = false

        override val replacementUris: Map<String, String> = paths.mapValues { (_, pair) -> pair.second.toURI().toASCIIString().asTripleSlashFileUri() }

        override suspend fun commit() {
            check(!finished) { "Attachment transaction is already finished" }
            createDirectory(finalRoot)
            val moved = mutableListOf<File>()
            try {
                paths.values.forEach { (source, destination) ->
                    contained(stageDir, source)
                    contained(finalRoot, destination)
                    check(!destination.exists()) { "Attachment destination already exists" }
                    check(source.renameTo(destination)) { "Could not commit conversation attachments" }
                    moved += destination
                }
                deleteIfPresent(stageDir)
                committed = true
                finished = true
            } catch (_: Exception) {
                moved.forEach(::deleteIfPresent)
                deleteIfPresent(stageDir)
                finished = true
                throw IllegalStateException("Could not commit conversation attachments")
            }
        }

        override suspend fun rollback() {
            if (finished && !committed) return
            deleteIfPresent(stageDir)
            if (committed) paths.values.forEach { (_, destination) -> deleteIfPresent(destination) }
            finished = true
            committed = false
        }
    }

    private fun String.asTripleSlashFileUri(): String =
        if (startsWith("file:/") && !startsWith("file:///")) replaceFirst("file:/", "file:///") else this

    companion object {
        const val DEFAULT_MAX_ATTACHMENT_BYTES = 64L * 1024 * 1024
        const val DEFAULT_MAX_BATCH_BYTES = 256L * 1024 * 1024
        const val DEFAULT_MAX_ATTACHMENT_COUNT = 256
        private val UUID_PATTERN = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
        private val cleanupLock = Any()
        private val cleanedRoots = mutableSetOf<String>()
    }
}
