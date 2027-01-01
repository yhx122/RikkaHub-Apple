@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.memory

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.cstr
import kotlinx.cinterop.getPointer
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.memory.MemoryFileStore
import me.rerere.rikkahub.shared.core.memory.StoredMemoryFile
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSUUID
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithBytes
import platform.posix.rename

@Composable
actual fun rememberPlatformMemoryFileStore(): MemoryFileStore = remember {
    val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
        .firstOrNull() as? String ?: error("Application Support directory is unavailable")
    AppleMemoryFileStore("$support/RikkaHub/Memory/memory-files.json")
}

private class AppleMemoryFileStore(private val path: String) : MemoryFileStore {
    private val mutex = processDiskMutex
    private var loadError: Throwable?
    private val snapshots: MutableStateFlow<List<StoredMemoryFile>>

    init {
        val loaded = runCatching {
            val data = NSFileManager.defaultManager.contentsAtPath(path)
            if (data == null) emptyList() else {
                require(data.length <= Int.MAX_VALUE.toULong()) { "Memory files exceed the supported size" }
                val bytes = data.bytes?.readBytes(data.length.toInt()) ?: error("Memory files could not be read")
                MemoryFileStoreJsonCodec.decode(bytes.decodeToString(throwOnInvalidSequence = true))
            }
        }
        loadError = loaded.exceptionOrNull()
        snapshots = MutableStateFlow(loaded.getOrDefault(emptyList()))
    }

    override suspend fun readAll(): List<StoredMemoryFile> = mutex.withLock {
        loadError?.let { throw IllegalStateException("Memory files could not be read", it) }
        snapshots.value
    }

    override suspend fun writeAll(files: List<StoredMemoryFile>): Boolean = mutex.withLock {
        val snapshot = files.toList()
        val serialized = runCatching { MemoryFileStoreJsonCodec.encode(snapshot) }.getOrNull() ?: return@withLock false
        val written: Boolean = withContext(Dispatchers.Default) {
            runCatching {
                val manager = NSFileManager.defaultManager
                val directory = path.substringBeforeLast('/')
                check(manager.createDirectoryAtPath(directory, withIntermediateDirectories = true, attributes = null, error = null)) {
                    "Memory directory could not be created"
                }
                val bytes = serialized.encodeToByteArray()
                val data = bytes.usePinned { pinned ->
                    NSData.dataWithBytes(bytes = pinned.addressOf(0), length = bytes.size.toULong())
                }
                val temporaryPath = "$directory/.memory-files-${NSUUID().UUIDString}.tmp"
                try {
                    check(manager.createFileAtPath(temporaryPath, contents = data, attributes = null)) {
                        "Temporary memory snapshot could not be created"
                    }
                    memScoped {
                        rename(temporaryPath.cstr.getPointer(this), path.cstr.getPointer(this)) == 0
                    }
                } finally {
                    manager.removeItemAtPath(temporaryPath, error = null)
                }
            }.getOrDefault(false)
        }
        if (written) {
            loadError = null
            snapshots.value = snapshot
        }
        written
    }

    override fun observeAll(): Flow<List<StoredMemoryFile>> = snapshots.asStateFlow()

    private companion object {
        val processDiskMutex = Mutex()
    }
}
