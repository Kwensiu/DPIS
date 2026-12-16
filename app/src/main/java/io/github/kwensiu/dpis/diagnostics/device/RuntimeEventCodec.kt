package io.github.kwensiu.dpis.diagnostics.device

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pure runtime event line encoder/parser; transport owns session and capture policy. */
internal object RuntimeEventCodec {
    fun encode(
        timestampMillis: Long,
        sessionIdHint: String?,
        category: String?,
        route: String?,
        routeName: String?,
        stage: String?,
        packageName: String?,
        message: String?,
        entry: String?,
        plane: String?,
        displayTime: String? = null,
    ): String {
        val sessionId = sessionIdHint ?: "unknown"
        return ("{\"timestampMillis\":" + timestampMillis
                + ",\"displayTime\":\"" + jsonEscape(displayTime ?: formatTime(timestampMillis)) + "\""
                + ",\"source\":\"runtime-transport\""
                + ",\"sessionId\":\"" + jsonEscape(sessionId) + "\""
                + ",\"correlationId\":\"" + jsonEscape(sessionId) + "\""
                + ",\"entry\":\"" + jsonEscape(valueOrDefault(entry, "unknown")) + "\""
                + ",\"plane\":\"" + jsonEscape(valueOrDefault(plane, "unknown")) + "\""
                + ",\"category\":\"" + jsonEscape(valueOrDefault(category, "runtime")) + "\""
                + ",\"route\":\"" + jsonEscape(valueOrDefault(route, "")) + "\""
                + ",\"routeName\":\"" + jsonEscape(valueOrDefault(routeName, "")) + "\""
                + ",\"stage\":\"" + jsonEscape(valueOrDefault(stage, "event")) + "\""
                + ",\"package\":\"" + jsonEscape(valueOrDefault(packageName, "unknown")) + "\""
                + ",\"message\":\"" + jsonEscape(sanitize(message)) + "\""
                + "}")
    }

    fun parse(raw: String?): MutableList<String?> {
        if (raw == null || raw.isBlank()) {
            return mutableListOf<String?>()
        }
        val events: MutableList<String?> = ArrayList<String?>()
        for (line in raw.split("\\R".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray()) {
            val timestampMillis = readLongField(line, "timestampMillis", 0L)
            val displayTime = readStringField(line, "displayTime")
            val sessionId = readStringField(line, "sessionId")
            val correlationId = readStringField(line, "correlationId")
            val entry = readStringField(line, "entry")
            val plane = readStringField(line, "plane")
            val category = readStringField(line, "category")
            val route = readStringField(line, "route")
            val routeName = readStringField(line, "routeName")
            val stage = readStringField(line, "stage")
            val packageName = readStringField(line, "package")
            val message = readStringField(line, "message")
            if (timestampMillis <= 0L || message.isBlank()) {
                continue
            }
            events.add(
                (valueOrDefault(displayTime, formatTime(timestampMillis))
                        + " source=runtime-transport"
                        + optionalPart("sessionId", sessionId)
                        + optionalPart("correlationId", correlationId)
                        + optionalPart("entry", entry)
                        + optionalPart("plane", plane)
                        + " category=" + valueOrDefault(category, "runtime")
                        + routePart(route)
                        + routeNamePart(routeName)
                        + " stage=" + valueOrDefault(stage, "event")
                        + " package=" + valueOrDefault(packageName, "unknown")
                        + " message=" + message)
            )
        }
        events.sortWith(compareBy { it.orEmpty() })
        return events
    }

    internal fun sanitize(value: String?): String {
        return if (value == null) "" else value.replace('\n', ' ').replace('\r', ' ')
            .trim { it <= ' ' }
    }

    internal fun valueOrDefault(value: String?, fallback: String): String {
        val normalized = if (value != null) value.trim { it <= ' ' } else ""
        return if (normalized.isEmpty()) fallback else normalized
    }

    private fun routePart(route: String?): String {
        val normalized = valueOrDefault(route, "")
        return if (normalized.isEmpty()) "" else " route=" + normalized
    }

    private fun routeNamePart(routeName: String?): String {
        val normalized = valueOrDefault(routeName, "")
        return if (normalized.isEmpty()) "" else " routeName=" + normalized
    }

    private fun optionalPart(name: String, value: String?): String {
        val normalized = valueOrDefault(value, "")
        return if (normalized.isEmpty()) "" else " $name=" + normalized
    }

    private fun readStringField(line: String, fieldName: String): String {
        val prefix = "\"" + fieldName + "\":\""
        var start = line.indexOf(prefix)
        if (start < 0) {
            return ""
        }
        start += prefix.length
        val value = StringBuilder()
        var escaped = false
        for (i in start..<line.length) {
            val ch = line.get(i)
            if (escaped) {
                value.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '"') {
                break
            } else {
                value.append(ch)
            }
        }
        return value.toString()
    }

    private fun readLongField(line: String, fieldName: String, fallback: Long): Long {
        val prefix = "\"" + fieldName + "\":"
        var start = line.indexOf(prefix)
        if (start < 0) {
            return fallback
        }
        start += prefix.length
        var end = start
        while (end < line.length && Character.isDigit(line.get(end))) {
            end++
        }
        try {
            return line.substring(start, end).toLong()
        } catch (exception: NumberFormatException) {
            return fallback
        }
    }

    private fun formatTime(millis: Long): String {
        return SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date(millis))
    }

    private fun jsonEscape(value: String): String {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
    }
}
