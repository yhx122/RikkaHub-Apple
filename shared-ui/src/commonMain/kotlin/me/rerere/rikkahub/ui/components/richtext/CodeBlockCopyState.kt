package me.rerere.rikkahub.ui.components.richtext

/** Visible and screen-reader feedback for the code-only clipboard action. */
internal fun codeBlockCopyLabel(copied: Boolean): String = if (copied) "已复制代码" else "复制代码"

/** Markdown's code renderer already supplies the fence-free payload; preserve it verbatim. */
internal fun codeBlockClipboardText(content: String): String = content
