package me.rerere.rikkahub.shared.core.provider

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.document.StructuredDocumentParser
import kotlin.test.Test
import kotlin.test.assertTrue

class LocalDocumentResolverTest {
    @Test
    fun platformStructuredParserOverrideIsUsedForPdfAttachments() {
        val pdfBytes = byteArrayOf(0x25, 0x50, 0x44, 0x46)
        val resolver = LocalDocumentResolver { _, _ ->
            ResolvedDocumentPayload(
                bytes = pdfBytes,
                mediaType = "application/pdf",
                structuredParser = StructuredDocumentParser { bytes ->
                    assertTrue(bytes.contentEquals(pdfBytes))
                    "PDFKit extracted page text"
                },
            )
        }

        val prompt = resolveDocumentPrompt(
            ChatPart.Document("file:///private/report.pdf", "report.pdf", "application/pdf"),
            resolver,
        )

        assertTrue("PDFKit extracted page text" in prompt)
        assertTrue("--- end document ---" in prompt)
    }
}
