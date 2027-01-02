package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription as setContentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import me.rerere.rikkahub.shared.core.attachments.decodeChatImageDataUri
import me.rerere.rikkahub.shared.core.attachments.isSupportedChatImageUri

/** Displays a local app-private image or an HTTP(S) image with real decode and failure states. */
@Composable
fun ChatImagePreview(
    uri: String,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
) {
    var retryAttempt by remember(uri) { mutableIntStateOf(0) }
    var fullScreen by remember(uri) { mutableStateOf(false) }
    val imageName = chatImageAccessibilityName(contentDescription)
    val decodedData = remember(uri) { decodeChatImageDataUri(uri) }
    val imageModel: Any = decodedData?.bytes ?: uri
    val supported = if (uri.startsWith("data:", ignoreCase = true)) decodedData != null else isSupportedChatImageUri(uri)
    if (!supported) {
        ImagePreviewFailure(modifier, "不支持的图片地址", imageName)
        return
    }
    key(retryAttempt) {
        SubcomposeAsyncImage(
            model = imageModel,
            contentDescription = imageName,
            modifier = modifier
                .fillMaxWidth()
                .sizeIn(maxWidth = 420.dp, maxHeight = 360.dp)
                .clip(RoundedCornerShape(12.dp)),
            contentScale = ContentScale.Fit,
            loading = {
                Box(modifier = Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.semantics {
                        setContentDescription = chatImageLoadingAccessibilityLabel(imageName)
                        stateDescription = "加载中"
                    })
                }
            },
            error = {
                ImagePreviewFailure(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                    message = "图片加载失败",
                    imageName = imageName,
                    onRetry = { retryAttempt++ },
                )
            },
            success = {
                SubcomposeAsyncImageContent(
                    modifier = Modifier.clickable(role = Role.Button, onClick = { fullScreen = true })
                        .semantics { setContentDescription = chatImagePreviewActionLabel(imageName) },
                )
            },
        )
    }
    LocalImageOcrAction(uri)
    ShareImageAttachmentAction(uri)
    if (fullScreen) {
        FullScreenChatImagePreview(
            uri = uri,
            imageModel = imageModel,
            contentDescription = imageName,
            retryAttempt = retryAttempt,
            onRetry = { retryAttempt++ },
            onDismiss = { fullScreen = false },
        )
    }
}

@Composable
private fun FullScreenChatImagePreview(
    uri: String,
    imageModel: Any,
    contentDescription: String,
    retryAttempt: Int,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    var scale by remember(uri) { mutableFloatStateOf(1f) }
    var translation by remember(uri) { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Black) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val viewport = IntSize(constraints.maxWidth, constraints.maxHeight)
                val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                    scale = (scale * zoomChange).coerceIn(1f, 6f)
                    val maxX = viewport.width * (scale - 1f) / 2f
                    val maxY = viewport.height * (scale - 1f) / 2f
                    translation = if (scale <= 1f) Offset.Zero else Offset(
                        x = (translation.x + panChange.x).coerceIn(-maxX, maxX),
                        y = (translation.y + panChange.y).coerceIn(-maxY, maxY),
                    )
                }
                key(retryAttempt) {
                    SubcomposeAsyncImage(
                        model = imageModel,
                        contentDescription = contentDescription,
                        modifier = Modifier.fillMaxSize()
                            .pointerInput(uri) {
                                detectTapGestures(onDoubleTap = {
                                    scale = if (scale > 1f) 1f else 2.5f
                                    translation = Offset.Zero
                                })
                            }
                            .transformable(transformState)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = translation.x
                                translationY = translation.y
                            }
                            .semantics { setContentDescription = fullScreenChatImageAccessibilityLabel(contentDescription) },
                        contentScale = ContentScale.Fit,
                        loading = {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.semantics {
                                    setContentDescription = chatImageLoadingAccessibilityLabel(contentDescription)
                                    stateDescription = "加载中"
                                })
                            }
                        },
                        error = {
                            ImagePreviewFailure(
                                Modifier.fillMaxSize(),
                                "图片加载失败",
                                contentDescription,
                                onRetry,
                            )
                        },
                        success = { SubcomposeAsyncImageContent() },
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                        .semantics { setContentDescription = "关闭图片预览" },
                ) { Text("关闭") }
            }
        }
    }
}

@Composable
private fun ImagePreviewFailure(
    modifier: Modifier,
    message: String,
    imageName: String,
    onRetry: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                message,
                modifier = Modifier.semantics {
                    setContentDescription = chatImageFailureAccessibilityLabel(imageName, message)
                    stateDescription = message
                    liveRegion = LiveRegionMode.Polite
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            onRetry?.let { retry ->
                TextButton(
                    onClick = retry,
                    modifier = Modifier.semantics {
                        setContentDescription = chatImageRetryAccessibilityLabel(imageName)
                    },
                ) { Text("重试") }
            }
        }
    }
}
