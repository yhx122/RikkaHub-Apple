package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.tools.McpHttpTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidMcpServerCatalogRepositoryTest {
    @Test
    fun listsUpdatesAndRemovesServersWithoutPersistingCredentials() {
        val store = MemoryMcpServerCatalogStore(
            """[{"type":"streamable_http","id":"one","url":"https://mcp.example/rpc","commonOptions":{"enable":true,"name":"MCP One","headers":[["Authorization","Bearer sample-secret"],["X-Team","red"]],"oauth":{"enabled":true,"accessToken":"oauth-sample-secret"},"customOption":"kept"},"future":"kept"}]""",
        )
        val repository = AndroidMcpServerCatalogRepository(store)

        val loaded = repository.list().single()
        assertEquals("one", loaded.id)
        assertEquals(listOf(AssistantMcpServerOption("one", "MCP One", true)), repository.load().assistantOptions())
        assertEquals(McpHttpTransport.STREAMABLE_HTTP, loaded.transport)
        assertTrue(loaded.requiresAuthorization)
        assertFalse(store.value.orEmpty().contains("sample-secret"))

        assertTrue(repository.update(loaded.copy(name = "Renamed")))
        val updated = AndroidMcpServerCatalogRepository(store).list().single()
        assertEquals("Renamed", updated.name)
        assertEquals("kept", updated.unknownCommonOptions["customOption"]?.jsonPrimitive?.content)
        assertEquals("kept", updated.unknownFields["future"]?.jsonPrimitive?.content)
        assertTrue(updated.requiresAuthorization)

        assertTrue(repository.remove("one"))
        assertTrue(repository.list().isEmpty())
        assertFalse(repository.remove("missing"))
    }

    @Test
    fun updateRejectsCredentialBearingUrlsAndUpsertsByStableId() {
        val store = MemoryMcpServerCatalogStore()
        val repository = AndroidMcpServerCatalogRepository(store)
        val base = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"sse","id":"one","url":"https://mcp.example/sse"}]""",
        ).records.single()

        assertFalse(repository.update(base.copy(url = "https://mcp.example/sse?token=unsafe")))
        assertTrue(repository.update(base))
        assertTrue(repository.update(base.copy(name = "Updated")))
        assertEquals("Updated", repository.list().single().name)
        assertEquals(1, repository.list().size)
    }

    private class MemoryMcpServerCatalogStore(var value: String? = null) : AndroidMcpServerCatalogStore {
        override fun read(): String? = value
        override fun write(serializedCatalog: String): Boolean {
            value = serializedCatalog
            return true
        }
    }
}
