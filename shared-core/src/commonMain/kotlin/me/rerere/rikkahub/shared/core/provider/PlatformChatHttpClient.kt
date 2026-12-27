package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient

/** Creates the platform's default Ktor client without changing TLS certificate validation. */
expect fun createPlatformChatHttpClient(): HttpClient
