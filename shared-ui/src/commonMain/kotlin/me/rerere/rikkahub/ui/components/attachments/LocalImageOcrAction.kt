package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Optional platform OCR for app-owned image attachments. Platforms without on-device OCR may hide it. */
@Composable
expect fun LocalImageOcrAction(uri: String, modifier: Modifier = Modifier)
