# Conversation capsule ZIP reader

`OriginalConversationCapsuleZipImporter` accepts the v1 `manifest.json` plus payload files from a ZIP and passes the decoded entries to the existing capsule validator. It does not extract archive paths onto disk. The validator continues to require an exact match between manifest attachment paths and payload entries.

The shared reader uses `io.github.yuroyami:archivekodec:0.2.0` (Apache-2.0; [project license and targets](https://github.com/yuroyami/ArchiveKodec), [Maven Central artifact](https://central.sonatype.com/artifact/io.github.yuroyami/archivekodec)). The project documents Kotlin 2.1+ and Android/JVM/iOS targets. Archive input is capped at 288 MiB, one entry at 64 MiB, aggregate extracted bytes at 256 MiB, entry count at 512, and manifest bytes at 1 MiB. The reader enforces an actual-output `ExtractionBudget`, rejects duplicate names, unsafe paths, encrypted entries and links, and maps parser failures to non-sensitive issues.

The Gradle artifact is not present in the local cache. The first `:shared-core:allTests` attempt produced no output for 60 seconds while resolving dependencies and was stopped; CI must confirm artifact resolution and the common API against the declared 0.2.0 artifact before release.
