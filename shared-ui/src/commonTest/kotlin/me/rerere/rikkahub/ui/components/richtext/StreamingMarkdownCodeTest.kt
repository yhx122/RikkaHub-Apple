package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals

class StreamingMarkdownCodeTest {
    @Test
    fun splitsTextAndClosedCodeFence() {
        assertEquals(
            listOf(
                MarkdownStreamSegment.Text("Before\n"),
                MarkdownStreamSegment.Code("kotlin", "val answer = 42\n", isComplete = true),
                MarkdownStreamSegment.Text("After"),
            ),
            segmentStreamingMarkdownCode("Before\n```kotlin\nval answer = 42\n```\nAfter"),
        )
    }

    @Test
    fun unfinishedFenceIsReturnedAsStreamingCode() {
        assertEquals(
            listOf(MarkdownStreamSegment.Code("python", "print('hi')\n", isComplete = false)),
            segmentStreamingMarkdownCode("~~~python\nprint('hi')\n"),
        )
    }

    @Test
    fun recognizesAnOpeningFenceBeforeItsBodyArrives() {
        assertEquals(
            listOf(MarkdownStreamSegment.Code("rust", "", isComplete = false)),
            segmentStreamingMarkdownCode("```rust"),
        )
    }

    @Test
    fun ignoresShortFenceRunsAndRequiresMatchingClosingMarker() {
        assertEquals(
            listOf(
                MarkdownStreamSegment.Text("`inline`\n``\n"),
                MarkdownStreamSegment.Code(null, "body\n~~~\n", isComplete = false),
            ),
            segmentStreamingMarkdownCode("`inline`\n``\n```\nbody\n~~~\n"),
        )
    }
}
