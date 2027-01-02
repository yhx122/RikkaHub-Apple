package me.rerere.rikkahub.ui.components.mcp

import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigJsonDecoder
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerConfigRecord
import me.rerere.rikkahub.shared.core.tools.McpRemotePromptResult
import me.rerere.rikkahub.shared.core.tools.McpAuthorizationChallengeHints
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.chat.ChatPart
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class McpServerProfilesPanelStateTest {
    @Test
    fun convertsTextOnlyPromptMessagesIntoOrderedChatDraft() {
        val result = McpRemotePromptResult(messages = listOf(
            Json.parseToJsonElement("""{"role":"user","content":[{"type":"text","text":"Summarize this"},{"type":"text","text":"Keep the image context"}]}""").jsonObject,
            Json.parseToJsonElement("""{"role":"assistant","content":"Include the key points."}""").jsonObject,
        ))

        assertEquals(
            "[user]\nSummarize this\nKeep the image context\n\n[assistant]\nInclude the key points.",
            mcpPromptDraftText(result),
        )
    }

    @Test
    fun promptDraftPreservesImagesAndEmbeddedResourceText() {
        val result = McpRemotePromptResult(messages = listOf(
            Json.parseToJsonElement("""{"role":"user","content":[{"type":"text","text":"Compare these"},{"type":"image","mimeType":"image/png","data":"AA=="},{"type":"resource","resource":{"uri":"file:///guide.md","mimeType":"text/markdown","text":"Use the setup guide"}},{"type":"embeddedResource","resource":{"uri":"file:///diagram.png","mimeType":"image/webp","blob":"AQID"}}]}""").jsonObject,
        ))

        val content = mcpPromptDraftContent(result)
        assertEquals("[user]\nCompare these\n[MCP resource: file:///guide.md]\nUse the setup guide", content?.text)
        assertEquals(
            listOf(
                ChatPart.Image("data:image/png;base64,AA==", "image/png"),
                ChatPart.Image("data:image/webp;base64,AQID", "image/webp"),
            ),
            content?.imageParts,
        )
        kotlin.test.assertFailsWith<IllegalArgumentException> { mcpPromptDraftText(result) }
    }

    @Test
    fun rejectsUnsupportedBinaryPromptContentAndImagesOver24MiB() {
        val documentBlob = McpRemotePromptResult(messages = listOf(
            Json.parseToJsonElement("""{"role":"user","content":[{"type":"resource","resource":{"uri":"file:///data.bin","mimeType":"application/octet-stream","blob":"AA=="}}]}""").jsonObject,
        ))
        val oversizedImage = McpRemotePromptResult(messages = listOf(
            Json.parseToJsonElement("""{"role":"user","content":[{"type":"image","mimeType":"image/png","data":"${"A".repeat(24 * 1024 * 1024 + 4)}"}]}""").jsonObject,
        ))

        kotlin.test.assertFailsWith<IllegalArgumentException> { mcpPromptDraftContent(documentBlob) }
        kotlin.test.assertFailsWith<IllegalArgumentException> { mcpPromptDraftContent(oversizedImage) }
    }

    @Test
    fun rejectsPromptResultsWithoutTextAndBoundsInsertedDraftSize() {
        val longText = McpRemotePromptResult(messages = listOf(
            Json.parseToJsonElement("""{"role":"user","content":"abcdef"}""").jsonObject,
        ))

        assertEquals(null, mcpPromptDraftText(McpRemotePromptResult(messages = emptyList())))
        kotlin.test.assertFailsWith<IllegalArgumentException> { mcpPromptDraftText(longText, maxCharacters = 5) }
    }

    @Test
    fun promptInsertionRejectsEmptyTextAndTrimsAndBoundsTheSelectedDraft() {
        assertEquals(null, mcpPromptInsertionText(null))
        assertEquals(null, mcpPromptInsertionText(" \n \t "))
        assertEquals("[user]\nSummarize this", mcpPromptInsertionText("  [user]\nSummarize this  "))
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            mcpPromptInsertionText("[user]\nabcdef", maxCharacters = 5)
        }
    }

    @Test
    fun reportsMissingImportedHeadersAndReadyCredentialStateWithoutExposingValues() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc","redactedHeaderNames":["Authorization","X-Tenant"],"authorizationRequired":true}]""",
        ).records.single()

        val missing = mcpAuthenticationStatus(server, setOf("authorization"))
        assertEquals(McpAuthenticationState.MISSING_HEADER_CREDENTIALS, missing.state)
        assertEquals(listOf("X-Tenant"), missing.missingHeaderNames)
        assertEquals(
            McpAuthenticationState.READY,
            mcpAuthenticationStatus(server, setOf("authorization", "x-tenant")).state,
        )
    }

    @Test
    fun reportsOauthReauthorizationAndNoAuthSeparately() {
        val importedOAuth = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"sse","id":"oauth","url":"https://mcp.example/sse","authorizationRequired":true}]""",
        ).records.single()
        val publicServer = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"sse","id":"public","url":"https://mcp.example/public"}]""",
        ).records.single()

        assertEquals(McpAuthenticationState.REAUTHENTICATION_REQUIRED, mcpAuthenticationStatus(importedOAuth, emptySet()).state)
        assertEquals(McpAuthenticationState.NOT_REQUIRED, mcpAuthenticationStatus(publicServer, emptySet()).state)
        assertEquals("导入的授权令牌已移除，请重新配置认证", McpAuthenticationState.REAUTHENTICATION_REQUIRED.label())
    }

    @Test
    fun authenticationRepairIsOfferedForMissingCredentialsOrA401ConnectionResult() {
        val publicServer = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"public","url":"https://mcp.example/rpc"}]""",
        ).records.single()
        val importedAuthServer = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"auth","url":"https://mcp.example/private","authorizationRequired":true}]""",
        ).records.single()

        assertEquals(
            false,
            shouldOfferMcpCredentialRepair(mcpAuthenticationStatus(publicServer, emptySet()), null),
        )
        assertEquals(
            true,
            shouldOfferMcpCredentialRepair(mcpAuthenticationStatus(importedAuthServer, emptySet()), null),
        )
        assertEquals(
            true,
            shouldOfferMcpCredentialRepair(
                mcpAuthenticationStatus(publicServer, emptySet()),
                McpProfileConnectionTestResult.AuthenticationRequired,
            ),
        )
    }

    @Test
    fun connectionResultsContainOnlySafeStatusAndToolCount() {
        assertEquals(
            "连接成功，发现 3 个工具；未执行任何工具。",
            McpProfileConnectionTestResult.Connected(3).label(),
        )
        assertEquals("认证失败；请检查密钥并重试。", McpProfileConnectionTestResult.AuthenticationRequired.label())
        assertEquals("连接失败；请检查服务器地址和网络后重试。", McpProfileConnectionTestResult.Failed.label())
    }

    @Test
    fun inFlightConnectionResultIsDiscardedAfterProfileOrCredentialChanges() {
        val tested = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc"}]""",
        ).records.single()

        assertEquals(true, isCurrentMcpConnectionTestResult(tested, tested, 3, 3))
        assertEquals(false, isCurrentMcpConnectionTestResult(tested, tested.copy(url = "https://new.example/rpc"), 3, 3))
        assertEquals(false, isCurrentMcpConnectionTestResult(tested, null, 3, 3))
        assertEquals(false, isCurrentMcpConnectionTestResult(tested, tested, 3, 4))
    }

    @Test
    fun authenticationFailureCanCarrySafeDiscoveryHintsWithoutStartingAuthorization() {
        val result = McpProfileConnectionTestResult.AuthenticationChallenge(
            McpAuthorizationChallengeHints(
                resourceMetadataUrl = "https://auth.example.test/.well-known/oauth-protected-resource",
                authorizationServerUrls = listOf("https://login.example.test"),
            ),
        )

        assertEquals(true, shouldOfferMcpCredentialRepair(McpAuthenticationStatus(McpAuthenticationState.NOT_REQUIRED), result))
        assertEquals(
            listOf("https://login.example.test"),
            (result as McpProfileConnectionTestResult.AuthenticationChallenge).authorizationHints.authorizationServerUrls,
        )
    }

    @Test
    fun profileConnectionResultIsInvalidatedOnlyWhenConnectionConfigurationChanges() {
        val original = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc","redactedHeaderNames":["Authorization"],"authorizationRequired":true}]""",
        ).records.single()
        val results = mapOf("server" to McpProfileConnectionTestResult.Connected(2), "other" to McpProfileConnectionTestResult.Connected(1))

        assertEquals(results, invalidateMcpConnectionResultAfterProfileSave(results, original, original.copy(name = "Renamed")))
        assertEquals(
            mapOf("other" to McpProfileConnectionTestResult.Connected(1)),
            invalidateMcpConnectionResultAfterProfileSave(results, original, original.copy(url = "https://mcp.example/new")),
        )
        assertEquals(
            mapOf("other" to McpProfileConnectionTestResult.Connected(1)),
            invalidateMcpConnectionResultAfterProfileSave(
                results,
                original,
                original.copy(transport = me.rerere.rikkahub.shared.core.tools.McpHttpTransport.SSE),
            ),
        )
    }

    @Test
    fun browserOffersRetryOnlyAfterFailedUnloadedRequest() {
        assertEquals(true, shouldOfferMcpBrowserRetry(loading = false, hasLoadedResult = false, error = "offline"))
        assertEquals(false, shouldOfferMcpBrowserRetry(loading = true, hasLoadedResult = false, error = "offline"))
        assertEquals(false, shouldOfferMcpBrowserRetry(loading = false, hasLoadedResult = true, error = null))
        assertEquals(false, shouldOfferMcpBrowserRetry(loading = false, hasLoadedResult = false, error = null))
    }

    @Test
    fun loadedPromptAndResourceCatalogsCanRefreshOnlyWhenIdle() {
        assertEquals(true, canRefreshMcpCatalog(loading = false))
        assertEquals(false, canRefreshMcpCatalog(loading = true))
    }

    @Test
    fun disabledServerCannotOpenLivePromptOrResourceBrowsers() {
        assertEquals(true, canBrowseMcpServer(enabled = true, busy = false))
        assertEquals(false, canBrowseMcpServer(enabled = false, busy = false))
        assertEquals(false, canBrowseMcpServer(enabled = true, busy = true))
    }

    @Test
    fun resourceReadOffersInPlaceRetryAfterFailureOnly() {
        assertEquals(true, shouldOfferMcpResourceReadRetry(loading = false, selectedUri = "file:///guide.md", hasLoadedContents = false, error = "offline"))
        assertEquals(false, shouldOfferMcpResourceReadRetry(loading = true, selectedUri = "file:///guide.md", hasLoadedContents = false, error = "offline"))
        assertEquals(false, shouldOfferMcpResourceReadRetry(loading = false, selectedUri = null, hasLoadedContents = false, error = "offline"))
        assertEquals(false, shouldOfferMcpResourceReadRetry(loading = false, selectedUri = "file:///guide.md", hasLoadedContents = true, error = "offline"))
        assertEquals(false, shouldOfferMcpResourceReadRetry(loading = false, selectedUri = "file:///guide.md", hasLoadedContents = false, error = null))
    }

    @Test
    fun staleResourceReadCannotReplaceANewerSelectionOrRetry() {
        val first = McpResourceReadRequest("file:///first.md", revision = 4)

        assertEquals(true, isCurrentMcpResourceReadRequest(first, "file:///first.md", currentRevision = 4))
        assertEquals(false, isCurrentMcpResourceReadRequest(first, "file:///second.md", currentRevision = 4))
        assertEquals(false, isCurrentMcpResourceReadRequest(first, "file:///first.md", currentRevision = 5))
        assertEquals(false, isCurrentMcpResourceReadRequest(first, null, currentRevision = 5))
    }

    @Test
    fun stalePromptPreviewCannotApplyAfterSelectionArgumentsOrRequestChange() {
        val request = McpPromptPreviewRequest("summarize", mapOf("format" to "brief"), revision = 4)

        assertEquals(true, isCurrentMcpPromptPreviewRequest(request, "summarize", mapOf("format" to "brief"), currentRevision = 4))
        assertEquals(false, isCurrentMcpPromptPreviewRequest(request, "translate", mapOf("format" to "brief"), currentRevision = 4))
        assertEquals(false, isCurrentMcpPromptPreviewRequest(request, "summarize", mapOf("format" to "detailed"), currentRevision = 4))
        assertEquals(false, isCurrentMcpPromptPreviewRequest(request, "summarize", mapOf("format" to "brief"), currentRevision = 5))
    }

    @Test
    fun failedProfileSaveRestoresHeaderCredential() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc","redactedHeaderNames":["Authorization"],"authorizationRequired":true}]""",
        ).records.single()
        val vault = TestCredentialVault(mutableMapOf("server" to mutableMapOf("header:authorization" to "Bearer secret")))

        val result = removeMcpHeaderCredential(server, "Authorization", vault) { false }

        assertEquals(McpHeaderCredentialRemovalResult.PROFILE_SAVE_FAILED, result)
        assertEquals("Bearer secret", vault.getSecret("server", "header:authorization"))
    }

    @Test
    fun successfulProfileSaveRemovesHeaderCredential() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc","redactedHeaderNames":["Authorization"],"authorizationRequired":true}]""",
        ).records.single()
        val vault = TestCredentialVault(mutableMapOf("server" to mutableMapOf("header:authorization" to "Bearer secret")))

        val result = removeMcpHeaderCredential(server, "Authorization", vault) { true }

        assertEquals(McpHeaderCredentialRemovalResult.REMOVED, result)
        assertEquals(null, vault.getSecret("server", "header:authorization"))
    }

    @Test
    fun successfulHeaderCredentialSavePersistsSecretAndVisibleName() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc"}]""",
        ).records.single()
        val vault = TestCredentialVault(mutableMapOf())
        var saved: AndroidMcpServerConfigRecord? = null

        val result = saveMcpHeaderCredential(server, "X-Tenant", "acme", vault) { saved = it; true }

        assertEquals(McpHeaderCredentialSaveResult.SAVED, result)
        assertEquals("acme", vault.getSecret("server", "header:x-tenant"))
        assertEquals(listOf("X-Tenant"), saved?.headerNames)
        assertEquals(true, saved?.requiresAuthorization)
    }

    @Test
    fun failedNewHeaderProfileSaveRemovesOrphanSecret() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc"}]""",
        ).records.single()
        val vault = TestCredentialVault(mutableMapOf())

        val result = saveMcpHeaderCredential(server, "X-Tenant", "acme", vault) { false }

        assertEquals(McpHeaderCredentialSaveResult.PROFILE_SAVE_FAILED, result)
        assertEquals(null, vault.getSecret("server", "header:x-tenant"))
    }

    @Test
    fun failedHeaderUpdateRestoresPreviousSecret() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc","redactedHeaderNames":["X-Tenant"]}]""",
        ).records.single()
        val vault = TestCredentialVault(mutableMapOf("server" to mutableMapOf("header:x-tenant" to "old")))

        val result = saveMcpHeaderCredential(server, "x-tenant", "new", vault) { false }

        assertEquals(McpHeaderCredentialSaveResult.PROFILE_SAVE_FAILED, result)
        assertEquals("old", vault.getSecret("server", "header:x-tenant"))
    }

    @Test
    fun reportsHeaderCredentialRollbackFailure() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc","redactedHeaderNames":["X-Tenant"]}]""",
        ).records.single()
        val vault = TestCredentialVault(
            mutableMapOf("server" to mutableMapOf("header:x-tenant" to "old")),
            setResults = mutableListOf(true, false),
        )

        val result = saveMcpHeaderCredential(server, "X-Tenant", "new", vault) { false }

        assertEquals(McpHeaderCredentialSaveResult.ROLLBACK_FAILED, result)
    }

    @Test
    fun serverRemovalDeletesAllHeaderSecretsAndDoesNotRemoveWhenCatalogSaveFails() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc","redactedHeaderNames":["Authorization","X-Tenant"]}]""",
        ).records.single()
        val vault = TestCredentialVault(mutableMapOf("server" to mutableMapOf(
            "header:authorization" to "Bearer secret",
            "header:x-tenant" to "acme",
        )))

        val result = removeMcpServerWithCredentials(server, vault) { false }

        assertEquals(McpServerRemovalResult.CATALOG_REMOVE_FAILED, result)
        assertEquals("Bearer secret", vault.getSecret("server", "header:authorization"))
        assertEquals("acme", vault.getSecret("server", "header:x-tenant"))
    }

    @Test
    fun successfulServerRemovalDeletesAssociatedHeaderSecrets() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc","redactedHeaderNames":["Authorization","X-Tenant"]}]""",
        ).records.single()
        val vault = TestCredentialVault(mutableMapOf("server" to mutableMapOf(
            "header:authorization" to "Bearer secret",
            "header:x-tenant" to "acme",
        )))

        val result = removeMcpServerWithCredentials(server, vault) { true }

        assertEquals(McpServerRemovalResult.REMOVED, result)
        assertEquals(null, vault.getSecret("server", "header:authorization"))
        assertEquals(null, vault.getSecret("server", "header:x-tenant"))
    }

    @Test
    fun serverRemovalReportsRollbackFailureWhenSecretCannotBeRestored() {
        val server = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"streamable_http","id":"server","url":"https://mcp.example/rpc","redactedHeaderNames":["Authorization","X-Tenant"]}]""",
        ).records.single()
        val vault = TestCredentialVault(
            mutableMapOf("server" to mutableMapOf(
                "header:authorization" to "Bearer secret",
                "header:x-tenant" to "acme",
            )),
            setResults = mutableListOf(false),
        )

        val result = removeMcpServerWithCredentials(server, vault) { false }

        assertEquals(McpServerRemovalResult.ROLLBACK_FAILED, result)
    }

    private class TestCredentialVault(
        private val values: MutableMap<String, MutableMap<String, String>>,
        private val setResults: MutableList<Boolean> = mutableListOf(),
        private val removeResults: MutableList<Boolean> = mutableListOf(),
    ) : CredentialVault {
        override fun getSecret(providerId: String, credentialName: String): String? = values[providerId]?.get(credentialName)

        override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
            val result = if (setResults.isEmpty()) true else setResults.removeAt(0)
            if (!result) return false
            values.getOrPut(providerId) { mutableMapOf() }[credentialName] = value
            return true
        }

        override fun removeSecret(providerId: String, credentialName: String): Boolean {
            val result = if (removeResults.isEmpty()) true else removeResults.removeAt(0)
            if (!result) return false
            return values[providerId]?.remove(credentialName) != null
        }
    }
}
