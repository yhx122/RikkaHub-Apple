package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

actual fun createPlatformChatHttpClient(): HttpClient = HttpClient(Darwin) {
    // Never forward provider-specific API keys or tenant headers to a redirect target.
    followRedirects = false
}
