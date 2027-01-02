package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AndroidBackupAttachmentResolverTest {
    @Test
    fun mapsFilesDirectoryRelativePathAndCarriesAttachmentMetadata() {
        val sourceUrl = "file:///data/user/0/example/files/upload/nested/photo.png"
        val result = AndroidBackupAttachmentResolver.resolve(
            filesDirFileUriPrefix = "file:///data/user/0/example/files/",
            archiveRootPrefix = "",
            archiveEntries = listOf(AndroidBackupAttachmentEntry("upload/nested/photo.png", byteArrayOf(7, 8), "image/png")),
            localFileUrls = setOf(sourceUrl),
        )
        val attachment = assertIs<AndroidBackupAttachmentResolutionResult.Resolved>(result).attachments.single()
        assertEquals(sourceUrl, attachment.sourceUrl)
        assertEquals("photo.png", attachment.fileName)
        assertEquals("image/png", attachment.mediaType)
        assertEquals(listOf(7.toByte(), 8.toByte()), attachment.bytes.toList())
    }

    @Test
    fun acceptsCallerSpecifiedAlternateBackupRootWithoutGuessingLayout() {
        val sourceUrl = "file:///app/files/upload/file.txt"
        val result = AndroidBackupAttachmentResolver.resolve(
            filesDirFileUriPrefix = "file:///app/files/",
            archiveRootPrefix = "conversation-files",
            archiveEntries = listOf(AndroidBackupAttachmentEntry("conversation-files/upload/file.txt", byteArrayOf(9))),
            localFileUrls = setOf(sourceUrl),
        )
        assertEquals(1, assertIs<AndroidBackupAttachmentResolutionResult.Resolved>(result).attachments.size)
    }

    @Test
    fun decodesAndroidFileUriEncodingOnceBeforeMatchingArchivePath() {
        val sourceUrl = "file:///app/files/upload/caf%C3%A9%20photo.png"
        val result = AndroidBackupAttachmentResolver.resolve(
            filesDirFileUriPrefix = "file:///app/files/",
            archiveRootPrefix = "",
            archiveEntries = listOf(AndroidBackupAttachmentEntry("upload/café photo.png", byteArrayOf(4))),
            localFileUrls = setOf(sourceUrl),
        )
        val attachment = assertIs<AndroidBackupAttachmentResolutionResult.Resolved>(result).attachments.single()
        assertEquals(sourceUrl, attachment.sourceUrl)
        assertEquals("café photo.png", attachment.fileName)
    }

    @Test
    fun restoresLiteralPercentCharactersInAttachmentFileNames() {
        val sourceUrl = "file:///app/files/upload/100%25%20report.pdf"
        val result = AndroidBackupAttachmentResolver.resolve(
            filesDirFileUriPrefix = "file:///app/files/",
            archiveRootPrefix = "",
            archiveEntries = listOf(AndroidBackupAttachmentEntry("upload/100% report.pdf", byteArrayOf(6))),
            localFileUrls = setOf(sourceUrl),
        )

        val attachment = assertIs<AndroidBackupAttachmentResolutionResult.Resolved>(result).attachments.single()
        assertEquals("100% report.pdf", attachment.fileName)
        assertEquals(listOf(6.toByte()), attachment.bytes.toList())
    }

    @Test
    fun restoresUriEncodedQueryAndFragmentCharactersInAttachmentFileNames() {
        val sourceUrl = "file:///app/files/upload/report%3Ffinal%23v2.png"
        val result = AndroidBackupAttachmentResolver.resolve(
            filesDirFileUriPrefix = "file:///app/files/",
            archiveRootPrefix = "",
            archiveEntries = listOf(AndroidBackupAttachmentEntry("upload/report?final#v2.png", byteArrayOf(10, 11))),
            localFileUrls = setOf(sourceUrl),
        )

        val attachment = assertIs<AndroidBackupAttachmentResolutionResult.Resolved>(result).attachments.single()
        assertEquals(sourceUrl, attachment.sourceUrl)
        assertEquals("report?final#v2.png", attachment.fileName)
        assertEquals(listOf(10.toByte(), 11.toByte()), attachment.bytes.toList())
    }

    @Test
    fun rejectsEncodedSeparatorsMalformedEncodingAndWindowsSeparators() {
        val unsafeUrls = listOf(
            "file:///app/files/upload%2fsecret.png",
            "file:///app/files/upload%5Csecret.png",
            "file:///app/files/upload/%2e%2e/secret.png",
            "file:///app/files/upload/bad%2.png",
            "file:///app/files/upload/report?final.png",
            "file:///app/files/upload/report#v2.png",
            "file:///app/files/upload\\secret.png",
        )
        unsafeUrls.forEach { sourceUrl ->
            val result = AndroidBackupAttachmentResolver.resolve(
                "file:///app/files/", "",
                listOf(AndroidBackupAttachmentEntry("upload/secret.png", byteArrayOf(1))),
                setOf(sourceUrl),
            )
            assertIs<AndroidBackupAttachmentResolutionResult.Invalid>(result, sourceUrl)
        }
    }

    @Test
    fun rejectsTraversalEncodedPathsMissingAndDuplicateArchiveEntries() {
        val sourceUrl = "file:///app/files/upload/photo.png"
        val traversalUrl = "file:///app/files/../secret.png"
        val traversal = AndroidBackupAttachmentResolver.resolve(
            "file:///app/files/", "upload",
            listOf(AndroidBackupAttachmentEntry("upload/photo.png", byteArrayOf(1))),
            setOf(traversalUrl),
        )
        assertTrue(assertIs<AndroidBackupAttachmentResolutionResult.Invalid>(traversal).issues.any { it.contains("unsafe") })

        val missing = AndroidBackupAttachmentResolver.resolve("file:///app/files/", "upload", emptyList(), setOf(sourceUrl))
        assertTrue(assertIs<AndroidBackupAttachmentResolutionResult.Invalid>(missing).issues.any { it.contains("missing a referenced") })

        val duplicate = AndroidBackupAttachmentResolver.resolve(
            "file:///app/files/", "upload",
            listOf(
                AndroidBackupAttachmentEntry("upload/photo.png", byteArrayOf(1)),
                AndroidBackupAttachmentEntry("upload/photo.png", byteArrayOf(2)),
            ),
            setOf(sourceUrl),
        )
        assertTrue(assertIs<AndroidBackupAttachmentResolutionResult.Invalid>(duplicate).issues.any { it.contains("duplicate entry") })
    }
}
