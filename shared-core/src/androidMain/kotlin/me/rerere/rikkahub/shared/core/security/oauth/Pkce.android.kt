package me.rerere.rikkahub.shared.core.security.oauth

import java.security.MessageDigest
import java.security.SecureRandom

object AndroidOAuthPkceCrypto : OAuthPkceCrypto {
    private val secureRandom = SecureRandom()

    override fun secureRandomBytes(size: Int): ByteArray {
        require(size > 0) { "Random byte count must be positive" }
        return ByteArray(size).also(secureRandom::nextBytes)
    }

    override fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)
}

actual val platformOAuthPkceCrypto: OAuthPkceCrypto = AndroidOAuthPkceCrypto
