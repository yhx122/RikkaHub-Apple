package me.rerere.rikkahub.shared.core.tools

import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition

/** A read-only function that returns the device's current wall-clock and timezone details. */
object LocalTimeInfoFunctionTool {
    fun create(
        clock: Clock = Clock.System,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
    ): RegisteredFunctionTool = RegisteredFunctionTool(
        definition = OpenAiToolDefinition(
            name = "get_time_info",
            description = "Get the current device-local date, time, timezone, UTC offset, and Unix timestamp.",
            parametersJson = """{"type":"object","properties":{},"additionalProperties":false}""",
        ),
        execute = { arguments ->
            require(arguments.isEmpty()) { "get_time_info does not accept arguments" }
            val instant = clock.now()
            val local = instant.toLocalDateTime(timeZone)
            val offset = timeZone.offsetAt(instant)
            buildJsonObject {
                put("year", local.year)
                put("month", local.month.ordinal + 1)
                put("day", local.day)
                put("weekday", local.dayOfWeek.name)
                put("weekday_en", local.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() })
                put("weekday_index", local.dayOfWeek.ordinal + 1)
                put("date", local.date.toString())
                put("time", local.time.toString())
                put("datetime", local.toString())
                put("iso_date", local.date.toString())
                put("iso_datetime", local.toString())
                put("timezone", timeZone.id)
                put("utc_offset", offset.toString())
                put("utc_offset_seconds", offset.totalSeconds)
                put("timestamp_ms", instant.toEpochMilliseconds())
            }
        },
    )
}
