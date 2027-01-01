package me.rerere.rikkahub.ui.components.skills

internal const val MAX_SKILL_PREVIEW_RESOURCES = 16
internal const val MAX_SKILL_PREVIEW_RESOURCE_CHARS = 2_048

internal data class SkillResourcePreview(
    val path: String,
    val content: String,
    val isTruncated: Boolean,
)

internal data class SkillResourcePreviewList(
    val items: List<SkillResourcePreview>,
    val omittedResourceCount: Int,
)

/** Bounded, deterministic resource excerpts for the existing installed-skill preview. */
internal fun skillResourcePreviews(resources: Map<String, String>): SkillResourcePreviewList {
    val ordered = resources.entries.sortedBy { it.key }
    return SkillResourcePreviewList(
        items = ordered.take(MAX_SKILL_PREVIEW_RESOURCES).map { entry ->
            SkillResourcePreview(
                path = entry.key,
                content = entry.value.take(MAX_SKILL_PREVIEW_RESOURCE_CHARS),
                isTruncated = entry.value.length > MAX_SKILL_PREVIEW_RESOURCE_CHARS,
            )
        },
        omittedResourceCount = (ordered.size - MAX_SKILL_PREVIEW_RESOURCES).coerceAtLeast(0),
    )
}
