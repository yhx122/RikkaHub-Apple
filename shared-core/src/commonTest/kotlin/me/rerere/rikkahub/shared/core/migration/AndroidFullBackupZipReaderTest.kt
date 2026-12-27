package me.rerere.rikkahub.shared.core.migration

import io.github.yuroyami.archivekodec.archive.zip.ZipMethod
import io.github.yuroyami.archivekodec.archive.zip.ZipWriter
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class AndroidFullBackupZipReaderTest {
    @Test
    fun readsFullBackupRowsWalAndApprovedNestedPayloadsByOriginalName() = runTest {
        val settings = "{\"launchCount\":4}".encodeToByteArray()
        val database = byteArrayOf(1, 3, 5)
        val wal = byteArrayOf(2, 4, 6)
        val skill = byteArrayOf(7, 8)
        val media = byteArrayOf(9, 10)
        val result = assertIs<AndroidFullBackupZipReadResult.Valid>(
            AndroidFullBackupZipReader.read(
                zip(
                    AndroidFullBackupZipReader.SETTINGS_ENTRY to settings,
                    AndroidFullBackupZipReader.DATABASE_ENTRY to database,
                    AndroidFullBackupZipReader.WAL_ENTRY to wal,
                    AndroidFullBackupZipReader.SHM_ENTRY to byteArrayOf(0),
                    "upload/photo.png" to byteArrayOf(11),
                    "fonts/custom-font.ttf" to byteArrayOf(12),
                    "skills/team/nested/SKILL.md" to skill,
                    "media_creation/session/draft/input.png" to media,
                    "unrecognized/opaque.bin" to byteArrayOf(13),
                ),
            ),
        ).backup

        assertContentEquals(settings, result.settingsJson)
        assertContentEquals(database, assertNotNull(result.databaseBytes))
        assertContentEquals(wal, assertNotNull(result.walBytes))
        assertContentEquals(skill, result.files["skills/team/nested/SKILL.md"])
        assertContentEquals(media, result.files["media_creation/session/draft/input.png"])
        assertTrue("upload/photo.png" in result.files)
        assertTrue("fonts/custom-font.ttf" in result.files)
        assertEquals(listOf(AndroidFullBackupZipReader.SHM_ENTRY, "unrecognized/opaque.bin"), result.ignoredEntryNames)
    }

    @Test
    fun rejectsDuplicateUnsafeAndInvalidRootEntriesAndOrphanWal() = runTest {
        val settings = AndroidFullBackupZipReader.SETTINGS_ENTRY to "{}".encodeToByteArray()
        assertIs<AndroidFullBackupZipReadResult.Invalid>(
            AndroidFullBackupZipReader.read(zip(settings, settings)),
        )
        assertIs<AndroidFullBackupZipReadResult.Invalid>(
            AndroidFullBackupZipReader.read(unsafeZip(settings)),
        )
        assertIs<AndroidFullBackupZipReadResult.Invalid>(
            AndroidFullBackupZipReader.read(zip(settings, "upload/sub/photo.png" to byteArrayOf(1))),
        )
        assertIs<AndroidFullBackupZipReadResult.Invalid>(
            AndroidFullBackupZipReader.read(zip(settings, "fonts/sub/font.ttf" to byteArrayOf(1))),
        )
        assertIs<AndroidFullBackupZipReadResult.Invalid>(
            AndroidFullBackupZipReader.read(zip(settings, AndroidFullBackupZipReader.WAL_ENTRY to byteArrayOf(1))),
        )
    }

    @Test
    fun enforcesArchiveEntryAndExpandedByteLimits() = runTest {
        val valid = zip(
            AndroidFullBackupZipReader.SETTINGS_ENTRY to "{}".encodeToByteArray(),
            "skills/large.txt" to ByteArray(8),
        )
        assertIs<AndroidFullBackupZipReadResult.Invalid>(
            AndroidFullBackupZipReader.read(valid, maxArchiveBytes = (valid.size - 1).toLong()),
        )
        assertIs<AndroidFullBackupZipReadResult.Invalid>(
            AndroidFullBackupZipReader.read(valid, maxEntryBytes = 4),
        )
        assertIs<AndroidFullBackupZipReadResult.Invalid>(
            AndroidFullBackupZipReader.read(valid, maxTotalUncompressedBytes = 4),
        )
        assertIs<AndroidFullBackupZipReadResult.Invalid>(
            AndroidFullBackupZipReader.read(valid, maxEntryCount = 1),
        )
        assertIs<AndroidFullBackupZipReadResult.Invalid>(
            AndroidFullBackupZipReader.read(valid, maxSettingsBytes = 1),
        )
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = ZipWriter.write(
        entries.map { (name, bytes) -> ZipWriter.FileSpec(name, bytes, ZipMethod.STORED) },
    )

    private fun unsafeZip(settings: Pair<String, ByteArray>): ByteArray {
        val archive = zip(settings, "skills/ab" to byteArrayOf(1))
        val from = "skills/ab".encodeToByteArray()
        val to = "skills/..".encodeToByteArray()
        for (start in 0..archive.size - from.size) {
            if (from.indices.all { archive[start + it] == from[it] }) {
                to.copyInto(archive, start)
            }
        }
        return archive
    }
}
