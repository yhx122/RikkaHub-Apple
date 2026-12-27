package me.rerere.rikkahub.ui.components.richtext

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode

internal data class GfmImageSource(val url: String, val altText: String)

/** Only remote web images enter the image loader; local and custom schemes remain alt text. */
internal fun isSafeMarkdownImageUri(uri: String): Boolean {
    val scheme = uri.substringBefore(':', missingDelimiterValue = "").lowercase()
    return scheme in setOf("http", "https") && isSafeMarkdownUri(uri)
}

internal fun markdownImageFallbackText(altText: String): String = altText.takeIf(String::isNotBlank) ?: "图片无法显示"

internal fun markdownImageLoadFailureText(altText: String): String =
    altText.takeIf(String::isNotBlank)?.let { "图片加载失败：$it" } ?: "图片加载失败"

internal fun markdownImageSource(content: String, node: ASTNode): GfmImageSource? {
    if (node.startOffset < 0 || node.endOffset < node.startOffset || node.endOffset > content.length) return null
    val imageNode = if (node.type == MarkdownElementTypes.IMAGE) node else {
        node.descendants().firstOrNull { it.type == MarkdownElementTypes.IMAGE } ?: node
    }
    val descendants = imageNode.descendants().toList()
    val labelNode = descendants.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
    val destinationNode = descendants.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
    val altText = labelNode?.let {
        content.substring(it.startOffset, it.endOffset).removePrefix("!").removePrefix("[").removeSuffix("]")
    }.orEmpty()
    val url = destinationNode?.let {
        content.substring(it.startOffset, it.endOffset).removeSurrounding("<", ">")
    } ?: return null
    return GfmImageSource(url = url, altText = altText)
}

private fun ASTNode.descendants(): Sequence<ASTNode> = sequence {
    for (child in children) {
        yield(child)
        yieldAll(child.descendants())
    }
}
