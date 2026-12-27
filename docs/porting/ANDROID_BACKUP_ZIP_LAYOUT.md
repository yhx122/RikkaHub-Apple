# Android 3.4.1 backup ZIP layout

The app's full backup is named `rikkahub_backup_yyyyMMdd_HHmmss.zip` in the local export picker. `BackupManager` builds a ZIP with `settings.json`; optional database data uses `rikka_hub.db` and its `rikka_hub-wal` sidecar (the shared-memory sidecar is not restored); optional files are rooted under `upload/`, `skills/`, `fonts/`, and `media_creation/`. `skills/` and `media_creation/` may contain nested paths. These are whole-app backup entries, not the single-conversation v1 capsule manifest.

The original chat export path (`ui/pages/chat/ConversationExport.kt`) produces Markdown or an image; it does not produce a lossless JSON/ZIP conversation export. The capsule ZIP exporter therefore writes an explicit `manifest.json` plus `attachments/...` entries and is compatible with the shared v1 capsule importer, rather than pretending a whole-app backup ZIP is a conversation capsule.

Source evidence: `data/sync/BackupManager.kt`, `data/sync/DatabaseBackup.kt`, `data/files/FilesManager.kt` (`FileFolders` constants), `ui/pages/backup/tabs/ImportExportTab.kt`, and `ui/pages/chat/ConversationExport.kt`.
