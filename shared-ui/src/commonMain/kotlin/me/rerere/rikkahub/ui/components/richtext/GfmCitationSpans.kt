package me.rerere.rikkahub.ui.components.richtext

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

internal data class GfmCitationSpan(
    val startOffset: Int,
    val endOffset: Int,
    val decoration: CitationDecoration,
) {
    val inlineContentId: String get() = "rikkahub-citation-$startOffset-$endOffset"
}

/** Finds citation links as AST nodes, leaving ordinary links and code content untouched. */
internal fun gfmCitationSpans(markdown: String): List<GfmCitationSpan> {
    if (markdown.isEmpty()) return emptyList()
    val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(markdown)
    val result = mutableListOf<GfmCitationSpan>()

    fun visit(node: ASTNode) {
        if (node.type == MarkdownElementTypes.INLINE_LINK) {
            val labelNode = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
            val destinationNode = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
            if (labelNode != null) {
                val label = markdown.substring(labelNode.startOffset, labelNode.endOffset)
                    .removePrefix("[")
                    .removeSuffix("]")
                val destination = destinationNode?.let {
                    markdown.substring(it.startOffset, it.endOffset).removeSurrounding("<", ">")
                }.orEmpty()
                val decoration = citationDecoration(label, destination)
                if (decoration != CitationDecoration.NotCitation) {
                    result += GfmCitationSpan(node.startOffset, node.endOffset, decoration)
                }
            }
            return
        }
        node.children.forEach(::visit)
    }

    root.children.forEach(::visit)
    return result
}
