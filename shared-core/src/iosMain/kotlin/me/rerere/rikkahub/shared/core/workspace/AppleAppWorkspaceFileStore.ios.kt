package me.rerere.rikkahub.shared.core.workspace

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeDirectory
import platform.Foundation.NSFileTypeRegular
import platform.Foundation.NSFileTypeSymbolicLink
import platform.Foundation.NSUUID
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithBytes
import platform.Foundation.fileHandleForReadingAtPath
import platform.Foundation.readDataOfLength
import platform.Foundation.closeFile
import platform.posix.rename

/** App-private workspace in Application Support. */
@OptIn(ExperimentalForeignApi::class)
class AppleAppWorkspaceFileStore(workspaceId: String) : WorkspaceFileStore {
    private val fileManager = NSFileManager.defaultManager
    private val supportRoot = (NSSearchPathForDirectoriesInDomains(
        NSApplicationSupportDirectory,
        NSUserDomainMask,
        true,
    ).firstOrNull() as? String) ?: error("Application Support directory is unavailable")
    private val workspaceContainer = "$supportRoot/RikkaHub/Workspace"
    private val root: String

    init {
        require(workspaceId.isNotBlank() && WorkspaceFileTools.isSafeRelativePath(workspaceId) && '/' !in workspaceId) {
            "Invalid workspace id"
        }
        ensureDirectoryExists("$supportRoot/RikkaHub")
        ensureDirectoryExists(workspaceContainer)
        root = "$workspaceContainer/$workspaceId"
        ensureDirectoryExists(root)
        resolve("")
    }

    override suspend fun list(relativeDirectory: String): List<WorkspaceFileEntry> {
        val directory = resolve(relativeDirectory)
        require(isDirectory(directory)) { "Workspace path is not a directory" }
        val names = fileManager.contentsOfDirectoryAtPath(directory, error = null) as? List<*> ?: emptyList<Any>()
        return names.asSequence().mapNotNull { it as? String }
            .filter { name -> runCatching { resolve(join(relativeDirectory, name)) }.isSuccess }
            .take(WorkspaceFileTools.MAX_ENTRIES + 1)
            .map { name ->
                val path = resolve(join(relativeDirectory, name))
                val directoryEntry = isDirectory(path)
                val size = (fileManager.attributesOfItemAtPath(path, error = null)?.get(NSFileSize) as? Number)?.toLong() ?: 0L
                WorkspaceFileEntry(name, join(relativeDirectory, name), directoryEntry, if (directoryEntry) 0 else size)
            }.toList()
    }

    override suspend fun readText(relativePath: String, maxChars: Int): String {
        require(maxChars in 1..WorkspaceFileTools.MAX_READ_CHARS)
        val path = resolve(relativePath)
        require(!isDirectory(path)) { "Workspace path is not a file" }
        val handle = NSFileHandle.fileHandleForReadingAtPath(path) ?: error("Could not open workspace file")
        val bytes = try {
            handle.readDataOfLength((maxChars.toULong() * 4uL + 4uL))
        } finally {
            handle.closeFile()
        }
        val raw = if (bytes.length == 0uL) ByteArray(0) else bytes.bytes?.reinterpret<ByteVar>()?.readBytes(bytes.length.toInt())
            ?: error("Could not read workspace file")
        val text = raw.decodeToString(throwOnInvalidSequence = false)
        return text.take(maxChars + 1)
    }

    override suspend fun writeText(relativePath: String, content: String) {
        require(content.length <= WorkspaceFileTools.MAX_WRITE_CHARS) { "Workspace content exceeds the size limit" }
        val path = resolve(relativePath)
        val parent = path.substringBeforeLast('/')
        require(isDirectory(parent)) { "Workspace parent directory does not exist" }
        val temporary = "$parent/.${path.substringAfterLast('/')}.${NSUUID().UUIDString}.tmp"
        val bytes = content.encodeToByteArray()
        val data = if (bytes.isEmpty()) {
            NSData.dataWithBytes(bytes = null, length = 0u)
        } else {
            bytes.usePinned { pinned -> NSData.dataWithBytes(bytes = pinned.addressOf(0), length = bytes.size.toULong()) }
        }
        try {
            check(fileManager.createFileAtPath(temporary, contents = data, attributes = null)) {
                "Could not create temporary workspace file"
            }
            memScoped {
                check(rename(temporary.cstr.ptr, path.cstr.ptr) == 0) { "Could not replace workspace file" }
            }
        } finally {
            fileManager.removeItemAtPath(temporary, error = null)
        }
    }

