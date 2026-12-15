package com.redtrace.app.core.security

import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.ExportFormat
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SourceKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryExporterTest {

    private val x = HistoryExporter.Companion

    private fun post(
        id: String = "abc",
        title: String? = "Title",
        body: String = "body",
        permalink: String = "/r/test/comments/abc/title/",
        created: Long = 1_700_000_000L,
        score: Int = 5,
        sources: Set<SourceKind> = setOf(SourceKind.PULLPUSH, SourceKind.ARCTIC_SHIFT),
    ) = RedditActivityItem(
        fullname = "t3_$id", id = id, kind = ActivityKind.POST, author = "spez", subreddit = "test",
        title = title, body = body, url = "https://example.com/x", permalink = permalink, score = score,
        numComments = 3, createdUtcSeconds = created, visibilityStatus = ItemVisibilityStatus.HIDDEN_FROM_PROFILE,
        sources = sources,
    )

    // ---------------- CSV helpers ----------------

    @Test
    fun formulaTriggersAreNeutralized() {
        for (s in listOf("=1+1", "+1", "-1", "@SUM(A1)", "\tcmd", "\rcmd", " =1+1", "=cmd|' /C calc'!A0")) {
            assertTrue("not neutralized: ${s.replace("\t", "\\t").replace("\r", "\\r")}", x.neutralizeCsvFormula(s).startsWith("'"))
            assertEquals("'$s", x.neutralizeCsvFormula(s))
        }
    }

    @Test
    fun harmlessValuesAreUntouched() {
        for (s in listOf("", "plain", "a=b", "1+1", "hello -world", " ", "r/test")) {
            assertEquals(s, x.neutralizeCsvFormula(s))
        }
    }

    @Test
    fun rfc4180Quoting() {
        assertEquals("plain", x.escapeCsvField("plain"))
        assertEquals("\"a,b\"", x.escapeCsvField("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", x.escapeCsvField("say \"hi\""))
        assertEquals("\"line1\nline2\"", x.escapeCsvField("line1\nline2"))
        assertEquals("\"a\r\nb\"", x.escapeCsvField("a\r\nb"))
    }

    @Test
    fun neutralizationHappensBeforeQuoting() {
        assertEquals("'=cmd|' /C calc'!A0", x.escapeCsvField("=cmd|' /C calc'!A0"))
        assertEquals("\"'=HYPERLINK(\"\"http://e.com\"\",\"\"x\"\")\"", x.escapeCsvField("=HYPERLINK(\"http://e.com\",\"x\")"))
    }

    /** Minimal RFC 4180 parser used as an independent oracle for the exporter output. */
    private fun parseCsv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
                inQuotes && c == '"' -> inQuotes = false
                inQuotes -> cell.append(c)
                c == '"' -> inQuotes = true
                c == ',' -> { row.add(cell.toString()); cell.clear() }
                c == '\r' && i + 1 < text.length && text[i + 1] == '\n' -> {
                    row.add(cell.toString()); cell.clear(); rows.add(row); row = mutableListOf(); i++
                }
                else -> cell.append(c)
            }
            i++
        }
        assertFalse("unterminated quote", inQuotes)
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
        return rows
    }

    @Test
    fun csvRoundTripsHostileContentWithConsistentColumns() {
        val items = listOf(
            post("a", title = "Hello, \"world\"", body = "line1\nline2, with comma\r\nand \"quotes\""),
            post("b", title = "=HYPERLINK(\"http://evil\",\"x\")", body = "@attacker"),
            post("c", title = null, body = "-2+3"),
            post("d", title = "ünïcode ✓ 日本語", body = ""),
        )
        val csv = x.formatAsCsv(items)
        assertTrue(csv.endsWith("\r\n"))
        val rows = parseCsv(csv)
        assertEquals(5, rows.size)
        val width = rows[0].size
        assertEquals(18, width)
        assertTrue(rows.all { it.size == width })
        assertEquals("fullname", rows[0][0])

        val col = rows[0].withIndex().associate { it.value to it.index }
        assertEquals("Hello, \"world\"", rows[1][col.getValue("title")])
        assertEquals("line1\nline2, with comma\r\nand \"quotes\"", rows[1][col.getValue("body")])
        assertEquals("'=HYPERLINK(\"http://evil\",\"x\")", rows[2][col.getValue("title")])
        assertEquals("'@attacker", rows[2][col.getValue("body")])
        assertEquals("", rows[3][col.getValue("title")])
        assertEquals("'-2+3", rows[3][col.getValue("body")])
        assertEquals("ünïcode ✓ 日本語", rows[4][col.getValue("title")])
        assertEquals("t3_a", rows[1][col.getValue("fullname")])
        assertEquals("HIDDEN_FROM_PROFILE", rows[1][col.getValue("visibility_status")])
        assertEquals("ARCTIC_SHIFT|PULLPUSH", rows[1][col.getValue("sources")])
        assertEquals("1700000000", rows[1][col.getValue("created_utc")])
    }

    @Test
    fun csvWithNoItemsIsHeaderOnly() {
        val rows = parseCsv(x.formatAsCsv(emptyList()))
        assertEquals(1, rows.size)
    }

    // ---------------- JSON ----------------

    @Test
    fun jsonIsValidAndRoundTripsContent() {
        val tricky = "quote \" backslash \\ newline\n tab\t unicode ✓ \u0001"
        val summary = ProfileSummary(
            username = "spez", status = ProfileStatus.CURATED_HIDDEN, createdUtcSeconds = 100L,
            totalRetrievedItems = 2, hiddenFromProfileCount = 1, liveUnverifiedCount = 1,
        )
        val out = x.formatAsJson("spez", listOf(post("a", body = tricky), post("b")), summary, exportedAtEpochMillis = 1000L)

        val root = Json.parseToJsonElement(out).jsonObject
        assertEquals("spez", root.getValue("username").jsonPrimitive.content)
        assertEquals("1970-01-01T00:00:01Z", root.getValue("exportedAtIso").jsonPrimitive.content)
        assertEquals(2, root.getValue("itemCount").jsonPrimitive.int)
        val ps = root.getValue("profileSummary").jsonObject
        assertEquals("CURATED_HIDDEN", ps.getValue("status").jsonPrimitive.content)
        assertEquals(1, ps.getValue("hiddenFromProfileCount").jsonPrimitive.int)

        val items: JsonArray = root.getValue("items").jsonArray
        assertEquals(2, items.size)
        val first: JsonObject = items[0].jsonObject
        assertEquals(tricky, first.getValue("body").jsonPrimitive.content)
        assertEquals("t3_a", first.getValue("fullname").jsonPrimitive.content)
        assertEquals("HIDDEN_FROM_PROFILE", first.getValue("visibilityStatus").jsonPrimitive.content)
        assertEquals(
            listOf("ARCTIC_SHIFT", "PULLPUSH"),
            first.getValue("sources").jsonArray.map { it.jsonPrimitive.content },
        )
        assertFalse(first.getValue("isBookmarked").jsonPrimitive.boolean)
        assertEquals("2023-11-14T22:13:20Z", first.getValue("createdIso").jsonPrimitive.content)
    }

    @Test
    fun jsonOmitsNullOptionalsAndSummary() {
        val root = Json.parseToJsonElement(x.formatAsJson("spez", listOf(post(title = null)), null, 0L)).jsonObject
        assertNull(root["profileSummary"])
        assertNull(root.getValue("items").jsonArray[0].jsonObject["title"])
    }

    @Test
    fun jsonWithNoItemsHasEmptyArray() {
        val root = Json.parseToJsonElement(x.formatAsJson("spez", emptyList(), null, 0L)).jsonObject
        assertEquals(0, root.getValue("items").jsonArray.size)
        assertEquals(0, root.getValue("itemCount").jsonPrimitive.int)
    }

    // ---------------- Markdown ----------------

    @Test
    fun markdownStructureAndBlockquotedBody() {
        val md = x.formatAsMarkdown("spez", listOf(post(body = "line one\nline two")), null, 0L)
        assertTrue(md.startsWith("# RedTrace Public History Export: u/spez"))
        assertTrue(md.contains("## 1. [POST] r/test"))
        assertTrue(md.contains("`t3_abc`"))
        assertTrue(md.contains("HIDDEN_FROM_PROFILE"))
        assertTrue(md.contains("> line one\n> line two\n"))
        assertTrue(md.contains("https://www.reddit.com/r/test/comments/abc/title/"))
    }

    @Test
    fun markdownNeverEmitsUntrustedPermalinkHosts() {
        val md = x.formatAsMarkdown("spez", listOf(post(permalink = "https://evil.com/phish")), null, 0L)
        assertFalse(md.contains("evil.com"))
    }

    @Test
    fun markdownEmptyState() {
        val md = x.formatAsMarkdown("spez", emptyList(), null, 0L)
        assertTrue(md.contains("_No public history items available for export._"))
    }

    @Test
    fun markdownIncludesVisibilityCountsWhenSummaryProvided() {
        val summary = ProfileSummary("spez", ProfileStatus.ACTIVE_PUBLIC, hiddenFromProfileCount = 7)
        val md = x.formatAsMarkdown("spez", emptyList(), summary, 0L)
        assertTrue(md.contains("7"))
        assertTrue(md.contains("ACTIVE_PUBLIC"))
    }

    // ---------------- dispatch, names, mime ----------------

    @Test
    fun formatDispatchesByExportFormat() {
        val items = listOf(post())
        assertTrue(x.format("spez", items, ExportFormat.CSV).startsWith("fullname,"))
        assertTrue(x.format("spez", items, ExportFormat.JSON).trimStart().startsWith("{"))
        assertTrue(x.format("spez", items, ExportFormat.MARKDOWN).startsWith("# RedTrace"))
    }

    @Test
    fun safeFileNames() {
        assertEquals("redtrace_spez_19700101_000000.json", x.buildSafeExportFileName("spez", ExportFormat.JSON, 0L))
        assertEquals("redtrace_spez_19700101_000000.csv", x.buildSafeExportFileName("spez", ExportFormat.CSV, 0L))
        assertEquals("redtrace_spez_19700101_000000.md", x.buildSafeExportFileName("spez", ExportFormat.MARKDOWN, 0L))
        assertEquals("redtrace_a-b_c_19700101_000000.json", x.buildSafeExportFileName("a-b_c", ExportFormat.JSON, 0L))

        val evil = x.buildSafeExportFileName("../../etc/passwd", ExportFormat.JSON, 0L)
        assertFalse(evil.contains("/") || evil.contains("\\") || evil.contains(".."))
        assertTrue(evil.startsWith("redtrace_"))
        assertEquals(1, evil.count { it == '.' })

        assertTrue(x.buildSafeExportFileName("!!!", ExportFormat.JSON, 0L).startsWith("redtrace_user_"))
        assertTrue(x.buildSafeExportFileName("", ExportFormat.JSON, 0L).startsWith("redtrace_user_"))
        val long = x.buildSafeExportFileName("a".repeat(100), ExportFormat.JSON, 0L)
        assertTrue(long.startsWith("redtrace_" + "a".repeat(32) + "_"))
    }

    @Test
    fun mimeTypesAndExtensions() {
        assertEquals("application/json", x.mimeTypeFor(ExportFormat.JSON))
        assertEquals("text/csv", x.mimeTypeFor(ExportFormat.CSV))
        assertEquals("text/markdown", x.mimeTypeFor(ExportFormat.MARKDOWN))
        assertEquals("json", x.extensionFor(ExportFormat.JSON))
        assertEquals("csv", x.extensionFor(ExportFormat.CSV))
        assertEquals("md", x.extensionFor(ExportFormat.MARKDOWN))
    }
}
