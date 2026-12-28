package me.rerere.rikkahub.ui.components.provider

/** Header values are transient form state; only names belong in a serialized provider profile. */
data class ProviderHeaderDraft(
    val name: String = "",
    val value: String = "",
    val originalName: String? = null,
    val hasStoredValue: Boolean = false,
)

data class ValidProviderHeaders(
    val names: List<String>,
    /** Nonblank values to write to the credential vault, keyed by their exact persisted header name. */
    val secretValues: Map<String, String>,
)

sealed interface ProviderHeaderValidation {
    data class Valid(val headers: ValidProviderHeaders) : ProviderHeaderValidation
    data class Invalid(val message: String) : ProviderHeaderValidation
}

/** Validates RFC 9110 header field names and preserves existing vault values for untouched rows. */
fun validateProviderHeaderDrafts(drafts: List<ProviderHeaderDraft>): ProviderHeaderValidation {
    val names = mutableListOf<String>()
    val values = linkedMapOf<String, String>()
    val normalizedNames = mutableSetOf<String>()
    for (draft in drafts) {
        if (draft.name.isBlank() && draft.value.isBlank()) continue
        val trimmedName = draft.name.trim()
        if (trimmedName.isEmpty()) return ProviderHeaderValidation.Invalid("Header 名称不能为空。")
        if (!trimmedName.isValidHeaderName()) return ProviderHeaderValidation.Invalid("Header 名称格式无效。")
        if (!draft.value.isValidHeaderValue()) {
            return ProviderHeaderValidation.Invalid("Header 值包含不允许的控制字符。")
        }
        val originalName = draft.originalName
        val preservesStoredValue = draft.value.isBlank() && draft.hasStoredValue &&
            originalName?.equals(trimmedName, ignoreCase = true) == true
        val persistedName = if (preservesStoredValue) originalName ?: trimmedName else trimmedName
        if (!normalizedNames.add(persistedName.lowercase())) {
            return ProviderHeaderValidation.Invalid("Header 名称不能重复。")
        }
        if (draft.value.isBlank()) {
            if (!draft.hasStoredValue || draft.originalName?.equals(trimmedName, ignoreCase = true) != true) {
                return ProviderHeaderValidation.Invalid("新 Header 必须填写 Header 值。")
            }
        } else {
            values[persistedName] = draft.value
        }
        names += persistedName
    }
    return ProviderHeaderValidation.Valid(ValidProviderHeaders(names, values))
}

private fun String.isValidHeaderName(): Boolean = all { character ->
    character in 'A'..'Z' || character in 'a'..'z' || character in '0'..'9' ||
        character in "!#$%&'*+-.^_`|~"
}

/** HTAB is permitted in field values; all other ASCII controls and DEL are rejected. */
private fun String.isValidHeaderValue(): Boolean = none { character ->
    (character.code < 0x20 && character != '\t') || character.code == 0x7f
}