    override suspend fun createTextFile(relativePath: String) {
        val path = resolve(relativePath)
        val parent = path.substringBeforeLast('/')
        require(isDirectory(parent)) { "Workspace parent directory does not exist" }
        val emptyData = NSData.dataWithBytes(bytes = null, length = 0u)
        check(fileManager.createFileAtPath(path, contents = emptyData, attributes = null)) {
            "Could not create workspace file; the path may already exist"
        }
    }

    override suspend fun createDirectory(relativePath: String) {
        val path = resolve(relativePath)
        val parent = path.substringBeforeLast('/')
        require(isDirectory(parent)) { "Workspace parent directory does not exist" }
        check(fileManager.createDirectoryAtPath(path, withIntermediateDirectories = false, attributes = null, error = null)) {
            "Could not create workspace directory; the path may already exist"
        }
    }

    override suspend fun deleteTextFile(relativePath: String) {
        val path = resolve(relativePath)
        val fileType = fileManager.attributesOfItemAtPath(path, error = null)?.get(NSFileType) as? String
        require(fileType == NSFileTypeRegular) { "Workspace path is not an existing regular file" }
        check(fileManager.removeItemAtPath(path, error = null)) { "Could not delete workspace file" }
    }

    override suspend fun renameTextFile(relativePath: String, newName: String) {
        require(WorkspaceFileTools.isSafeFileName(newName)) { "Invalid workspace filename" }
        val source = resolve(relativePath)
        val sourceType = fileManager.attributesOfItemAtPath(source, error = null)?.get(NSFileType) as? String
        require(sourceType == NSFileTypeRegular) { "Workspace path is not an existing regular file" }
        require(relativePath.substringAfterLast('/') != newName) { "Workspace filename is unchanged" }
        val parentPath = relativePath.substringBeforeLast('/', "")
        val destinationRelativePath = if (parentPath.isEmpty()) newName else "$parentPath/$newName"
        val destination = resolve(destinationRelativePath)
        check(fileManager.moveItemAtPath(source, destination, null)) {
            "Could not rename workspace file; the destination may already exist"
        }
    }

    override suspend fun moveTextFile(relativePath: String, targetDirectory: String) {
        require(WorkspaceFileTools.isSafeRelativePath(targetDirectory)) { "Invalid target directory" }
        val source = resolve(relativePath)
        val sourceType = fileManager.attributesOfItemAtPath(source, error = null)?.get(NSFileType) as? String
        require(sourceType == NSFileTypeRegular) { "Workspace path is not an existing regular file" }
        val directory = resolve(targetDirectory)
        require(isDirectory(directory)) { "Workspace target is not an existing directory" }
        val sourceParent = source.substringBeforeLast('/')
        if (sourceParent == directory) return
        val destination = resolve(join(targetDirectory, source.substringAfterLast('/')))
        check(fileManager.moveItemAtPath(source, destination, null)) { "Could not move workspace file; the destination may already exist" }
    }

    private fun resolve(relativePath: String): String {
        require(WorkspaceFileTools.isSafeRelativePath(relativePath)) { "Invalid workspace path" }
        var current = root
        checkNotSymlink(current)
        if (relativePath.isNotEmpty()) {
            relativePath.split('/').forEach { segment ->
                current = "$current/$segment"
                checkNotSymlink(current)
            }
        }
        val canonicalRoot = NSURL.fileURLWithPath(root).URLByResolvingSymlinksInPath()?.path ?: error("Invalid workspace root")
        val canonicalCandidate = NSURL.fileURLWithPath(current).URLByResolvingSymlinksInPath()?.path ?: error("Invalid workspace path")
        require(canonicalCandidate == canonicalRoot || canonicalCandidate.startsWith("$canonicalRoot/")) { "Workspace path escapes root" }
        return current
    }

    private fun checkNotSymlink(path: String) {
        if (!fileManager.fileExistsAtPath(path)) return
        val type = fileManager.attributesOfItemAtPath(path, error = null)?.get(NSFileType) as? String
        require(type != NSFileTypeSymbolicLink) { "Workspace symlinks are not allowed" }
    }

    private fun isDirectory(path: String): Boolean =
        (fileManager.attributesOfItemAtPath(path, error = null)?.get(NSFileType) as? String) == NSFileTypeDirectory

    private fun ensureDirectoryExists(path: String) {
        if (fileManager.fileExistsAtPath(path)) {
            checkNotSymlink(path)
            return
        }
        check(fileManager.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)) {
            "Could not create app-private workspace"
        }
        checkNotSymlink(path)
    }

    private fun join(directory: String, name: String): String = if (directory.isEmpty()) name else "$directory/$name"
}
