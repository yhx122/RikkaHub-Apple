package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

class GfmImagePolicyTest {
    @Test
    fun allowsOnlyHttpAndHttpsImageSources() {
        assertTrue(isSafeMarkdownImageUri("https://cdn.example.com/picture.png"))
        assertTrue(isSafeMarkdownImageUri("http://cdn.example.com/picture.png"))
        assertFalse(isSafeMarkdownImageUri("file:///private/photo.png"))
        assertFalse(isSafeMarkdownImageUri("javascript:alert(1)"))
        assertFalse(isSafeMarkdownImageUri("//cdn.example.com/picture.png"))
    }

    @Test
    fun imageAstKeepsRealAltTextAndDestination() {
        val source = "![A chart](https://cdn.example.com/chart.png)"
        val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(source)
        val imageNode = assertNotNull(findImageNode(root))

        val image = assertNotNull(markdownImageSource(source, imageNode))
        assertEquals("A chart", image.altText)
        assertEquals("https://cdn.example.com/chart.png", image.url)
    }

    @Test
    fun rejectedAndMissingSourcesFallBackToAltText() {
        assertEquals("Diagram", markdownImageFallbackText("Diagram"))
        assertEquals("图片无法显示", markdownImageFallbackText("  "))
    }

    @Test
    fun failedRemoteImageShowsAltTextInVisibleFallback() {
        assertEquals("图片加载失败：A chart", markdownImageLoadFailureText("A chart"))
        assertEquals("图片加载失败", markdownImageLoadFailureText("  "))
    }

    private fun findImageNode(node: org.intellij.markdown.ast.ASTNode): org.intellij.markdown.ast.ASTNode? {
        if (node.type == MarkdownElementTypes.IMAGE) return node
        return node.children.firstNotNullOfOrNull(::findImageNode)
    }
}
