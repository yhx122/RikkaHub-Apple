package me.rerere.rikkahub.ui.components.speech

import kotlin.test.Test
import kotlin.test.assertEquals

class AssistantSpeechTextTest {
    @Test
    fun readsProseAndLinkLabelsButSkipsCodeMathAndImages() {
        val markdown = """
            # Heading
            This is **important**; visit [the guide](https://example.com).
            ![chart](chart.png) Keep reading.
            `inline code` should be skipped.
            ${'$'}${'$'}
            x^2 + y^2
            ${'$'}${'$'}
            ```kotlin
            println("hidden")
            ```
            Final paragraph.
        """.trimIndent()

        assertEquals(
            "Heading\nThis is important; visit the guide.\nKeep reading.\nshould be skipped.\nFinal paragraph.",
            assistantSpeechText(markdown),
        )
    }

    @Test
    fun unfinishedCodeFenceDoesNotLeakCodeIntoSpeech() {
        assertEquals("Visible", assistantSpeechText("Visible\n```\nnot visible"))
    }
}
