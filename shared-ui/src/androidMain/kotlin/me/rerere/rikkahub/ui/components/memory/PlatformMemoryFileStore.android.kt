package me.rerere.rikkahub.ui.components.memory

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.memory.MemoryFileStore
import me.rerere.rikkahub.shared.core.memory.StoredMemoryFile
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.charset.StandardCharsets

@Composable
actual fun rememberPlatformMemoryFileStore(): MemoryFileStore {
    val context = LocalContext.current.applicationContext
    return remember(context) { AndroidMemoryFileStore(context.filesDir) }
}

private class AndroidMemoryFileStore(filesDirectory: File) : MemoryFileStore {
    private val target = File(File(filesDirectory, "memory"), "memory-files.json")
    private val mutex = processDiskMutex
    private var loadError: Throwable?
    private val snapshots: MutableStateFlow<List<StoredMemoryFile>>

    init {
        val loaded = runCatching {
            if (target.exists()) MemoryFileStoreJsonCodec.decode(target.readText(StandardCharsets.UTF_8)) else emptyList()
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
        val written = withContext(Dispatchers.IO) {
            runCatching {
                val directory = target.parentFile ?: error("Memory directory is unavailable")
                check(directory.isDirectory || directory.mkdirs()) { "Memory directory could not be created" }
                val temporary = File(directory, ".memory-files-${System.nanoTime()}.tmp")
                try {
                    FileOutputStream(temporary).use { output ->
                        output.write(serialized.toByteArray(StandardCharsets.UTF_8))
                        output.fd.sync()
                    }
                    Files.move(
                        temporary.toPath(),
                        target.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                    true
                } finally {
                    if (temporary.exists()) temporary.delete()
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
