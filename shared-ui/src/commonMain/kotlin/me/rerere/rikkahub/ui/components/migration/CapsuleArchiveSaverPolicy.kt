package me.rerere.rikkahub.ui.components.migration

internal fun capsuleArchiveSuggestedFileName(value: String): String {
    val leaf = value.substringAfterLast('/').substringAfterLast('\\')
    val safe = buildString {
        leaf.forEach { char ->
            append(if (char == ' ') '-' else if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char == '.' || char == '_' || char == '-') char else '_')
        }
    }.trim('.')
    if (safe.isBlank() || safe.all { it == '_' }) return "conversation-capsule.zip"
    val bounded = safe.take(160)
    return if (bounded.endsWith(".zip", ignoreCase = true)) bounded else "${bounded.take(156)}.zip"
}
