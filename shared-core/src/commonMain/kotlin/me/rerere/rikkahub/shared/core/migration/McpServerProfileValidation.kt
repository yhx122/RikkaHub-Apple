package me.rerere.rikkahub.shared.core.migration

/** Validates non-secret MCP endpoint fields before they are sent to the platform catalog store. */
fun validateMcpServerProfile(
    name: String,
    url: String,
    existing: List<AndroidMcpServerConfigRecord>,
    editingId: String? = null,
): String? {
    if (name.isBlank()) return "请输入服务器名称。"
    val normalizedUrl = url.trim()
    if (normalizedUrl.any { it.code < 0x20 || it.code == 0x7f } ||
        (!normalizedUrl.startsWith("https://", true) && !normalizedUrl.startsWith("http://", true))
    ) return "请输入有效的 HTTP 或 HTTPS 地址。"
    val authority = normalizedUrl.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isBlank() || '@' in authority || ' ' in authority) return "服务器地址不能包含账号或密码。"
    val parameterText = listOf(
        normalizedUrl.substringAfter('?', "").substringBefore('#'),
        normalizedUrl.substringAfter('#', ""),
    ).joinToString("&")
    val hasCredentialParameter = parameterText.split('&').any { part ->
        val key = part.substringBefore('=').lowercase()
            .replace("%5f", "").replace("%2d", "").replace("_", "").replace("-", "")
        listOf("authorization", "credential", "password", "secret", "token", "apikey", "accesskey").any(key::contains)
    }
    if (hasCredentialParameter) return "请移除地址中的密钥或授权参数。"
    if (existing.any { it.id != editingId && it.url.equals(normalizedUrl, ignoreCase = true) }) return "此服务器地址已添加。"
    return null
}
