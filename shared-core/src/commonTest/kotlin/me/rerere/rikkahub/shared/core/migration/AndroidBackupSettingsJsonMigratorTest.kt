package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AndroidBackupSettingsJsonMigratorTest {
    @Test
    fun migratesV1McpDiscriminatorsAndKeepsUnknownFields() {
        val result = parse(
            AndroidBackupSettingsJsonMigrator.migrate(
                """{"mcpServers":[{"type":"me.rerere.rikkahub.data.mcp.McpServerConfig.SseTransportServer","future":7},{"type":"unknown","x":true}],"futureRoot":{"a":1}}""",
            ),
        )
        val servers = result.getValue("mcpServers").jsonArray
        assertEquals("sse", servers[0].jsonObject.getValue("type").jsonPrimitive.content)
        assertEquals("unknown", servers[1].jsonObject.getValue("type").jsonPrimitive.content)
        assertEquals("7", servers[0].jsonObject.getValue("future").jsonPrimitive.content)
        assertTrue("futureRoot" in result)
    }

    @Test
    fun migratesV2AssistantPresetPartTypesRecursively() {
        val migrated = parse(
            AndroidBackupSettingsJsonMigrator.migrate(
                """{"assistants":[{"id":"a","presetMessages":[{"parts":[{"type":"UIMessagePart.ToolCall","output":[{"type":"me.rerere.ai.ui.UIMessagePart.Text"}]}]}]}]}""",
            ),
        )
        val parts = migrated.getValue("assistants").jsonArray.single().jsonObject
            .getValue("presetMessages").jsonArray.single().jsonObject.getValue("parts").jsonArray
        assertEquals("tool_call", parts.single().jsonObject.getValue("type").jsonPrimitive.content)
        assertEquals("text", parts.single().jsonObject.getValue("output").jsonArray.single().jsonObject.getValue("type").jsonPrimitive.content)
    }

    @Test
    fun migratesV3QuickMessagesAndIsIdempotent() {
        val source = """{"assistants":[{"id":"a","quickMessages":[{"title":"Hi","content":"there"}]}],"quickMessages":[{"id":"existing","title":"Keep"}],"unknown":true}"""
        val once = AndroidBackupSettingsJsonMigrator.migrate(source)
        val root = parse(once)
        val assistant = root.getValue("assistants").jsonArray.single().jsonObject
        val global = root.getValue("quickMessages").jsonArray
        val quickIds = assistant.getValue("quickMessageIds").jsonArray
        assertFalse("quickMessages" in assistant)
        assertEquals(1, quickIds.size)
        assertEquals("existing", global.first().jsonObject.getValue("id").jsonPrimitive.content)
        assertEquals(quickIds.single().jsonPrimitive.content, global.last().jsonObject.getValue("id").jsonPrimitive.content)
        assertNotEquals("existing", quickIds.single().jsonPrimitive.content)
        assertEquals(once, AndroidBackupSettingsJsonMigrator.migrate(once))
        assertTrue(root.getValue("unknown").jsonPrimitive.content.toBoolean())
    }

    @Test
    fun migratesV4InjectionFlagWithAndroidSemantics() {
        val result = parse(
            AndroidBackupSettingsJsonMigrator.migrate(
                """{"assistants":[{"id":"a","allowConversationPromptInjection":true,"modeInjectionIds":["one"],"lorebookIds":["two"]},{"id":"b","allowConversationPromptInjection":false,"modeInjectionIds":["keep"],"lorebookIds":["keep"]}]}""",
            ),
        )
        val assistants = result.getValue("assistants").jsonArray.map { it.jsonObject }
        assertTrue(assistants.all { "allowConversationPromptInjection" !in it })
        assertTrue(assistants[0].getValue("modeInjectionIds").jsonArray.isEmpty())
        assertTrue(assistants[0].getValue("lorebookIds").jsonArray.isEmpty())
        assertEquals("keep", assistants[1].getValue("modeInjectionIds").jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun migratesV5OpenAiQuotaAndNestedOverrideOnly() {
        val result = parse(
            AndroidBackupSettingsJsonMigrator.migrate(
                """{"providers":[{"type":"openai","balanceOption":{"enabled":true,"apiPath":"/user/balance","resultPath":"data.total"},"models":[{"providerOverwrite":{"type":"openai","balanceOption":{"enabled":false,"apiPath":"https://billing.test/q","resultPath":"credits"}}}]},{"type":"google","balanceOption":{"enabled":true}}]}""",
            ),
        )
        val providers = result.getValue("providers").jsonArray
        val openAi = providers[0].jsonObject
        assertFalse("balanceOption" in openAi)
        assertEquals("{{baseUrl}}/user/balance", openAi.getValue("quotaQuery").jsonObject.getValue("url").jsonPrimitive.content)
        val nested = openAi.getValue("models").jsonArray.single().jsonObject.getValue("providerOverwrite").jsonObject
        assertEquals("https://billing.test/q", nested.getValue("quotaQuery").jsonObject.getValue("url").jsonPrimitive.content)
        assertFalse("balanceOption" in nested)
        assertFalse("balanceOption" in providers[1].jsonObject)
        assertFalse("quotaQuery" in providers[1].jsonObject)
    }

    @Test
    fun migrationPreservesInvalidInputAndRefreshesDecodedDocumentIndex() {
        assertEquals("not json", AndroidBackupSettingsJsonMigrator.migrate("not json"))
        val decoded = AndroidBackupSettingsJsonDecoder.decode("""{"future":1,"mcpServers":[]}""".encodeToByteArray()) as AndroidBackupSettingsDecodeResult.Valid
        val migrated = AndroidBackupSettingsJsonMigrator.migrate(decoded.document)
        assertTrue("mcpServers" in migrated.recognizedKeysPresent)
        assertEquals("1", migrated.unknownFields.getValue("future").jsonPrimitive.content)
    }

    private fun parse(source: String): JsonObject = Json.parseToJsonElement(source).jsonObject
}
