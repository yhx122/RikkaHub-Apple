package me.rerere.rikkahub.shared.core.migration

import me.rerere.rikkahub.shared.core.tools.McpHttpTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidMcpServerConfigJsonDecoderTest {
    @Test
    fun decodesCurrentAndLegacyTransportsPreservingSafeUnknownFields() {
        val result = AndroidMcpServerConfigJsonDecoder.decode(
            """[
                {"type":"sse","id":"server-sse","url":"https://mcp.example/sse","commonOptions":{"name":"Legacy SSE","enable":false,"headers":[["Authorization","Bearer secret-value"],["X-Team","alpha"]],"oauth":{"enabled":true,"accessToken":"oauth-secret"},"futureFlag":true,"tools":[{"name":"lookup","needsApproval":true,"futureToolOption":"kept","token":"tool-secret","nested":{"apiKey":"nested-tool-secret"}}],"apiKey":"drop-me"},"futureServerOption":"kept-too"},
                {"type":"me.rerere.rikkahub.data.mcp.McpServerConfig.StreamableHTTPServer","id":"server-http","url":"http://localhost:8080/mcp","commonOptions":{"name":"HTTP"}}
            ]""".trimIndent(),
        )

        assertTrue(result.issues.isEmpty())
        assertEquals(2, result.records.size)
        val sse = result.records[0]
        assertEquals(McpHttpTransport.SSE, sse.transport)
        assertEquals("Legacy SSE", sse.name)
        assertFalse(sse.enabled)
        assertEquals(listOf("Authorization", "X-Team"), sse.headerNames)
        assertTrue(sse.requiresAuthorization)
        assertEquals("true", sse.unknownCommonOptions["futureFlag"]?.toString())
        assertTrue(sse.tools.single().toString().contains("futureToolOption"))
        assertEquals("\"kept-too\"", sse.unknownFields["futureServerOption"]?.toString())
        val safeSerialized = sse.toString() + sse.unknownCommonOptions + sse.tools
        assertFalse(safeSerialized.contains("secret-value"))
        assertFalse(safeSerialized.contains("oauth-secret"))
        assertFalse(safeSerialized.contains("drop-me"))
        assertFalse(safeSerialized.contains("tool-secret"))
        assertFalse(safeSerialized.contains("nested-tool-secret"))
        assertEquals(McpHttpTransport.STREAMABLE_HTTP, result.records[1].transport)
    }

    @Test
    fun invalidRecordsAreReportedWithoutFailingTheRestOfTheImport() {
        val result = AndroidMcpServerConfigJsonDecoder.decode(
            """[{"type":"unknown","id":"bad","url":"https://mcp.example"},{"type":"sse","id":"leaked","url":"https://mcp.example/sse?access_token=secret"},{"type":"sse","id":"good","url":"https://mcp.example/sse"}]""",
        )

        assertEquals(listOf(0, 1), result.issues.map(AndroidMcpServerConfigIssue::index))
        assertEquals(listOf("good"), result.records.map(AndroidMcpServerConfigRecord::id))
        assertEquals(-1, AndroidMcpServerConfigJsonDecoder.decode("{}").issues.single().index)
    }
}
