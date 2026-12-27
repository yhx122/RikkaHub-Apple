package me.rerere.rikkahub.shared.core.security.oauth

/** Platform implementation uses SecureRandom/MessageDigest on Android and Security/CommonCrypto on Apple. */
expect val platformOAuthPkceCrypto: OAuthPkceCrypto
