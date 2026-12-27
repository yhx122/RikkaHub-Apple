package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent

/** Displays a local app-private image or an HTTP(S) image with real decode and failure states. */
@Composable
fun ChatImagePreview(
    uri: String,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
) {
    var retryAttempt by remember(uri) { mutableIntStateOf(0) }
    if (!isSupportedChatImageUri(uri)) {
        ImagePreviewFailure(modifier, "不支持的图片地址")
        return
    }
    key(retryAttempt) {
        SubcomposeAsyncImage(
            model = uri,
            contentDescription = contentDescription,
            modifier = modifier
                .fillMaxWidth()
                .sizeIn(maxWidth = 420.dp, maxHeight = 360.dp)
                .clip(RoundedCornerShape(12.dp)),
            contentScale = ContentScale.Fit,
        ) {
            when (painter.state) {
                is coil3.compose.AsyncImagePainter.State.Loading -> Box(
                    modifier = Modifier.size(72.dp),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }

                is coil3.compose.AsyncImagePainter.State.Error -> ImagePreviewFailure(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                    message = "图片加载失败",
                    onRetry = { retryAttempt++ },
                )

                else -> SubcomposeAsyncImageContent()
            }
        }
    }
}

internal fun isSupportedChatImageUri(uri: String): Boolean =
    uri.startsWith("file://", ignoreCase = true) ||
        uri.startsWith("http://", ignoreCase = true) ||
        uri.startsWith("https://", ignoreCase = true)

@Composable
private fun ImagePreviewFailure(modifier: Modifier, message: String, onRetry: (() -> Unit)? = null) {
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
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            onRetry?.let { retry -> TextButton(onClick = retry) { Text("重试") } }
        }
    }
}
