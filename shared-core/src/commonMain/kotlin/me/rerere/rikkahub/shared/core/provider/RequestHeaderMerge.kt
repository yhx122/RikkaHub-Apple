package me.rerere.rikkahub.shared.core.provider

/** Merge request headers case-insensitively; later sources override earlier ones and are sent once. */
internal fun mergeRequestHeaders(vararg sources: List<Pair<String, String>>): List<Pair<String, String>> {
    val merged = linkedMapOf<String, Pair<String, String>>()
    sources.forEach { source -> source.forEach { header -> merged[header.first.lowercase()] = header } }
    return merged.values.toList()
}
