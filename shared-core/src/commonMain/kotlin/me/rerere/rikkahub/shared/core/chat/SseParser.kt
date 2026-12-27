package me.rerere.rikkahub.shared.core.chat

/** A single event decoded from a server-sent events stream. */
data class SseEvent(
    val data: String,
    val event: String? = null,
    val id: String? = null,
    val retryMillis: Long? = null,
)

/**
 * Incremental SSE line parser. It accepts complete UTF-8 lines from the transport so network
 * chunk boundaries cannot split event fields or JSON payloads. Multiple data fields are joined
 * with a newline as required by the EventSource format.
 */
class SseParser {
    private val data = mutableListOf<String>()
    private var event: String? = null
    private var id: String? = null
    private var retryMillis: Long? = null

    fun acceptLine(line: String): SseEvent? {
        if (line.isEmpty()) return dispatch()
        if (line.startsWith(':')) return null

        val separator = line.indexOf(':')
        val field = if (separator < 0) line else line.substring(0, separator)
        var value = if (separator < 0) "" else line.substring(separator + 1)
        if (value.startsWith(' ')) value = value.substring(1)

        when (field) {
            "data" -> data += value
            "event" -> event = value
            "id" -> if ('\u0000' !in value) id = value
            "retry" -> value.toLongOrNull()?.takeIf { it >= 0 }?.let { retryMillis = it }
        }
        return null
    }

    /** Flushes a final event when the server closes without a trailing blank line. */
    fun finish(): SseEvent? = dispatch()

    private fun dispatch(): SseEvent? {
        if (data.isEmpty()) {
            event = null
            retryMillis = null
            return null
        }
        val result = SseEvent(data.joinToString("\n"), event, id, retryMillis)
        data.clear()
        event = null
        retryMillis = null
        return result
    }
}
