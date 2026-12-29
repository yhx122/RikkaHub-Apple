package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals

class StreamingMarkdownCodeTest {
    @Test
    fun splitsTextAndClosedCodeFence() {
        assertEquals(
            listOf(
                MarkdownStreamSegment.Text("Before\n"),
                MarkdownStreamSegment.Code("kotlin", "val answer = 42\n", isComplete = true, closingFence = "```"),
                MarkdownStreamSegment.Text("After"),
            ),
            segmentStreamingMarkdownCode("Before\n```kotlin\nval answer = 42\n```\nAfter"),
        )
    }

    @Test
    fun unfinishedFenceIsReturnedAsStreamingCode() {
        assertEquals(
            listOf(MarkdownStreamSegment.Code("python", "print('hi')\n", isComplete = false, closingFence = "~~~")),
            segmentStreamingMarkdownCode("~~~python\nprint('hi')\n"),
        )
    }

    @Test
    fun recognizesAnOpeningFenceBeforeItsBodyArrives() {
        assertEquals(
            listOf(MarkdownStreamSegment.Code("rust", "", isComplete = false, closingFence = "```")),
            segmentStreamingMarkdownCode("```rust"),
        )
    }

    @Test
    fun ignoresShortFenceRunsAndRequiresMatchingClosingMarker() {
        assertEquals(
            listOf(
                MarkdownStreamSegment.Text("`inline`\n``\n"),
                MarkdownStreamSegment.Code(null, "body\n~~~\n", isComplete = false, closingFence = "```"),
            ),
            segmentStreamingMarkdownCode("`inline`\n``\n```\nbody\n~~~\n"),
        )
    }

    @Test
    fun acceptsIndentedLongerClosingFenceAndKeepsMetadataOutOfLanguage() {
        assertEquals(
            listOf(
                MarkdownStreamSegment.Code("kotlin", "val answer = 42\n", isComplete = true, closingFence = "~~~~"),
                MarkdownStreamSegment.Text("Done"),
            ),
            segmentStreamingMarkdownCode("   ~~~kotlin title=answer\nval answer = 42\n  ~~~~\nDone"),
        )
    }

    @Test
    fun treatsFourSpaceIndentedFenceAsCodeContentAndPreservesCrLf() {
        assertEquals(
            listOf(
                MarkdownStreamSegment.Code("text", "line\r\n    ```\r\n", isComplete = true, closingFence = "```"),
            ),
            segmentStreamingMarkdownCode("```text\r\nline\r\n    ```\r\n```\r\n"),
        )
    }

    @Test
    fun shorterSameMarkerRunDoesNotCloseLongFence() {
        assertEquals(
            listOf(
                MarkdownStreamSegment.Code("text", "inside\n~~~\n", isComplete = true, closingFence = "~~~~"),
            ),
            segmentStreamingMarkdownCode("~~~~text\ninside\n~~~\n~~~~\n"),
        )
    }

    @Test
    fun backtickInBacktickFenceInfoDoesNotStartFence() {
        val source = "```kotlin`invalid\nbody\n"
        assertEquals(listOf(MarkdownStreamSegment.Text(source)), segmentStreamingMarkdownCode(source))
    }

    @Test
    fun addsOnlyAnInvisibleClosingFenceToAnUnfinishedStreamingBlock() {
        assertEquals(
            "Answer:\n~~~~kotlin\nval answer = 42\n~~~~",
            renderableStreamingMarkdown("Answer:\n~~~~kotlin\nval answer = 42\n"),
        )
    }

    @Test
    fun leavesCompleteFencesAndOrdinaryMarkdownUnchanged() {
        val complete = "```kotlin\nval answer = 42\n```"
        val prose = "A paragraph with `inline code`."
        assertEquals(complete, renderableStreamingMarkdown(complete))
        assertEquals(prose, renderableStreamingMarkdown(prose))
    }

    @Test
    fun rendersUnfinishedGfmBlockquoteFenceAsCodeDuringStreaming() {
        val source = "> ```kotlin\n> val answer = 42"

        assertEquals("> ```kotlin\n> val answer = 42\n> ```", renderableStreamingMarkdown(source))
        assertEquals(
            listOf(MarkdownStreamSegment.Code("kotlin", "val answer = 42", isComplete = false, closingFence = "```", closingPrefix = "> ")),
            segmentStreamingMarkdownCode(source),
        )
    }

    @Test
    fun recognizesCompletedFenceInsideGfmBlockquote() {
        assertEquals(
            listOf(
                MarkdownStreamSegment.Code("kotlin", "val answer = 42\n", isComplete = true, closingFence = "```", closingPrefix = "> "),
                MarkdownStreamSegment.Text("After"),
            ),
            segmentStreamingMarkdownCode("> ```kotlin\n> val answer = 42\n> ```\nAfter"),
        )
    }
}
