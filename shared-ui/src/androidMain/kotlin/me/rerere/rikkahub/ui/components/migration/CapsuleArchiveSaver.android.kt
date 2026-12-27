package me.rerere.rikkahub.ui.components.migration

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resumeWithException

@Composable
actual fun rememberPlatformCapsuleArchiveSaver(): PlatformCapsuleArchiveSaver {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<PendingArchiveSave?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val save = pending ?: return@rememberLauncherForActivityResult
        pending = null
        val continuation = save.continuation
        if (uri == null) {
            if (continuation.isActive) continuation.resumeWithException(CapsuleArchiveSaveCancelledException())
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                if (!continuation.isActive) return@launch
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt")
                        ?: error("Could not open the selected archive destination")
                    output.use {
                        it.write(save.bytes)
                        it.flush()
                    }
                }
                if (continuation.isActive) continuation.resumeWith(Result.success(Unit))
            } catch (cancelled: CancellationException) {
                continuation.cancel(cancelled)
            } catch (failure: Exception) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(failure))
            }
        }
    }

    return remember(context, launcher) {
        PlatformCapsuleArchiveSaver { suggestedFileName, archiveBytes ->
            val issue = capsuleExportArchiveIssue(archiveBytes.size.toLong())
            require(issue == null) { issue ?: "Archive is invalid" }
            suspendCancellableCoroutine { continuation ->
                check(pending == null) { "A capsule archive save is already active" }
                pending = PendingArchiveSave(continuation, archiveBytes)
                continuation.invokeOnCancellation {
                    if (pending?.continuation === continuation) pending = null
                }
                if (!continuation.isActive) return@suspendCancellableCoroutine
                try {
                    launcher.launch(capsuleArchiveSuggestedFileName(suggestedFileName))
                } catch (failure: Exception) {
                    pending = null
                    continuation.resumeWithException(failure)
                }
            }
        }
    }
}

private data class PendingArchiveSave(val continuation: CancellableContinuation<Unit>, val bytes: ByteArray)
