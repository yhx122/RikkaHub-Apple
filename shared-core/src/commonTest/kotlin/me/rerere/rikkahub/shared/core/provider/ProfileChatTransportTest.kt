package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.flow.toList
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.chat.StreamingChatSession
import me.rerere.rikkahub.shared.core.assistant.PromptInjection
import me.rerere.rikkahub.shared.core.assistant.PromptInjectionCatalog
import me.rerere.rikkahub.shared.core.assistant.PromptInjectionPosition
import me.rerere.rikkahub.shared.core.assistant.PromptLorebook
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.security.oauth.OAuthCredentialVaultStore
import me.rerere.rikkahub.shared.core.skills.SkillRepositoryResult
import me.rerere.rikkahub.shared.core.skills.AgentSkillTools
import me.rerere.rikkahub.shared.core.skills.SkillStore
import me.rerere.rikkahub.shared.core.skills.SkillsRepository
import me.rerere.rikkahub.shared.core.skills.StoredSkill
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileChatTransportTest {
    @Test
    fun assistantVaultHeadersReachTheActualProviderRequest() = runTest {
        val profile = OpenAiCompatibleProfile(
            id = "assistant-header-provider",
            name = "Header Provider",
            baseUrl = "https://api.test/v1",
            modelId = "model",
            customHeaderNames = listOf("X-Tenant"),
        )
        var tenantHeader: String? = null
        val client = HttpClient(MockEngine { request ->
            tenantHeader = request.headers["X-Tenant"]
            respond(ByteReadChannel("data: [DONE]\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val transport = ProfileChatTransport(
                client,
                RecordingVault(mapOf((profile.id to "header:X-Tenant") to "model-tenant-secret")),
                loadAssistantHeaders = { assistantId ->
                    assertEquals("assistant-with-secret", assistantId)
                    listOf("X-Tenant" to "assistant-tenant-secret")
                },
            ) { ProviderProfileCatalog(listOf(profile), profile.id) }
            val conversation = ChatConversation(
                "assistant-header-chat", "assistant-with-secret", createdAtEpochMillis = 1,
                config = ConversationConfig(providerId = profile.id),
            )

            transport.stream(conversation, emptyList()).toList()

            assertEquals("model-tenant-secret", tenantHeader)
        } finally {
            client.close()
        }
    }

    @Test
    fun nativeProviderHeaderOverridesSameAssistantHeaderAndIsSentOnce() = runTest {
        val profile = OpenAiCompatibleProfile(
            id = "assistant-header-native-provider",
            name = "Native Header Provider",
            baseUrl = "https://api.test",
            modelId = "model",
            customHeaderNames = listOf("X-Tenant"),
            protocol = ProviderProtocol.ANTHROPIC,
        )
        var tenantHeaders: List<String>? = null
        val client = HttpClient(MockEngine { request ->
            tenantHeaders = request.headers.getAll("X-Tenant")
            respond(ByteReadChannel("event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val transport = ProfileChatTransport(
                client,
                RecordingVault(mapOf((profile.id to "header:X-Tenant") to "model-tenant-secret")),
                loadAssistantHeaders = { listOf("X-Tenant" to "assistant-tenant-secret") },
            ) { ProviderProfileCatalog(listOf(profile), profile.id) }
            val conversation = ChatConversation(
                "native-assistant-header-chat", "assistant-with-secret", createdAtEpochMillis = 1,
                config = ConversationConfig(providerId = profile.id),
            )

            transport.stream(conversation, emptyList()).toList()

            assertEquals(listOf("model-tenant-secret"), tenantHeaders)
        } finally {
            client.close()
        }
    }

    @Test
    fun openAiResponsesProfileUsesResponsesSseEndpointForConversation() = runTest {
        val profile = OpenAiCompatibleProfile(
            id = "responses-provider",
            name = "OpenAI Responses",
            baseUrl = "https://api.test/v1",
            modelId = "gpt-response-test",
            protocol = ProviderProtocol.OPENAI_RESPONSES,
        )
        var requestedUrl = ""
        var requestedAuthorization: String? = null
        val client = HttpClient(MockEngine { request ->
            requestedUrl = request.url.toString()
            requestedAuthorization = request.headers[HttpHeaders.Authorization]
            val sse = """data: {"type":"response.output_text.delta","item_id":"msg-1","delta":"response works"}

data: {"type":"response.completed","response":{"usage":{"input_tokens":3,"output_tokens":2}}}

"""
            respond(ByteReadChannel(sse.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val transport = ProfileChatTransport(
                client,
                RecordingVault(mapOf((profile.id to OpenAiCompatibleModelDiscovery.API_KEY_CREDENTIAL) to "profile-key")),
            ) { ProviderProfileCatalog(listOf(profile), profile.id) }
            val conversation = ChatConversation(
                "responses-chat",
                "assistant",
                createdAtEpochMillis = 1,
                config = ConversationConfig(providerId = profile.id),
            )
            val userMessage = me.rerere.rikkahub.shared.core.chat.ChatMessage(
                role = ChatRole.USER,
                parts = listOf(ChatPart.Text("hello")),
                createdAtEpochMillis = 2,
            )

            val events = transport.stream(conversation, listOf(userMessage)).toList()

            assertEquals("https://api.test/v1/responses", requestedUrl)
            assertEquals("Bearer profile-key", requestedAuthorization)
            assertTrue(events.contains(ChatStreamEvent.TextDelta("response works")))
            assertTrue(events.contains(ChatStreamEvent.Finished("completed")))
        } finally {
            client.close()
        }
    }

    @Test
    fun selectedLorebookInjectionIsIncludedInActualProviderRequest() = runTest {
        val profile = OpenAiCompatibleProfile(
            id = "lore-provider",
            name = "Lore Provider",
            baseUrl = "https://api.test/v1",
            modelId = "model",
        )
        var requestedBody = ""
        val client = HttpClient(MockEngine { request ->
            requestedBody = (request.body as TextContent).text
            respond(ByteReadChannel("data: [DONE]\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val transport = ProfileChatTransport(
                client,
                RecordingVault(emptyMap()),
                loadPromptInjections = { modeIds, lorebookIds ->
                    assertEquals(emptySet(), modeIds)
                    assertEquals(setOf("book"), lorebookIds)
                    PromptInjectionCatalog(
                        lorebooks = listOf(
                            PromptLorebook(
                                "book",
                                entries = listOf(
                                    PromptInjection.Keyword(
                                        id = "dragon-entry",
                                        content = "Remember the dragon's earlier promise.",
                                        position = PromptInjectionPosition.AFTER_SYSTEM_PROMPT,
                                        keywords = listOf("dragon"),
                                        scanDepth = 1,
                                    ),
                                ),
                            ),
                        ),
                    )
                },
            ) { ProviderProfileCatalog(listOf(profile), profile.id) }
            val conversation = ChatConversation(
                "lore-chat",
                "assistant",
                createdAtEpochMillis = 1,
                config = ConversationConfig(providerId = profile.id, lorebookIds = setOf("book")),
            )
            val userMessage = me.rerere.rikkahub.shared.core.chat.ChatMessage(
                role = ChatRole.USER,
                parts = listOf(ChatPart.Text("The dragon returned.")),
                createdAtEpochMillis = 2,
            )

            transport.stream(conversation, listOf(userMessage)).toList()

            assertTrue(requestedBody.contains("Remember the dragon's earlier promise."))
            assertTrue(requestedBody.contains("The dragon returned."))
            assertTrue(conversation.nodes.isEmpty())
        } finally {
            client.close()
        }
    }

    @Test
    fun geminiProfileChatPrefersOAuthBearerOverApiKey() = runTest {
        val profile = OpenAiCompatibleProfile(
            id = "gemini-oauth",
            name = "Gemini OAuth",
            baseUrl = "https://generativelanguage.googleapis.com",
            modelId = "gemini-test",
            protocol = ProviderProtocol.GEMINI,
            oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
        )
        val values = mapOf(
            (profile.id to OpenAiCompatibleModelDiscovery.API_KEY_CREDENTIAL) to "api-secret",
            (profile.id to OAuthCredentialVaultStore.ACCESS_TOKEN) to "oauth-access",
        )
        val vault = object : CredentialVault {
            override fun getSecret(providerId: String, credentialName: String) = values[providerId to credentialName]
            override fun setSecret(providerId: String, credentialName: String, value: String) = false
            override fun removeSecret(providerId: String, credentialName: String) = false
        }
        var authorization: String? = null
        var googleKey: String? = null
        val client = HttpClient(MockEngine { request ->
            authorization = request.headers[HttpHeaders.Authorization]
            googleKey = request.headers["x-goog-api-key"]
            respond(ByteReadChannel("data: [DONE]\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            ProfileChatTransport(client, vault) { ProviderProfileCatalog(listOf(profile), profile.id) }
                .stream(ChatConversation("conversation", "assistant", createdAtEpochMillis = 1), emptyList())
                .toList()

            assertEquals("Bearer oauth-access", authorization)
            assertEquals(null, googleKey)
        } finally {
            client.close()
        }
    }

    @Test
    fun gemini401RefreshesOAuthTokenAndRetriesWithRotatedBearerOnce() = runTest {
        val profile = geminiOAuthProfile()
        val credentials = geminiOAuthCredentials(profile)
        val authorizations = mutableListOf<String?>()
        var chatCalls = 0
        var refreshCalls = 0
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                respond("""{"access_token":"fresh-access","refresh_token":"rotated-refresh","expires_in":3600}""")
            } else {
                chatCalls++
                authorizations += request.headers[HttpHeaders.Authorization]
                assertEquals(null, request.headers["x-goog-api-key"])
                if (chatCalls == 1) respond("", HttpStatusCode.Unauthorized)
                else respond(ByteReadChannel("data: [DONE]\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
            }
        })
        try {
            ProfileChatTransport(client, credentials.vault) { ProviderProfileCatalog(listOf(profile), profile.id) }
                .stream(ChatConversation("conversation", "assistant", createdAtEpochMillis = 1), emptyList())
                .toList()

            assertEquals(listOf<String?>("Bearer rejected-access", "Bearer fresh-access"), authorizations)
            assertEquals(2, chatCalls)
            assertEquals(1, refreshCalls)
            assertEquals("rotated-refresh", credentials.values[profile.id to OAuthCredentialVaultStore.REFRESH_TOKEN])
        } finally {
            client.close()
        }
    }

    @Test
    fun gemini401RetryIsBoundedToOneOAuthRefresh() = runTest {
        val profile = geminiOAuthProfile()
        val credentials = geminiOAuthCredentials(profile)
        val authorizations = mutableListOf<String?>()
        var chatCalls = 0
        var refreshCalls = 0
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                respond("""{"access_token":"fresh-access","refresh_token":"rotated-refresh","expires_in":3600}""")
            } else {
                chatCalls++
                authorizations += request.headers[HttpHeaders.Authorization]
                respond("private provider body", HttpStatusCode.Unauthorized)
            }
        })
        try {
            val failure = assertFailsWith<ProviderHttpException> {
                ProfileChatTransport(client, credentials.vault) { ProviderProfileCatalog(listOf(profile), profile.id) }
                    .stream(ChatConversation("conversation", "assistant", createdAtEpochMillis = 1), emptyList())
                    .toList()
            }

            assertEquals(401, failure.statusCode)
            assertEquals(listOf<String?>("Bearer rejected-access", "Bearer fresh-access"), authorizations)
            assertEquals(2, chatCalls)
            assertEquals(1, refreshCalls)
            assertFalse(failure.message.orEmpty().contains("private provider body"))
            assertFalse(failure.message.orEmpty().contains("rotated-refresh"))
        } finally {
            client.close()
        }
    }

    @Test
    fun geminiNon401FailureDoesNotRefreshOrRetry() = runTest {
        val profile = geminiOAuthProfile()
        val credentials = geminiOAuthCredentials(profile)
        var chatCalls = 0
        var refreshCalls = 0
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                respond("""{"access_token":"fresh-access","refresh_token":"rotated-refresh","expires_in":3600}""")
            } else {
                chatCalls++
                respond("private provider body", HttpStatusCode.InternalServerError)
            }
        })
        try {
            val failure = assertFailsWith<ProviderHttpException> {
                ProfileChatTransport(client, credentials.vault) { ProviderProfileCatalog(listOf(profile), profile.id) }
                    .stream(ChatConversation("conversation", "assistant", createdAtEpochMillis = 1), emptyList())
                    .toList()
            }

            assertEquals(500, failure.statusCode)
            assertEquals(1, chatCalls)
            assertEquals(0, refreshCalls)
            assertFalse(failure.message.orEmpty().contains("private provider body"))
        } finally {
            client.close()
        }
    }

    @Test
    fun memoryContextIsAddedToTheOutgoingSystemPromptWithoutChangingConversationHistory() = runTest {
        val profile = OpenAiCompatibleProfile(
            id = "memory-provider",
            name = "Memory Provider",
            baseUrl = "https://api.test/v1",
            modelId = "model",
        )
        val requestBodies = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            requestBodies += (request.body as TextContent).text
            respond(ByteReadChannel("data: [DONE]\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val transport = ProfileChatTransport(
                client,
                RecordingVault(emptyMap()),
                loadMemoryContext = { "<memory_system>distinct enabled memory context</memory_system>" },
            ) { ProviderProfileCatalog(listOf(profile), profile.id) }
            val conversation = ChatConversation("memory-chat", "assistant", createdAtEpochMillis = 1)

            transport.stream(conversation, emptyList()).toList()

            assertTrue(requestBodies.single().contains("distinct enabled memory context"))
            assertTrue(conversation.nodes.isEmpty())
        } finally {
            client.close()
        }
    }

    @Test
    fun agentChatInjectsOnlyAssistantSelectedPersistedSkills() = runTest {
        val source = """---
            |name: selected
            |description: Selected skill
            |---
            |Use only the selected skill's unique full instructions.
        """.trimMargin()
        var stored: List<StoredSkill> = emptyList()
        val repository = SkillsRepository(object : SkillStore {
            override suspend fun read() = stored
            override suspend fun write(skills: List<StoredSkill>): Boolean {
                stored = skills.toList()
                return true
            }
        })
        assertTrue(repository.install(source, enabled = true) is SkillRepositoryResult.Success)
        val selectedSkillTools = AgentSkillTools.create(repository.enabledSkills(setOf("selected")))
        val unselectedSkillTools = AgentSkillTools.create(repository.enabledSkills(setOf("other")))
        val profile = OpenAiCompatibleProfile(
            id = "skills-provider",
            name = "Skills Provider",
            baseUrl = "https://api.test/v1",
            modelId = "model",
        )
        val requestBodies = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            requestBodies += (request.body as TextContent).text
            respond(ByteReadChannel("data: [DONE]\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
        })
        try {
            val transport = ProfileChatTransport(
                client,
                RecordingVault(emptyMap()),
                toolDefinitions = { conversation, _ ->
                    val config = conversation.config
                    if (config?.agentModeEnabled == true && "selected" in config.enabledSkills) {
                        selectedSkillTools.map { it.definition }
                    } else {
                        unselectedSkillTools.map { it.definition }
                    }
                },
                loadAgentSkills = { selectedNames -> repository.enabledSkills(selectedNames) },
            ) { ProviderProfileCatalog(listOf(profile), profile.id) }
            val base = ChatConversation(
                "conversation", "assistant", createdAtEpochMillis = 1,
                config = ConversationConfig(agentModeEnabled = true),
            )
            transport.stream(base, emptyList()).toList()
            transport.stream(base.copy(config = ConversationConfig(agentModeEnabled = true, enabledSkills = setOf("selected"))), emptyList()).toList()

            assertEquals(2, requestBodies.size)
            assertFalse(requestBodies.first().contains("unique full instructions"))
            assertTrue(requestBodies.last().contains("use_skill"))
            assertFalse(requestBodies.last().contains("Use only the selected skill's unique full instructions."))
            val requestBodiesJson = requestBodies.map { Json.parseToJsonElement(it).jsonObject }
            assertFalse("tools" in requestBodiesJson.first())
            assertEquals(
                AgentSkillTools.USE_SKILL,
                requestBodiesJson.last().getValue("tools").jsonArray.single()
                    .jsonObject.getValue("function").jsonObject.getValue("name").jsonPrimitive.content,
            )
        } finally {
            client.close()
        }
    }

    @Test
    fun anthropicRejectedOAuthTokenRefreshesAndRetriesOnlyOnce() = runTest {
        val profile = OpenAiCompatibleProfile(
            id = "anthropic-oauth",
            name = "Anthropic OAuth",
            baseUrl = "https://api.test",
            modelId = "model",
            protocol = ProviderProtocol.ANTHROPIC,
            oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
        )
        val values = mutableMapOf(
            (profile.id to OAuthCredentialVaultStore.ACCESS_TOKEN) to "rejected-access",
            (profile.id to OAuthCredentialVaultStore.EXPIRES_AT) to "9999999999999",
            (profile.id to OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh-token",
        )
        val vault = object : CredentialVault {
            override fun getSecret(providerId: String, credentialName: String) = values[providerId to credentialName]
            override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
                values[providerId to credentialName] = value
                return true
            }
            override fun removeSecret(providerId: String, credentialName: String): Boolean {
                values.remove(providerId to credentialName)
                return true
            }
        }
        val chatAuthorizations = mutableListOf<String?>()
        var chatCalls = 0
        var refreshCalls = 0
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                respond("""{"access_token":"fresh-access","refresh_token":"rotated-refresh","expires_in":3600}""")
            } else {
                chatCalls++
                chatAuthorizations += request.headers[HttpHeaders.Authorization]
                respond("", HttpStatusCode.Unauthorized)
            }
        })
        try {
            val failure = assertFailsWith<ProviderHttpException> {
                ProfileChatTransport(client, vault) { ProviderProfileCatalog(listOf(profile), profile.id) }
                    .stream(ChatConversation("conversation", "assistant", createdAtEpochMillis = 1), emptyList())
                    .toList()
            }

            assertEquals(401, failure.statusCode)
            assertEquals(listOf<String?>("Bearer rejected-access", "Bearer fresh-access"), chatAuthorizations)
            assertEquals(2, chatCalls)
            assertEquals(1, refreshCalls)
            assertEquals("fresh-access", values[profile.id to OAuthCredentialVaultStore.ACCESS_TOKEN])
            assertEquals("rotated-refresh", values[profile.id to OAuthCredentialVaultStore.REFRESH_TOKEN])
            assertFalse(failure.message.orEmpty().contains("fresh-access"))
            assertFalse(failure.message.orEmpty().contains("refresh-token"))
        } finally {
            client.close()
        }
    }

    @Test
    fun rejectedValidOAuthAccessTokenRefreshesAndRetriesOnce() = runTest {
        val profile = OpenAiCompatibleProfile(
            id = "oauth-provider",
            name = "OAuth Provider",
            baseUrl = "https://api.test/v1",
            modelId = "model",
            oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
        )
        val values = mutableMapOf(
            (profile.id to OAuthCredentialVaultStore.ACCESS_TOKEN) to "rejected-access",
            (profile.id to OAuthCredentialVaultStore.EXPIRES_AT) to "9999999999999",
            (profile.id to OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh-token",
        )
        val chatAuthorizations = mutableListOf<String?>()
        var refreshCalls = 0
        val vault = object : CredentialVault {
            override fun getSecret(providerId: String, credentialName: String) = values[providerId to credentialName]
            override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
                values[providerId to credentialName] = value
                return true
            }
            override fun removeSecret(providerId: String, credentialName: String): Boolean {
                values.remove(providerId to credentialName)
                return true
            }
        }
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                respond("""{"access_token":"fresh-access","refresh_token":"rotated-refresh","expires_in":3600}""")
            } else {
                chatAuthorizations.add(request.headers[HttpHeaders.Authorization])
                if (chatAuthorizations.size == 1) respond("", HttpStatusCode.Unauthorized)
                else respond(ByteReadChannel("data: [DONE]\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
            }
        })
        try {
            ProfileChatTransport(client, vault) { ProviderProfileCatalog(listOf(profile), profile.id) }
                .stream(ChatConversation("conversation", "assistant", createdAtEpochMillis = 1), emptyList()).toList()

            assertEquals(listOf<String?>("Bearer rejected-access", "Bearer fresh-access"), chatAuthorizations)
            assertEquals(1, refreshCalls)
            assertEquals("fresh-access", values[profile.id to OAuthCredentialVaultStore.ACCESS_TOKEN])
        } finally { client.close() }
    }

    @Test
    fun assistantWebSearchFlagOnlyExposesSearchFunctionToolsWhenEnabled() {
        val definitions = listOf(
            OpenAiToolDefinition("search_web", "Search", "{}"),
            OpenAiToolDefinition("scrape_web", "Scrape", "{}"),
            OpenAiToolDefinition("workspace_read_file", "Read file", "{}"),
        )
        val disabled = ChatConversation(
            "conversation", "assistant", createdAtEpochMillis = 1,
            config = ConversationConfig(webSearchEnabled = false),
        )
        val enabled = disabled.copy(config = ConversationConfig(webSearchEnabled = true))

        assertEquals(listOf("workspace_read_file"), filterAssistantToolDefinitions(disabled, definitions).map { it.name })
        assertEquals(definitions.map { it.name }, filterAssistantToolDefinitions(enabled, definitions).map { it.name })
    }

    @Test
    fun expiredOAuthTokenRefreshesBeforeChatRequest() = runTest {
        val profile = OpenAiCompatibleProfile(
            id = "oauth-provider",
            name = "OAuth Provider",
            baseUrl = "https://api.test/v1",
            modelId = "model",
            oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
        )
        val values = mutableMapOf(
            (profile.id to OAuthCredentialVaultStore.ACCESS_TOKEN) to "expired-access",
            (profile.id to OAuthCredentialVaultStore.EXPIRES_AT) to "1",
            (profile.id to OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh-token",
        )
        var chatAuthorization: String? = null
        var refreshCalls = 0
        val vault = object : CredentialVault {
            override fun getSecret(providerId: String, credentialName: String) = values[providerId to credentialName]
            override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
                values[providerId to credentialName] = value
                return true
            }
            override fun removeSecret(providerId: String, credentialName: String): Boolean {
                values.remove(providerId to credentialName)
                return true
            }
        }
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/token") {
                refreshCalls++
                respond("""{"access_token":"fresh-access","refresh_token":"rotated-refresh","expires_in":3600}""")
            } else {
                chatAuthorization = request.headers[HttpHeaders.Authorization]
                respond(ByteReadChannel("data: [DONE]\n\n".encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
            }
        })
        try {
            ProfileChatTransport(client, vault) { ProviderProfileCatalog(listOf(profile), profile.id) }
                .stream(ChatConversation("conversation", "assistant", createdAtEpochMillis = 1), emptyList()).toList()

            assertEquals(1, refreshCalls)
            assertEquals("Bearer fresh-access", chatAuthorization)
            assertEquals("rotated-refresh", values[profile.id to OAuthCredentialVaultStore.REFRESH_TOKEN])
        } finally { client.close() }
    }

    @Test
    fun oauthBearerWinsForOpenAiAndAnthropicWhileApiKeyFallbackRemains() = runTest {
        for (protocol in listOf(ProviderProtocol.OPENAI, ProviderProtocol.ANTHROPIC)) {
            for (hasOAuth in listOf(true, false)) {
                val profile = OpenAiCompatibleProfile(
                    id = "provider-${protocol.name}-$hasOAuth",
                    name = "Test",
                    baseUrl = if (protocol == ProviderProtocol.OPENAI) "https://api.test/v1" else "https://api.test",
                    modelId = "test-model",
                    protocol = protocol,
                    oauth = if (hasOAuth) OAuthClientConfig("https://auth.test/a", "https://auth.test/t", "client", "rikkahub://oauth/callback") else null,
                )
                val response = if (protocol == ProviderProtocol.OPENAI) "data: [DONE]\n\n" else "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"
                var authorization: String? = null
                var apiKey: String? = null
                val vaultValues = mutableMapOf((profile.id to "apiKey") to "api-key")
                if (hasOAuth) vaultValues[profile.id to OAuthCredentialVaultStore.ACCESS_TOKEN] = "oauth-token"
                val vault = RecordingVault(vaultValues)
                val client = HttpClient(MockEngine { request ->
                    authorization = request.headers[HttpHeaders.Authorization]
                    apiKey = request.headers["x-api-key"]
                    respond(ByteReadChannel(response.encodeToByteArray()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
                })
                try {
                    ProfileChatTransport(client, vault) {
                        ProviderProfileCatalog(listOf(profile), profile.id)
                    }.stream(ChatConversation("c", "a", createdAtEpochMillis = 1), emptyList()).toList()
                    if (protocol == ProviderProtocol.OPENAI || hasOAuth) {
                        assertEquals("Bearer ${if (hasOAuth) "oauth-token" else "api-key"}", authorization)
                    }
                    assertEquals(if (protocol == ProviderProtocol.ANTHROPIC && !hasOAuth) "api-key" else null, apiKey)
                } finally { client.close() }
            }
        }
    }

    @Test
    fun persistedAnthropicProfileStreamsTranscriptThroughSessionWithSplitUsage() = runTest {
        val profile = OpenAiCompatibleProfile(
            id = "anthropic",
            name = "Anthropic",
            baseUrl = "https://api.anthropic.test",
            modelId = "claude-test",
            protocol = ProviderProtocol.ANTHROPIC,
            customBody = kotlinx.serialization.json.Json.parseToJsonElement("""{"metadata":{"model":"custom","shared":"model"}}""").jsonObject,
        )
        val profileStore = MemoryProfileStore()
        val repository = ProviderProfileRepository(profileStore)
        val catalog = ProviderProfileCatalog(listOf(profile), activeProfileId = profile.id)
        assertEquals(true, repository.save(catalog))
        val restoredCatalog = repository.load()
        assertEquals(ProviderProtocol.ANTHROPIC, restoredCatalog.profiles.single().protocol)

        val transcript = listOf(
            "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":11}}}\n\n",
            "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}\n\n",
            "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"A useful answer\"}}\n\n",
            "event: content_block_stop\ndata: {\"type\":\"content_block_stop\",\"index\":0}\n\n",
            "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":5}}\n\n",
            "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n",
        ).joinToString("").replace("\n", "\r\n")
        var requestedUrl = ""
        var requestKey: String? = null
        var requestBody = ""
        val vault = RecordingVault(mapOf((profile.id to "apiKey") to "profile-secret"))
        val client = HttpClient(MockEngine { request ->
            requestedUrl = request.url.toString()
            requestKey = request.headers["x-api-key"]
            requestBody = (request.body as TextContent).text
            respond(
                ByteReadChannel(transcript.encodeToByteArray()),
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "text/event-stream"),
            )
        })
        try {
            var nextId = 0
            val session = StreamingChatSession(
                initialConversation = ChatConversation(
                    "conversation",
                    "assistant",
                    createdAtEpochMillis = 1,
                    config = ConversationConfig(
                        builtInSearchEnabled = true,
                        temperature = 0.35,
                        topP = 0.72,
                        maxTokens = 1200,
                        customBody = kotlinx.serialization.json.Json.parseToJsonElement(
                            """{"metadata":{"client":"assistant","shared":"assistant"}}""",
                        ).jsonObject,
                    ),
                ),
                scope = backgroundScope,
                transport = ProfileChatTransport(client, vault) { restoredCatalog },
                nowMillis = { 100L + nextId },
                newId = { "id-${nextId++}" },
            )

            session.send(listOf(ChatPart.Text("question")))!!.join()

            assertEquals("https://api.anthropic.test/v1/messages", requestedUrl)
            assertEquals("profile-secret", requestKey)
            assertEquals(true, requestBody.contains("\"model\":\"claude-test\""))
            assertTrue(requestBody.contains("web_search_20250305"))
            assertTrue(requestBody.contains("\"temperature\":0.35"))
            assertTrue(requestBody.contains("\"top_p\":0.72"))
            assertTrue(requestBody.contains("\"max_tokens\":1200"))
            assertTrue(requestBody.contains("\"client\":\"assistant\""))
            assertTrue(requestBody.contains("\"model\":\"custom\""))
            assertTrue(requestBody.contains("\"shared\":\"model\""))
            val snapshot = session.snapshot.value
            assertFalse(snapshot.isGenerating)
            assertNull(snapshot.errorMessage)
            assertEquals("A useful answer", snapshot.conversation.selectedMessages.last().textContent())
            assertEquals(11, snapshot.conversation.selectedMessages.last().usage?.promptTokens)
            assertEquals(5, snapshot.conversation.selectedMessages.last().usage?.completionTokens)
            assertEquals(16, snapshot.conversation.selectedMessages.last().usage?.totalTokens)
        } finally {
            client.close()
        }
    }

    @Test
    fun oldProfileWithoutProtocolDefaultsToOpenAi() {
        val store = MemoryProfileStore(
            """{"profiles":[{"id":"legacy","name":"Legacy","baseUrl":"https://example.test/v1","modelId":"model"}],"activeProfileId":"legacy"}""",
        )

        assertEquals(ProviderProtocol.OPENAI, ProviderProfileRepository(store).load().profiles.single().protocol)
    }

    @Test
    fun missingConfiguredProviderDoesNotReadActiveFallbackCredentialsOrSendRequest() = runTest {
        val fallback = OpenAiCompatibleProfile(
            id = "fallback",
            name = "Fallback",
            baseUrl = "https://fallback.test/v1",
            modelId = "fallback-model",
        )
        val catalog = ProviderProfileCatalog(listOf(fallback), activeProfileId = fallback.id)
        val vault = RecordingVault(mapOf((fallback.id to "apiKey") to "fallback-secret"))
        var requestCount = 0
        val client = HttpClient(MockEngine {
            requestCount++
            respond("unexpected", HttpStatusCode.OK)
        })
        try {
            val session = StreamingChatSession(
                initialConversation = ChatConversation(
                    id = "conversation",
                    assistantId = "assistant",
                    createdAtEpochMillis = 1,
                    config = me.rerere.rikkahub.shared.core.chat.ConversationConfig(providerId = "deleted-provider"),
                ),
                scope = backgroundScope,
                transport = ProfileChatTransport(client, vault) { catalog },
                nowMillis = { 100 },

            )

            session.send(listOf(ChatPart.Text("question")))!!.join()

            assertEquals(0, requestCount)
            assertEquals(emptyList(), vault.reads)
            assertFalse(session.snapshot.value.isGenerating)
            assertEquals("Provider request failed. Check the connection and provider settings.", session.snapshot.value.errorMessage)
            assertEquals(ChatRole.USER, session.snapshot.value.conversation.selectedMessages.first().role)
        } finally {
            client.close()
        }
    }

    private fun geminiOAuthProfile() = OpenAiCompatibleProfile(
        id = "gemini-oauth-refresh",
        name = "Gemini OAuth",
        baseUrl = "https://generativelanguage.googleapis.com",
        modelId = "gemini-test",
        protocol = ProviderProtocol.GEMINI,
        oauth = OAuthClientConfig("https://auth.test/authorize", "https://auth.test/token", "client", "rikkahub://oauth/callback"),
    )

    private fun geminiOAuthCredentials(profile: OpenAiCompatibleProfile): GeminiOAuthCredentials {
        val values = mutableMapOf(
            (profile.id to OpenAiCompatibleModelDiscovery.API_KEY_CREDENTIAL) to "api-secret",
            (profile.id to OAuthCredentialVaultStore.ACCESS_TOKEN) to "rejected-access",
            (profile.id to OAuthCredentialVaultStore.EXPIRES_AT) to "9999999999999",
            (profile.id to OAuthCredentialVaultStore.REFRESH_TOKEN) to "refresh-token",
        )
        val vault = object : CredentialVault {
            override fun getSecret(providerId: String, credentialName: String) = values[providerId to credentialName]
            override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
                values[providerId to credentialName] = value
                return true
            }
            override fun removeSecret(providerId: String, credentialName: String): Boolean {
                values.remove(providerId to credentialName)
                return true
            }
        }
        return GeminiOAuthCredentials(values, vault)
    }

    private data class GeminiOAuthCredentials(
        val values: MutableMap<Pair<String, String>, String>,
        val vault: CredentialVault,
    )

    private class MemoryProfileStore(private var serialized: String? = null) : ProviderProfileStore {
        override fun read(): String? = serialized
        override fun write(serializedCatalog: String): Boolean {
            serialized = serializedCatalog
            return true
        }
    }

    private class RecordingVault(private val values: Map<Pair<String, String>, String>) : CredentialVault {
        val reads = mutableListOf<Pair<String, String>>()
        override fun getSecret(providerId: String, credentialName: String): String? {
            reads += providerId to credentialName
            return values[providerId to credentialName]
        }
        override fun setSecret(providerId: String, credentialName: String, value: String) = true
        override fun removeSecret(providerId: String, credentialName: String) = true
    }
}
