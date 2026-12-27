package me.rerere.rikkahub.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import me.rerere.rikkahub.shared.core.security.CredentialVault

/** Theme state consumed by shared Material 3 Expressive components. */
val LocalDarkMode = compositionLocalOf { false }

/** Original extended semantic palette, supplied by the active RikkaHub theme. */
val LocalExtendColors = compositionLocalOf { lightExtendColors() }

/** Secret storage injected by the app host; UI components never write credentials to preferences. */
val LocalCredentialVault = compositionLocalOf<CredentialVault> {
    error("CredentialVault was not provided by the Apple app host")
}

val MaterialTheme.extendColors
    @Composable
    @ReadOnlyComposable
    get() = LocalExtendColors.current
