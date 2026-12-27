# Android conversation import unit proposal

## Finding

The smallest self-contained, lossless user-visible unit is one conversation row, all of its ordered `message_node` rows (including every message alternative and the selected index), and every local attachment file referenced by any message part, including nested tool outputs.

The Android archive backup is lossless at app scope: `settings.json`, an SQLite snapshot, and optionally files under `upload/`, `skills/`, `fonts/`, and `media_creation/`. It is not a conversation-level interchange format. The chat export UI produces Markdown or an image from the currently selected messages and user options; it omits database metadata and cannot preserve all message parts, alternatives, or file bytes.

## What the shared importer preserves

`OriginalConversationJsonImporter` retains every persisted `ConversationEntity` field, including opaque config JSON and legacy nodes text. `OriginalMessageNodeJsonImporter` retains ordered nodes, every message alternative as raw JSON objects, the selected index, and unknown message/part fields. This is the right basis for a lossless row-level import; mapping these records into the narrower `ChatConversation` would lose upstream fields.

## Capsule implementation

The v1 capsule importer adds an attachment manifest that resolves local `file://` references in all message alternatives and nested tool outputs to archive entries. Archive paths are validated before any payload is staged. The iOS file store writes payloads into an isolated application-support staging directory and maps source URLs to UUID-named destination paths.

The capsule contains:

1. One `OriginalConversationEntityRow` and all matching `OriginalMessageNodeRow` values.
2. The transitive set of referenced local files found in every alternative and nested tool output, with original relative path, bytes, and media metadata where available.
3. A mapping from source URLs to platform-managed storage, preserving message JSON fields while rewriting only local URL values.
4. Validation before staging and a reversible transaction coordinated with repository persistence.

## Attachment transaction boundary

The common importer validates every row, reference, manifest path, and archive entry before asking the platform file store to stage bytes. The store returns replacement URIs and a staged transaction. The coordinator commits staged files to final paths, then persists the rewritten conversation. Persistence failure rolls back the committed files. A store implementation must roll back partial staging when `stageBatch` throws and must report a complete URI mapping.

The database and the platform file store do not share a transaction manager. A process crash after file commit but before database persistence can leave an orphan file. Platform storage keeps staging isolated and still needs startup cleanup/reconciliation for abandoned staging data. The common coordinator reports persistence and commit failures without exposing storage error details; rollback failure is reported as a boolean so callers can surface a recovery action safely. A JVM test verifies commit-before-persist and rollback on persistence failure.

External URLs and embedded `data:` URLs remain message JSON values and do not require archive payload entries. The import must preserve all alternatives; selecting one branch is a later display choice, not an import filter.
