package me.rerere.rikkahub.ui.components.assistant

import me.rerere.rikkahub.shared.core.assistant.AssistantConfigSnapshot
import me.rerere.rikkahub.shared.core.assistant.PatchField

/** Normalizes the editable name and rejects invalid numeric editor state before repository writes. */
internal fun normalizeAssistantProfileForSave(snapshot: AssistantConfigSnapshot): AssistantConfigSnapshot? {
    val state = AssistantConfigEditorState.from(snapshot)
    val name = state.name.trim()
    if (name.isEmpty()) return null
    val patch = state.toPatchOrNull() ?: return null
    return snapshot.withAssistantPatch(patch.copy(name = PatchField.Set(name)))
}
