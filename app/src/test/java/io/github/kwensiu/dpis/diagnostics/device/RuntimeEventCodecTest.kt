package io.github.kwensiu.dpis.diagnostics.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeEventCodecTest {
    @Test
    fun encodePreservesGoldenFieldOrderAndDefaults() {
        val line = RuntimeEventCodec.encode(
            timestampMillis = 1700000000100L,
            sessionIdHint = "session-1",
            category = "runtime",
            route = "font",
            routeName = "textview_sp_rewrite",
            stage = "dpis_log",
            packageName = "com.example.app",
            message = "target app matched",
            entry = "module",
            plane = "app-process",
            displayTime = "11-14 22:13:20.100",
        )

        assertEquals(
            "{\"timestampMillis\":1700000000100," +
                "\"displayTime\":\"11-14 22:13:20.100\"," +
                "\"source\":\"runtime-transport\",\"sessionId\":\"session-1\"," +
                "\"correlationId\":\"session-1\",\"entry\":\"module\"," +
                "\"plane\":\"app-process\",\"category\":\"runtime\"," +
                "\"route\":\"font\",\"routeName\":\"textview_sp_rewrite\"," +
                "\"stage\":\"dpis_log\",\"package\":\"com.example.app\"," +
                "\"message\":\"target app matched\"}",
            line,
        )
    }

    @Test
    fun encodeEscapesQuotesAndBackslashesAndSanitizesMessageLines() {
        val line = RuntimeEventCodec.encode(
            timestampMillis = 1700000000100L,
            sessionIdHint = "session\\\"1",
            category = "runtime",
            route = "route",
            routeName = "name",
            stage = "stage",
            packageName = "com.example.app",
            message = "  quoted \"message\" \\ path\nnext\r  ",
            entry = "entry\\\"value",
            plane = "plane",
            displayTime = "fixed",
        )

        assertTrue(line.contains("\"sessionId\":\"session\\\\\\\"1\""))
        assertTrue(line.contains("\"entry\":\"entry\\\\\\\"value\""))
        assertTrue(line.contains("\"message\":\"quoted \\\"message\\\" \\\\ path next\""))
        assertFalse(line.contains("\n"))
        assertFalse(line.contains("\r"))
    }

    @Test
    fun parseFiltersInvalidLinesSortsEventsAndKeepsLegacyOptionalFieldsAbsent() {
        val raw = """
            {"timestampMillis":200,"displayTime":"02-later","source":"runtime-transport","category":"runtime","route":"font","routeName":"name","stage":"event","package":"pkg","message":"later"}
            {"timestampMillis":0,"displayTime":"00-invalid","message":"ignored"}
            {"timestampMillis":100,"displayTime":"01-earlier","source":"runtime-transport","category":"runtime","route":"","stage":"event","package":"pkg","message":"earlier"}
            {"timestampMillis":300,"displayTime":"03-empty","message":"   "}
        """.trimIndent()

        val events = RuntimeEventCodec.parse(raw)

        assertEquals(2, events.size)
        assertEquals(
            "01-earlier source=runtime-transport category=runtime stage=event package=pkg message=earlier",
            events[0],
        )
        assertEquals(
            "02-later source=runtime-transport category=runtime route=font routeName=name " +
                "stage=event package=pkg message=later",
            events[1],
        )
        assertFalse(events[0].orEmpty().contains("sessionId="))
        assertFalse(events[0].orEmpty().contains("correlationId="))
        assertFalse(events[0].orEmpty().contains("entry="))
        assertFalse(events[0].orEmpty().contains("plane="))
    }

    @Test
    fun parseUnescapesQuotedAndBackslashFields() {
        val events = RuntimeEventCodec.parse(
            "{\"timestampMillis\":100,\"displayTime\":\"fixed\",\"message\":\"say \\\"hi\\\" \\\\ path\"}",
        )

        assertEquals(
            "fixed source=runtime-transport category=runtime stage=event package=unknown " +
                "message=say \"hi\" \\ path",
            events.single(),
        )
    }
}
