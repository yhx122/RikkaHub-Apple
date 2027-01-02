package me.rerere.rikkahub.shared.core.tools

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rerere.rikkahub.shared.core.chat.ChatPart

class LocalTimeInfoFunctionToolTest {
    @Test
    fun reportsDeviceLocalCalendarTimeAndUtcOffsetWithoutArguments() = runTest {
        val instant = Instant.parse("2025-01-02T03:04:05Z")
        val registry = FunctionToolRegistry(
            listOf(LocalTimeInfoFunctionTool.create(
                clock = object : Clock {
                    override fun now() = instant
                },
                timeZone = TimeZone.of("Asia/Tokyo"),
            )),
        )

        val result = registry.execute(registry.prepare(ChatPart.Tool("time-call", "get_time_info", "{}")))
            as ToolExecutionResult.Success
        val fields = kotlinx.serialization.json.Json.parseToJsonElement(result.outputJson).jsonObject

        assertEquals("2025-01-02", fields.getValue("iso_date").jsonPrimitive.content)
        assertEquals("2025-01-02T12:04:05", fields.getValue("iso_datetime").jsonPrimitive.content)
        assertEquals("THURSDAY", fields.getValue("weekday").jsonPrimitive.content)
        assertEquals("Thursday", fields.getValue("weekday_en").jsonPrimitive.content)
        assertEquals("4", fields.getValue("weekday_index").jsonPrimitive.content)
        assertEquals("2025-01-02", fields.getValue("date").jsonPrimitive.content)
        assertEquals("12:04:05", fields.getValue("time").jsonPrimitive.content)
        assertEquals("2025-01-02T12:04:05", fields.getValue("datetime").jsonPrimitive.content)
        assertEquals("Asia/Tokyo", fields.getValue("timezone").jsonPrimitive.content)
        assertEquals("+09:00", fields.getValue("utc_offset").jsonPrimitive.content)
        assertEquals("32400", fields.getValue("utc_offset_seconds").jsonPrimitive.content)
        assertEquals("1735787045000", fields.getValue("timestamp_ms").jsonPrimitive.content)
        assertEquals("2025", fields.getValue("year").jsonPrimitive.content)
        assertEquals("1", fields.getValue("month").jsonPrimitive.content)
        assertEquals("2", fields.getValue("day").jsonPrimitive.content)
    }

    @Test
    fun definitionIsAnEmptyObjectAndToolDoesNotRequireApproval() {
        val tool = LocalTimeInfoFunctionTool.create()
        assertEquals("get_time_info", tool.definition.name)
        assertTrue(tool.definition.parametersJson.contains("\"additionalProperties\":false"))
        assertTrue(tool.requiresApproval(kotlinx.serialization.json.JsonObject(emptyMap())).not())
    }
}
