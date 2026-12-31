package me.rerere.rikkahub.shared.core.migration

import java.io.File
import java.net.URI
import java.nio.file.Files
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidConversationCapsuleFileStoreTest {
    @Test
    fun stagesAtomicallyCommitsWithinAppRootAndRollbackRemovesPublishedFiles() = withTempDirectory { filesDir ->
        val store = AndroidConversationCapsuleFileStore(filesDir)
        val staged = kotlinx.coroutines.runBlocking {
            store.stageBatch(
                listOf(
                    attachment("file:///source/one", "../../outside/one image.png", byteArrayOf(1, 2, 3)),
                    attachment("file:///source/two", "two.txt", byteArrayOf(4, 5)),
                ),
            )
        }
        assertEquals(2, staged.replacementUris.size)
        val finalFiles = staged.replacementUris.values.map { uri ->
            assertTrue(uri.startsWith("file:///"))
            File(URI(uri)).also { file ->
                assertFalse(file.exists())
                assertTrue(file.canonicalPath.startsWith(filesDir.canonicalPath + File.separator))
            }
        }

        kotlinx.coroutines.runBlocking { staged.commit() }

        assertEquals(listOf(listOf(1.toByte(), 2, 3), listOf(4.toByte(), 5)), finalFiles.map { it.readBytes().toList() })
        kotlinx.coroutines.runBlocking { staged.rollback() }
        assertTrue(finalFiles.none(File::exists))
    }

    @Test
    fun replacementUrisEscapeSpecialDirectoryCharactersAndKeepBytes() = withTempDirectory { temporaryRoot ->
        val filesDir = File(temporaryRoot, "Application Support #数据").apply { mkdirs() }
        val expectedBytes = byteArrayOf(0, 1, 0x7f, 0xff.toByte())
        val staged = kotlinx.coroutines.runBlocking {
            AndroidConversationCapsuleFileStore(filesDir).stageBatch(
                listOf(attachment("file:///source/item", "item.bin", expectedBytes)),
            )
        }
        val replacementUri = staged.replacementUris.values.single()
        assertTrue("%20" in replacementUri && "%23" in replacementUri)
        assertTrue(File(URI(replacementUri)).path.startsWith(filesDir.canonicalPath))

        kotlinx.coroutines.runBlocking { staged.commit() }

        assertContentEquals(expectedBytes, File(URI(replacementUri)).readBytes())
        kotlinx.coroutines.runBlocking { staged.rollback() }
    }

    @Test
    fun enforcesAttachmentAndBatchLimitsBeforeCreatingStagedFiles() = withTempDirectory { filesDir ->
        val store = AndroidConversationCapsuleFileStore(filesDir, maxAttachmentBytes = 2, maxBatchBytes = 3)
        assertFailsWith<IllegalArgumentException> {
            kotlinx.coroutines.runBlocking { store.stageBatch(listOf(attachment("file:///large", "large", byteArrayOf(1, 2, 3)))) }
        }
        val stagingRoot = File(filesDir, "rikkahub/capsule-attachments/.staging")
        assertFalse(stagingRoot.exists())
    }

    @Test
    fun cleanupRunsOnceAndDoesNotRemoveAnotherStoreInstancesActiveBatch() = withTempDirectory { filesDir ->
        val stagingRoot = File(filesDir, "rikkahub/capsule-attachments/.staging")
        val abandoned = File(stagingRoot, UUID.randomUUID().toString())
        assertTrue(abandoned.mkdirs())
        File(abandoned, "leftover").writeBytes(byteArrayOf(1))

        val first = kotlinx.coroutines.runBlocking {
            AndroidConversationCapsuleFileStore(filesDir).stageBatch(listOf(attachment("file:///one", "one", byteArrayOf(2))))
        }
        assertFalse(abandoned.exists())
        val firstActiveDirectory = stagingRoot.listFiles().orEmpty().single()
        val second = kotlinx.coroutines.runBlocking {
            AndroidConversationCapsuleFileStore(filesDir).stageBatch(listOf(attachment("file:///two", "two", byteArrayOf(3))))
        }

        assertTrue(firstActiveDirectory.exists())
        assertEquals(2, stagingRoot.listFiles().orEmpty().size)
        kotlinx.coroutines.runBlocking {
            first.rollback()
            second.rollback()
        }
    }

    @Test
    fun persistenceFailureAndCancellationRemoveCommittedAttachmentFiles() = withTempDirectory { filesDir ->
        val store = AndroidConversationCapsuleFileStore(filesDir)
        val source = attachment("file:///source/item", "item.bin", byteArrayOf(4, 0, 9))
        val first = kotlinx.coroutines.runBlocking { store.stageBatch(listOf(source)) }
        val firstFiles = first.replacementUris.values.map { File(URI(it)) }
        val failed = kotlinx.coroutines.runBlocking {
            ConversationCapsuleCommitCoordinator.commit(first) { error("conversation write failed") }
        }
        assertEquals(ConversationCapsuleCommitResult.PersistenceFailed(rollbackFailed = false), failed)
        assertTrue(firstFiles.none(File::exists))

        val second = kotlinx.coroutines.runBlocking { store.stageBatch(listOf(source.copy(sourceUrl = "file:///source/cancelled"))) }
        val secondFiles = second.replacementUris.values.map { File(URI(it)) }
        assertFailsWith<CancellationException> {
            kotlinx.coroutines.runBlocking {
                ConversationCapsuleCommitCoordinator.commit(second) { throw CancellationException("cancelled") }
            }
        }
        assertTrue(secondFiles.none(File::exists))
        assertTrue(File(filesDir, "rikkahub/capsule-attachments/.staging").listFiles().orEmpty().isEmpty())
    }

    private fun attachment(sourceUrl: String, fileName: String, bytes: ByteArray) =
        ConversationCapsuleAttachment(sourceUrl, fileName, "application/octet-stream", bytes)

    private fun withTempDirectory(block: (File) -> Unit) {
        val directory = Files.createTempDirectory("capsule-file-store-").toFile()
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }
}
