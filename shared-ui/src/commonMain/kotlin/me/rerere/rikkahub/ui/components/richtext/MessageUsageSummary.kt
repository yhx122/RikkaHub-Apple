package me.rerere.rikkahub.ui.components.richtext

import me.rerere.rikkahub.shared.core.chat.ChatMessage

/** Formats recorded message usage without deriving costs or model context-window estimates. */
fun ChatMessage.usageSummaryText(): String? {
    val usage = usage ?: return null
    val prompt = usage.promptTokens.coerceAtLeast(0)
    val completion = usage.completionTokens.coerceAtLeast(0)
    val cached = usage.cachedTokens.coerceAtLeast(0)
    if (prompt == 0 && completion == 0 && cached == 0) return null

    val pieces = mutableListOf(
        "输入 ${formatUsageCount(prompt)}",
        "输出 ${formatUsageCount(completion)}",
    )
    if (cached > 0) pieces += "缓存 ${formatUsageCount(cached)}"

    val durationMillis = generationTimeMillis?.takeIf { it > 0 }
    if (durationMillis != null) {
        if (completion > 0) {
            val rateTenths = completion.toLong() * 10_000 / durationMillis
            pieces += "${formatTenths(rateTenths)} tok/s"
        }
        pieces += "${formatTenths((durationMillis + 50) / 100)}s"
    }
    return pieces.joinToString(" · ")
}

private fun formatUsageCount(value: Int): String {
    val digits = value.toString()
    return digits.reversed().chunked(3).joinToString(",").reversed()
}

/** Formats a non-negative count of tenths as a decimal with one digit. */
private fun formatTenths(value: Long): String = "${value / 10}.${value % 10}"
