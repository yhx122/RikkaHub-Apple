# Android conversation import unit proposal

## Finding

The smallest self-contained, lossless user-visible unit is one conversation row, all of its ordered `message_node` rows (including every message alternative and the selected index), and every local attachment file referenced by any message part, including nested tool outputs.

The Android archive backup is lossless at app scope: `settings.json`, an SQLite snapshot, and optionally files under `upload/`, `skills/`, `fonts/`, and `media_creation/`. It is not a conversation-level interchange format. The chat export UI produces Markdown or an image from the currently selected messages and user options; it omits database metadata and cannot preserve all message parts, alternatives, or file bytes.

## What the shared importer preserves

`OriginalConversationJsonImporter` retains every persisted `ConversationEntity` field, including opaque config JSON and legacy nodes text. `OriginalMessageNodeJsonImporter` retains ordered nodes, every message alternative as raw JSON objects, the selected index, and unknown message/part fields. This is the right basis for a lossless row-level import; mapping these records into the narrower `ChatConversation` would lose upstream fields.

## Missing contract

The importer does not represent attachment payloads or provide a manifest that resolves `file://` URLs to archive entries. A database-only import can therefore retain references while losing the referenced image, document, audio, or video data. Android backup paths are app-relative folders, while saved message parts can carry absolute `file://` paths; an import needs an explicit source-path-to-portable-entry mapping and a safe destination rewrite rule.

Before implementing conversation import, define a capsule containing:

1. One `OriginalConversationEntityRow` and all matching `OriginalMessageNodeRow` values.
2. The transitive set of referenced local files found in every alternative and nested tool output, with original relative path, bytes, and media metadata where available.
3. A deterministic mapping from those file references to Apple-managed storage, preserving message JSON fields while rewriting only the local URL value.
4. Atomic validation and commit behavior so a malformed row or missing file cannot create a partially imported conversation.

## Attachment transaction boundary

The common importer validates every row, reference, manifest path, and archive entry before asking the platform file store to stage bytes. The store returns replacement URIs and a staged transaction. The caller persists the rewritten conversation first, then commits the staged files; persistence failure requires rollback. A store implementation must roll back partial staging when `stageBatch` throws and must report a complete URI mapping.

The database and the platform file store do not share a transaction manager. A process crash between database persistence and file commit can leave a conversation pointing at an uncommitted attachment; a crash after file commit but before cleanup can leave an orphan. Platform storage must keep staging isolated and provide startup cleanup/reconciliation for abandoned staging data. The common coordinator reports persistence and commit failures without exposing storage error details; rollback failure is reported as a boolean so callers can surface a recovery action safely.

External URLs and embedded `data:` URLs remain message JSON values and do not require archive payload entries. The import must preserve all alternatives; selecting one branch is a later display choice, not an import filter.
