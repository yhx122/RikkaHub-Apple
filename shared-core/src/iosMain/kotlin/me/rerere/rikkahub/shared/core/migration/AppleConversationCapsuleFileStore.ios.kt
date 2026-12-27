package me.rerere.rikkahub.shared.core.migration

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.usePinned
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL
import platform.Foundation.dataWithBytes

/** App-private iOS attachment store with staged, reversible capsule imports. */
@OptIn(ExperimentalForeignApi::class)
object AppleConversationCapsuleFileStore : ConversationCapsuleFileStore {
    private val fileManager = NSFileManager.defaultManager
    private var didCleanAbandonedStaging = false
    private val rootPath: String = run {
        val supportPath = NSSearchPathForDirectoriesInDomains(
            NSApplicationSupportDirectory,
            NSUserDomainMask,
            true,
        ).firstOrNull() as? String ?: error("Application Support directory is unavailable")
        "$supportPath/RikkaHub/CapsuleAttachments"
    }
    private val stagingRootPath: String get() = "$rootPath/.staging"

    /** Run exactly once before this process can create its first active staging batch. */
    private fun cleanupAbandonedStagingBeforeFirstImport() {
        if (didCleanAbandonedStaging) return
        didCleanAbandonedStaging = true
        if (!fileManager.fileExistsAtPath(stagingRootPath)) return
        val entries = fileManager.contentsOfDirectoryAtPath(stagingRootPath, error = null) as? List<*> ?: return
        entries.forEach { entry ->
            val batchId = entry as? String ?: return@forEach
            if (ConversationCapsuleStagingPath.isSafeBatchId(batchId)) {
                removeIfPresent("$stagingRootPath/$batchId")
            }
        }
    }

    override suspend fun stageBatch(
        attachments: List<ConversationCapsuleAttachment>,
    ): ConversationCapsuleStagedFiles {
        cleanupAbandonedStagingBeforeFirstImport()
        require(attachments.map { it.sourceUrl }.distinct().size == attachments.size) {
            "Attachment source URLs must be unique"
        }
        require(attachments.all { it.sourceUrl.startsWith("file://") && it.fileName.isNotBlank() }) {
            "Attachment metadata is invalid"
        }

        val batchId = NSUUID().UUIDString.lowercase()
        val stagingPath = "$stagingRootPath/$batchId"
        val finalPath = "$rootPath/files"
        createDirectory(stagingPath)
        val stagedPaths = linkedMapOf<String, Pair<String, String>>()
        try {
            attachments.forEach { attachment ->
                val token = NSUUID().UUIDString.lowercase()
                val stagedFile = "$stagingPath/$token"
                val destinationFile = "$finalPath/$token"
                val data = attachment.bytes.toNSData()
                check(fileManager.createFileAtPath(stagedFile, contents = data, attributes = null)) {
                    "Could not stage conversation attachment"
                }
                stagedPaths[attachment.sourceUrl] = stagedFile to destinationFile
            }
        } catch (failure: Throwable) {
            removeIfPresent(stagingPath)
            throw failure
        }
        return StagedFiles(stagingPath, finalPath, stagedPaths)
    }

    private fun createDirectory(path: String) {
        val ok = fileManager.createDirectoryAtPath(
            path,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        check(ok || fileManager.fileExistsAtPath(path)) { "Could not create attachment directory" }
    }

    private fun removeIfPresent(path: String) {
        if (fileManager.fileExistsAtPath(path)) {
            check(fileManager.removeItemAtPath(path, error = null)) { "Could not clean attachment staging data" }
        }
    }

    private class StagedFiles(
        private val stagingPath: String,
        private val finalPath: String,
        private val paths: Map<String, Pair<String, String>>,
    ) : ConversationCapsuleStagedFiles {
        private var finished = false
        private var committed = false

        override val replacementUris: Map<String, String> = paths.mapValues { (_, pathPair) ->
            NSURL.fileURLWithPath(pathPair.second).absoluteString
                ?: error("Could not create capsule attachment URI")
        }

        override suspend fun commit() {
            check(!finished) { "Attachment transaction is already finished" }
            AppleConversationCapsuleFileStore.createDirectory(finalPath)
            val movedPaths = mutableListOf<String>()
            try {
                paths.values.forEach { (stagedFile, destinationFile) ->
                    check(!fileManager.fileExistsAtPath(destinationFile)) { "Attachment destination already exists" }
                    check(fileManager.moveItemAtPath(stagedFile, toPath = destinationFile, error = null)) {
                        "Could not commit conversation attachment"
                    }
                    movedPaths += destinationFile
                }
                AppleConversationCapsuleFileStore.removeIfPresent(stagingPath)
                committed = true
                finished = true
            } catch (failure: Throwable) {
                movedPaths.forEach(AppleConversationCapsuleFileStore::removeIfPresent)
                AppleConversationCapsuleFileStore.removeIfPresent(stagingPath)
                finished = true
                throw failure
            }
        }

        override suspend fun rollback() {
            if (finished && !committed) return
            AppleConversationCapsuleFileStore.removeIfPresent(stagingPath)
            if (committed) paths.values.forEach { (_, destinationFile) -> AppleConversationCapsuleFileStore.removeIfPresent(destinationFile) }
            finished = true
            committed = false
        }
    }

    private fun ByteArray.toNSData(): NSData = if (isEmpty()) {
        NSData.dataWithBytes(bytes = null, length = 0u)
    } else {
        usePinned { pinned -> NSData.dataWithBytes(bytes = pinned.addressOf(0), length = size.toULong()) }
    }
}
