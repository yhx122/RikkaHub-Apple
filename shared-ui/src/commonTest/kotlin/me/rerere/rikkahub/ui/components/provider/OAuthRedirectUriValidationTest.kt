package me.rerere.rikkahub.ui.components.provider

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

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
}
