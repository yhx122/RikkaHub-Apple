package me.rerere.rikkahub.ui.components.attachments

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AttachmentOpenPolicyTest {
    @Test
    fun videoDocumentsRouteToPlayerByMimeOrKnownFilename() {
        assertTrue(isVideoDocumentAttachment("video/mp4", "movie.bin"))
        assertTrue(isVideoDocumentAttachment(null, "movie.mov"))
        assertTrue(isVideoDocumentAttachment("application/octet-stream", "movie.mp4"))
        assertFalse(isVideoDocumentAttachment("application/pdf", "movie.mp4"))
        assertFalse(isVideoDocumentAttachment(null, "report.pdf"))
    }

    @Test
    fun audioDocumentsRouteToPlayerByMimeOrKnownFilename() {
        assertTrue(isAudioDocumentAttachment("audio/mpeg", "recording.bin"))
        assertTrue(isAudioDocumentAttachment("application/octet-stream", "recording.m4a"))
        assertTrue(isAudioDocumentAttachment(null, "recording.wav"))
        assertFalse(isAudioDocumentAttachment("application/pdf", "recording.m4a"))
        assertFalse(isAudioDocumentAttachment(null, "report.pdf"))
    }

    @Test
    fun onlyFileUrlsReachNativeCanonicalRootValidation() {
        assertTrue(isLocalAttachmentFileUri("file:///private/app/Attachments/item.pdf"))
        assertFalse(isLocalAttachmentFileUri("https://example.test/item.pdf"))
        assertFalse(isLocalAttachmentFileUri("file:/private/app/item.pdf"))
        assertFalse(isLocalAttachmentFileUri("file:///private/app/item.pdf\n"))
    }

    @Test
    fun mediaPolicyRejectsRemoteDecoratedAndNonFileUris() {
        assertTrue(isSupportedLocalMediaUri("file:///private/app/Attachments/clip.mp4"))
        assertFalse(isSupportedLocalMediaUri("https://example.test/clip.mp4"))
        assertFalse(isSupportedLocalMediaUri("data:video/mp4;base64,abc"))
        assertFalse(isSupportedLocalMediaUri("file:///private/app/Attachments/clip.mp4?token=x"))
        assertFalse(isSupportedLocalMediaUri("file:///private/app/Attachments/clip.mp4#fragment"))
    }

    @Test
    fun documentActionFailureMessagesDistinguishMissingViewerFromUnavailableFile() {
        assertTrue(
            documentAttachmentActionFailureMessage(DocumentAttachmentActionFailure.NoCompatibleViewer)
                .contains("安装兼容应用"),
        )
        assertTrue(
            documentAttachmentActionFailureMessage(DocumentAttachmentActionFailure.ShareInterfaceUnavailable)
                .contains("关闭其他弹窗"),
        )
        assertTrue(
            documentAttachmentActionFailureMessage(DocumentAttachmentActionFailure.FileUnavailable)
                .contains("重新添加或导入附件"),
        )
    }

    @Test
    fun localMediaTypeMustMatchAudioOrVideoMessage() {
        assertTrue(isCompatibleLocalMediaType("audio/mpeg", isVideo = false))
        assertTrue(isCompatibleLocalMediaType("video/quicktime; codecs=hvc1", isVideo = true))
        assertTrue(isCompatibleLocalMediaType(null, isVideo = true))
        assertFalse(isCompatibleLocalMediaType("audio/wav", isVideo = true))
        assertFalse(isCompatibleLocalMediaType("video/mp4", isVideo = false))
    }

    @Test
    fun playbackMimeMustBeWellFormedAndMatchTheMediaKind() {
        assertEquals("audio/mpeg", resolveLocalMediaMimeType(null, "mp3", isVideo = false))
        assertEquals("video/quicktime", resolveLocalMediaMimeType(null, ".mov", isVideo = true))
        assertEquals("audio/mp4", resolveLocalMediaMimeType("audio/mp4; codecs=aac", "m4a", isVideo = false))
        assertNull(resolveLocalMediaMimeType(null, "bin", isVideo = false))
        assertNull(resolveLocalMediaMimeType("audio/wav", "wav", isVideo = true))
        assertNull(resolveLocalMediaMimeType("video/mp4/extra", "mp4", isVideo = true))
        assertNull(resolveLocalMediaMimeType("video/ bad", "mp4", isVideo = true))
    }

    @Test
    fun onlyPdfNamesUseTheNativeDocumentPreviewRoute() {
        assertTrue(shouldPreviewPdfDocument("report.pdf"))
        assertTrue(shouldPreviewPdfDocument("REPORT.PDF"))
        assertFalse(shouldPreviewPdfDocument("report.docx"))
        assertFalse(shouldPreviewPdfDocument("pdf"))
        assertFalse(shouldPreviewPdfDocument("report.pdf.exe"))
    }

    @Test
    fun quickLookUsesKnownNativePreviewTypesAndLeavesArchivesForShare() {
        assertTrue(shouldPreviewDocumentInQuickLook("report.pdf"))
        assertTrue(shouldPreviewDocumentInQuickLook("notes.TXT"))
        assertTrue(shouldPreviewDocumentInQuickLook("preview.html"))
        assertTrue(shouldPreviewDocumentInQuickLook("photo.heic"))
        assertFalse(shouldPreviewDocumentInQuickLook("backup.zip"))
        assertFalse(shouldPreviewDocumentInQuickLook("book.epub"))
        assertFalse(shouldPreviewDocumentInQuickLook("unknown.bin"))
    }

    @Test
    fun mediaRouteUsesAvKitOnlyForValidatedLocalAudioOrVideoTypes() {
        assertEquals(MediaPlaybackRoute.AVKitPlayer, localMediaPlaybackRoute("audio/mpeg", "mp3", isVideo = false))
        assertEquals(MediaPlaybackRoute.AVKitPlayer, localMediaPlaybackRoute("video/mp4", "mp4", isVideo = true))
        assertEquals(MediaPlaybackRoute.Unsupported, localMediaPlaybackRoute(null, "bin", isVideo = false))
        assertEquals(MediaPlaybackRoute.Unsupported, localMediaPlaybackRoute("audio/aac", "aac", isVideo = true))
    }
}
