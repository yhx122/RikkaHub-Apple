package me.rerere.rikkahub.shared.core.workspace

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException
import java.util.UUID

/** Workspace stored under the app's private files directory. */
class AndroidAppWorkspaceFileStore(filesDir: File, workspaceId: String) : WorkspaceFileStore {
    private val appRoot = filesDir.canonicalFile
    private val workspaceContainer = File(appRoot, "Workspace")
    private val root: File

    init {
        require(workspaceId.isNotBlank() && WorkspaceFileTools.isSafeRelativePath(workspaceId) && '/' !in workspaceId) {
            "Invalid workspace id"
        }
        require(workspaceContainer.mkdirs() || workspaceContainer.isDirectory) { "Could not create private workspace root" }
        require(!Files.isSymbolicLink(workspaceContainer.toPath())) { "Workspace container must not be a symlink" }
        require(workspaceContainer.canonicalPath.startsWith(appRoot.path + File.separator)) { "Workspace container escapes app storage" }
        root = File(workspaceContainer, workspaceId)
        require(root.mkdirs() || root.isDirectory) { "Could not create private workspace" }
        require(!Files.isSymbolicLink(root.toPath())) { "Workspace root must not be a symlink" }
        require(root.canonicalPath.startsWith(workspaceContainer.canonicalPath + File.separator)) { "Workspace root escapes app storage" }
        resolve("")
    }

    override suspend fun list(relativeDirectory: String): List<WorkspaceFileEntry> {
        val directory = resolve(relativeDirectory)
        require(directory.isDirectory) { "Workspace path is not a directory" }
        return directory.listFiles().orEmpty().asSequence()
            .filterNot { Files.isSymbolicLink(it.toPath()) }
            .take(WorkspaceFileTools.MAX_ENTRIES + 1)
            .map { child ->
                val safe = resolve(if (relativeDirectory.isEmpty()) child.name else "$relativeDirectory/${child.name}")
                WorkspaceFileEntry(child.name, safe.relativeTo(root.canonicalFile).invariantSeparatorsPath, safe.isDirectory, if (safe.isFile) safe.length() else 0L)
            }.toList()
    }

    override suspend fun readText(relativePath: String, maxChars: Int): String {
        require(maxChars in 1..WorkspaceFileTools.MAX_READ_CHARS)
        val file = resolve(relativePath)
        require(file.isFile) { "Workspace path is not a file" }
        val byteLimit = maxChars.toLong() * 4 + 4
        val bytes = file.inputStream().use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            var remaining = byteLimit
            while (remaining > 0) {
                val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (count < 0) break
                output.write(buffer, 0, count)
                remaining -= count
            }
            output.toByteArray()
        }
        return String(bytes, Charsets.UTF_8).take(maxChars + 1)
    }

    override suspend fun writeText(relativePath: String, content: String) {
        require(content.length <= WorkspaceFileTools.MAX_WRITE_CHARS) { "Workspace content exceeds the size limit" }
        val target = resolve(relativePath)
        val parent = target.parentFile ?: error("Workspace file has no parent directory")
        require(parent.isDirectory) { "Workspace parent directory does not exist" }
        val temporary = File(parent, ".${target.name}.${UUID.randomUUID()}.tmp")
        try {
            temporary.writeText(content, Charsets.UTF_8)
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }

    override suspend fun createTextFile(relativePath: String) {
        val target = resolve(relativePath)
        val parent = target.parentFile ?: error("Workspace file has no parent directory")
        require(parent.isDirectory) { "Workspace parent directory does not exist" }
        Files.createFile(target.toPath())
    }

    override suspend fun createDirectory(relativePath: String) {
        val target = resolve(relativePath)
        val parent = target.parentFile ?: error("Workspace directory has no parent")
        require(parent.isDirectory) { "Workspace parent directory does not exist" }
        Files.createDirectory(target.toPath())
    }

    override suspend fun deleteTextFile(relativePath: String) {
        val target = resolve(relativePath)
        require(target.isFile) { "Workspace path is not a regular file" }
        Files.delete(target.toPath())
    }

    override suspend fun renameTextFile(relativePath: String, newName: String) {
        require(WorkspaceFileTools.isSafeFileName(newName)) { "Invalid workspace filename" }
        val source = resolve(relativePath)
        require(source.isFile) { "Workspace path is not a regular file" }
        require(source.name != newName) { "Workspace filename is unchanged" }
        val parentPath = relativePath.substringBeforeLast('/', "")
        val destinationPath = if (parentPath.isEmpty()) newName else "$parentPath/$newName"
        val destination = resolve(destinationPath)
        Files.move(source.toPath(), destination.toPath())
    }

    override suspend fun moveTextFile(relativePath: String, targetDirectory: String) {
        require(WorkspaceFileTools.isSafeRelativePath(targetDirectory)) { "Invalid target directory" }
        val source = resolve(relativePath)
        require(source.isFile) { "Workspace path is not a regular file" }
        val directory = resolve(targetDirectory)
        require(directory.isDirectory) { "Workspace target is not an existing directory" }
        if (source.parentFile?.canonicalPath == directory.canonicalPath) return
        Files.move(source.toPath(), File(directory, source.name).toPath())
    }

    private fun resolve(relativePath: String): File {
        require(WorkspaceFileTools.isSafeRelativePath(relativePath)) { "Invalid workspace path" }
        val rootPath = root.canonicalPath
        val candidate = if (relativePath.isEmpty()) root else File(root, relativePath)
        var current = root
        if (relativePath.isNotEmpty()) {
            relativePath.split('/').forEach { segment ->
                current = File(current, segment)
                require(!Files.isSymbolicLink(current.toPath())) { "Workspace symlinks are not allowed" }
            }
        }
        val canonical = candidate.canonicalFile
        require(canonical.path == rootPath || canonical.path.startsWith(rootPath + File.separator)) { "Workspace path escapes root" }
        return canonical
    }
}
