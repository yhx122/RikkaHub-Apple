package me.rerere.rikkahub.ui.components.skills

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.skills.SkillPackage
import me.rerere.rikkahub.shared.core.skills.SkillPackageValidator

@Composable
actual fun SkillPackagePickerButton(
    onSkillPackagePicked: (SkillPackage) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    val context = LocalContext.current.applicationContext
    val picked = rememberUpdatedState(onSkillPackagePicked)
    val error = rememberUpdatedState(onError)
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val skillPackage = withContext(Dispatchers.IO) { readSkillDirectory(context, uri) }
                picked.value(skillPackage)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error.value("无法安全导入技能目录；请确认目录中包含有效的 SKILL.md 后重试。")
            }
        }
    }
    Button(onClick = { picker.launch(null) }, enabled = enabled, modifier = modifier) {
        Text("导入技能目录")
    }
}

private fun readSkillDirectory(context: Context, treeUri: Uri): SkillPackage {
    val rootId = DocumentsContract.getTreeDocumentId(treeUri)
    var fileCount = 0
    var totalBytes = 0
    var rootMarkdown: String? = null
    val resources = linkedMapOf<String, String>()
    val visitedDirectories = mutableSetOf<String>()

    fun readDirectory(directoryId: String, prefix: String, depth: Int = 0) {
        require(depth <= 32 && visitedDirectories.add(directoryId))
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, directoryId)
        context.contentResolver.query(
            childrenUri,
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE),
            null,
            null,
            null,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val documentId = cursor.getString(idColumn) ?: error("Missing document ID")
                val name = cursor.getString(nameColumn) ?: error("Missing document name")
                require(name != "." && name != ".." && '/' !in name && '\\' !in name)
                val relativePath = if (prefix.isEmpty()) name else "$prefix/$name"
                require(SkillPackageValidator.isSafeRelativePath(relativePath))
                if (cursor.getString(mimeColumn) == Document.MIME_TYPE_DIR) {
                    readDirectory(documentId, relativePath, depth + 1)
                    continue
                }
                fileCount++
                require(fileCount <= SkillPackageValidator.MAX_FILE_COUNT)
                val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                val bytes = context.contentResolver.openInputStream(fileUri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= SkillPackageValidator.MAX_FILE_BYTES)
                        totalBytes += count
                        require(totalBytes <= SkillPackageValidator.MAX_PACKAGE_BYTES)
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                } ?: error("Could not open imported skill file")
                val content = bytes.decodeToString(throwOnInvalidSequence = true)
                if (relativePath == "SKILL.md") {
                    require(rootMarkdown == null)
                    rootMarkdown = content
                } else {
                    resources[relativePath] = content
                }
            }
        } ?: error("Could not list imported skill directory")
    }

    readDirectory(rootId, "")
    return SkillPackage(rootMarkdown ?: error("The selected directory must contain SKILL.md"), resources)
}
