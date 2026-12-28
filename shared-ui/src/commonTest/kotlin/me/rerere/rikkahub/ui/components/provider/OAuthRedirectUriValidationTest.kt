package me.rerere.rikkahub.ui.components.provider

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rerere.rikkahub.shared.core.provider.OAuthClientConfig
import me.rerere.rikkahub.shared.core.security.oauth.OAuthFlowResult

class OAuthRedirectUriValidationTest {
    @Test
    fun validRedirectReportsParsedSchemeAndHost() {
        val check = assertIs<OAuthRedirectUriCheck.Valid>(checkOAuthRedirectUri(" rikkahub://oauth/callback "))
        assertEquals("rikkahub", check.scheme)
        assertEquals("oauth", check.host)
        assertEquals(
            "回调目标：rikkahub://oauth。请确保该 URI 与 OAuth 应用注册值完全一致。",
            check.setupMessage(),
        )
    }

    @Test
    fun missingAndMalformedAuthorityAreExplained() {
        assertEquals(OAuthRedirectUriCheck.Empty, checkOAuthRedirectUri("  "))
        assertEquals(
            "回调 URI 必须包含 scheme://host，例如 rikkahub://oauth/callback。",
            assertIs<OAuthRedirectUriCheck.Invalid>(checkOAuthRedirectUri("oauth/callback")).message,
        )
        assertEquals(
            "回调 URI 必须包含 host，例如 rikkahub://oauth/callback。",
            assertIs<OAuthRedirectUriCheck.Invalid>(checkOAuthRedirectUri("rikkahub:///callback")).message,
        )
    }

    @Test
    fun credentialsQueryAndFragmentAreRejected() {
        assertIs<OAuthRedirectUriCheck.Invalid>(checkOAuthRedirectUri("rikkahub://user:secret@oauth/callback"))
        assertIs<OAuthRedirectUriCheck.Invalid>(checkOAuthRedirectUri("rikkahub://oauth/callback?state=x"))
        assertIs<OAuthRedirectUriCheck.Invalid>(checkOAuthRedirectUri("rikkahub://oauth/callback#result"))
    }

    @Test
    fun oauthLaunchRequiresSavedDraftAndNoPendingTransaction() {
        val saved = OAuthClientConfig(
            "https://auth.test/authorize",
            "https://auth.test/token",
            "client",
            "rikkahub://oauth/callback",
            scope = "profile email",
            resources = listOf("api-one", "api-two"),
        )
        fun canStart(
            tokenEndpoint: String = saved.tokenEndpoint,
            resources: String = "api-one, api-two",
            pending: Boolean = false,
        ) = canStartProviderOAuth(
            savedConfig = saved,
            authorizationEndpoint = saved.authorizationEndpoint,
            tokenEndpoint = tokenEndpoint,
            clientId = saved.clientId,
            redirectUri = saved.redirectUri,
            scope = saved.scope.orEmpty(),
            resources = resources,
            redirectUriValid = true,
            interactionEnabled = true,
            loadFailed = false,
            pending = pending,
        )

        assertEquals(true, canStart())
        assertEquals(false, canStart(tokenEndpoint = "https://other.test/token"))
        assertEquals(false, canStart(resources = "api-one, changed"))
        assertEquals(false, canStart(pending = true))
    }

    @Test
    fun cancelledAuthorizationCanRetryButStoredAuthorizationCannot() {
        val cancelled = providerOAuthAttemptFeedback(OAuthFlowResult.Cancelled)
        assertEquals("OAuth 授权已取消。", cancelled.message)
        assertTrue(cancelled.canRetry)

        val stored = providerOAuthAttemptFeedback(OAuthFlowResult.Stored)
        assertEquals("OAuth 授权成功，令牌已安全保存。", stored.message)
        assertFalse(stored.canRetry)
    }

    @Test
    fun callbackAndExchangeFailuresRemainRetryableAndDoNotExposeProviderPayloads() {
        val failures = listOf(
            OAuthFlowResult.StateMismatch,
            OAuthFlowResult.ProviderRejected,
            OAuthFlowResult.InvalidCallback,
            OAuthFlowResult.TokenExchangeFailed,
            OAuthFlowResult.SecureStoreFailed,
        )
        failures.forEach { result ->
            val feedback = providerOAuthAttemptFeedback(result)
            assertTrue(feedback.message.isNotBlank())
            assertTrue(feedback.canRetry)
            assertFalse(feedback.message.contains("access_token", ignoreCase = true))
        }
    }

    @Test
    fun switchingProfilesInvalidatesTheOldSavedDraftAndPendingFlowBlocksRetry() {
        val old = OAuthClientConfig("https://old.test/auth", "https://old.test/token", "old", "rikkahub://oauth/callback")
        val next = OAuthClientConfig("https://new.test/auth", "https://new.test/token", "new", "rikkahub://oauth/callback")
        fun canStart(saved: OAuthClientConfig, pending: Boolean = false) = canStartProviderOAuth(
            savedConfig = saved,
            authorizationEndpoint = next.authorizationEndpoint,
            tokenEndpoint = next.tokenEndpoint,
            clientId = next.clientId,
            redirectUri = next.redirectUri,
            scope = "",
            resources = "",
            redirectUriValid = true,
            interactionEnabled = true,
            loadFailed = false,
            pending = pending,
        )

        assertFalse(canStart(old))
        assertTrue(canStart(next))
        assertFalse(canStart(next, pending = true))
    }
}
