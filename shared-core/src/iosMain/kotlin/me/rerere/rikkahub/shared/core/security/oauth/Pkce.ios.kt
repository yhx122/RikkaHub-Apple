package me.rerere.rikkahub.shared.core.security.oauth

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.usePinned
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

@OptIn(ExperimentalForeignApi::class)
object AppleOAuthPkceCrypto : OAuthPkceCrypto {
    override fun secureRandomBytes(size: Int): ByteArray {
        require(size > 0) { "Random byte count must be positive" }
        val bytes = ByteArray(size)
        val status = bytes.usePinned { pinned ->
            SecRandomCopyBytes(kSecRandomDefault, size.toULong(), pinned.addressOf(0))
        }
        check(status == errSecSuccess) { "Secure random source failed" }
        return bytes
    }

    override fun sha256(data: ByteArray): ByteArray {
        return Sha256.digest(data)
    }
}

actual val platformOAuthPkceCrypto: OAuthPkceCrypto = AppleOAuthPkceCrypto
