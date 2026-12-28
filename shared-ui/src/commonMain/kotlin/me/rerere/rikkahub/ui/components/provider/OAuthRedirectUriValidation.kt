package me.rerere.rikkahub.ui.components.provider

import io.ktor.http.Url
import me.rerere.rikkahub.shared.core.provider.OAuthClientConfig
import me.rerere.rikkahub.shared.core.security.oauth.OAuthFlowResult

sealed interface OAuthRedirectUriCheck {
    data object Empty : OAuthRedirectUriCheck
    data class Invalid(val message: String) : OAuthRedirectUriCheck
    data class Valid(val scheme: String, val host: String) : OAuthRedirectUriCheck
}

/** Mirrors provider persistence constraints and exposes the parsed target for setup feedback. */
fun checkOAuthRedirectUri(value: String): OAuthRedirectUriCheck {
    val uriText = value.trim()
    if (uriText.isEmpty()) return OAuthRedirectUriCheck.Empty
    val schemeEnd = uriText.indexOf("://")
    if (schemeEnd <= 0 || !uriText.substring(0, schemeEnd).matches(Regex("[A-Za-z][A-Za-z0-9+.-]*"))) {
        return OAuthRedirectUriCheck.Invalid("回调 URI 必须包含 scheme://host，例如 rikkahub://oauth/callback。")
    }
    if ('?' in uriText) return OAuthRedirectUriCheck.Invalid("回调 URI 不应包含查询参数；授权码和 state 会由系统回调提供。")
    if ('#' in uriText) return OAuthRedirectUriCheck.Invalid("回调 URI 不应包含 fragment。")

    // Ktor's Url parser may promote the first path segment to `host` for custom
    // schemes with an empty authority (for example, rikkahub:///callback).
    // Check the literal authority before trusting the parsed host.
    val rawAuthority = uriText.substring(schemeEnd + 3).substringBefore('/').trim()
    if (rawAuthority.isEmpty()) {
        return OAuthRedirectUriCheck.Invalid("回调 URI 必须包含 host，例如 rikkahub://oauth/callback。")
    }

    val parsed = runCatching { Url(uriText) }.getOrNull()
        ?: return OAuthRedirectUriCheck.Invalid("回调 URI 格式无效。")
    if (!parsed.user.isNullOrEmpty() || !parsed.password.isNullOrEmpty()) {
        return OAuthRedirectUriCheck.Invalid("回调 URI 不应包含用户名或密码。")
    }
    val host = parsed.host?.takeIf(String::isNotBlank)
        ?: return OAuthRedirectUriCheck.Invalid("回调 URI 必须包含 host，例如 rikkahub://oauth/callback。")
    if (!parsed.parameters.isEmpty() || parsed.fragment.isNotEmpty()) {
        return OAuthRedirectUriCheck.Invalid("回调 URI 不应包含查询参数或 fragment。")
    }
    return OAuthRedirectUriCheck.Valid(parsed.protocol.name, host)
}

fun OAuthRedirectUriCheck.setupMessage(): String? = when (this) {
    OAuthRedirectUriCheck.Empty -> "请填写 OAuth 回调 URI。"
    is OAuthRedirectUriCheck.Invalid -> message
    is OAuthRedirectUriCheck.Valid -> "回调目标：$scheme://$host。请确保该 URI 与 OAuth 应用注册值完全一致。"
}

internal data class ProviderOAuthAttemptFeedback(
    val message: String,
    val canRetry: Boolean,
)

/** Keep callback failures actionable without exposing authorization codes or token responses. */
internal fun providerOAuthAttemptFeedback(result: OAuthFlowResult): ProviderOAuthAttemptFeedback = when (result) {
    OAuthFlowResult.Cancelled -> ProviderOAuthAttemptFeedback("OAuth 授权已取消。", canRetry = true)
    OAuthFlowResult.Stored -> ProviderOAuthAttemptFeedback("OAuth 授权成功，令牌已安全保存。", canRetry = false)
    OAuthFlowResult.StateMismatch -> ProviderOAuthAttemptFeedback("OAuth 回调 state 不匹配；请重新授权。", canRetry = true)
    OAuthFlowResult.ProviderRejected -> ProviderOAuthAttemptFeedback("OAuth 提供方拒绝了授权。", canRetry = true)
    OAuthFlowResult.InvalidCallback -> ProviderOAuthAttemptFeedback("OAuth 回调无效或已处理。", canRetry = true)
    OAuthFlowResult.TokenExchangeFailed -> ProviderOAuthAttemptFeedback("OAuth token exchange 失败；请检查端点和客户端配置。", canRetry = true)
    OAuthFlowResult.SecureStoreFailed -> ProviderOAuthAttemptFeedback("OAuth 令牌无法安全写入设备。", canRetry = true)
}

/** OAuth launch always uses the saved profile; do not start from stale or concurrently pending UI state. */
internal fun canStartProviderOAuth(
    savedConfig: OAuthClientConfig?,
    authorizationEndpoint: String,
    tokenEndpoint: String,
    clientId: String,
    redirectUri: String,
    scope: String,
    resources: String,
    redirectUriValid: Boolean,
    interactionEnabled: Boolean,
    loadFailed: Boolean,
    pending: Boolean,
): Boolean {
    if (!interactionEnabled || loadFailed || pending || !redirectUriValid || savedConfig == null) return false
    val draftResources = resources.split(',').map(String::trim).filter(String::isNotEmpty)
    return savedConfig.authorizationEndpoint == authorizationEndpoint.trim() &&
        savedConfig.tokenEndpoint == tokenEndpoint.trim() &&
        savedConfig.clientId == clientId.trim() &&
        savedConfig.redirectUri == redirectUri.trim() &&
        savedConfig.scope == scope.trim().takeIf(String::isNotEmpty) &&
        savedConfig.resources == draftResources
}
