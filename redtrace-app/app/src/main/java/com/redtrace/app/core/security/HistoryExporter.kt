package com.redtrace.app.core.security

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.redtrace.app.domain.model.ExportFormat
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.parser.UriSecurityPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ExportedFileResult(
    val file: File,
    val contentUri: Uri,
    val mimeType: String,
    val fileName: String,
)

/**
 * Exports a user's retrieved public Reddit history to JSON, CSV (RFC 4180 + formula-injection
 * neutralized), or Markdown inside `context.cacheDir/exports/`, prunes stale export artifacts,
 * and exposes a scoped `FileProvider` URI for `ACTION_SEND` sharing with zero storage write
 * permissions.
 */
class HistoryExporter(
    private val context: Context,
) {
    private val exportsDir: File
        get() = File(context.cacheDir, EXPORTS_DIR_NAME)

    private val fileProviderAuthority: String
        get() = "${context.packageName}$FILE_PROVIDER_AUTHORITY_SUFFIX"

    suspend fun exportToCacheFile(
        username: String,
        items: List<RedditActivityItem>,
        format: ExportFormat,
        profileSummary: ProfileSummary? = null,
        exportedAtEpochMillis: Long = System.currentTimeMillis(),
    ): ExportedFileResult = withContext(Dispatchers.IO) {
        val dir = exportsDir
        if (!dir.exists()) {
            dir.mkdirs()
        }

        pruneStaleExports(nowEpochMillis = exportedAtEpochMillis)

        val fileName = buildSafeExportFileName(
            username = username,
            format = format,
            exportedAtEpochMillis = exportedAtEpochMillis,
        )
        val targetFile = File(dir, fileName)

        // Defense-in-depth: confirm canonical path remains strictly inside cacheDir/exports/.
        val canonicalDir = dir.canonicalFile
        val canonicalTarget = targetFile.canonicalFile
        if (canonicalTarget.parentFile != canonicalDir) {
            throw SecurityException("Export path escaped cache exports directory")
        }

        val content = format(
            username = username,
            items = items,
            format = format,
            profileSummary = profileSummary,
            exportedAtEpochMillis = exportedAtEpochMillis,
        )
        canonicalTarget.writeText(content, StandardCharsets.UTF_8)

        val contentUri = FileProvider.getUriForFile(
            context,
            fileProviderAuthority,
            canonicalTarget,
        )
        ExportedFileResult(
            file = canonicalTarget,
            contentUri = contentUri,
            mimeType = mimeTypeFor(format),
            fileName = fileName,
        )
    }

    fun buildShareIntent(
        exported: ExportedFileResult,
        chooserTitle: String = "Export RedTrace History",
    ): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = exported.mimeType
            putExtra(Intent.EXTRA_STREAM, exported.contentUri)
            putExtra(Intent.EXTRA_SUBJECT, exported.fileName)
            clipData = ClipData.newRawUri(exported.fileName, exported.contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun pruneStaleExports(
        maxAgeMillis: Long = DEFAULT_MAX_EXPORT_AGE_MILLIS,
        maxRetainedFiles: Int = MAX_CACHED_EXPORT_FILES,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): Int {
        val dir = exportsDir
        if (!dir.exists() || !dir.isDirectory) return 0

        val files = dir.listFiles()?.filter { it.isFile } ?: return 0
        var deletedCount = 0
        val cutoffMillis = nowEpochMillis - maxAgeMillis.coerceAtLeast(0L)

        val surviving = mutableListOf<File>()
        for (file in files) {
            if (file.lastModified() < cutoffMillis) {
                if (file.delete()) {
                    deletedCount += 1
                }
            } else {
                surviving.add(file)
            }
        }

        val retainCap = maxRetainedFiles.coerceAtLeast(0)
        if (surviving.size > retainCap) {
            surviving.sortBy { it.lastModified() }
            val excessCount = surviving.size - retainCap
            for (index in 0 until excessCount) {
                if (surviving[index].delete()) {
                    deletedCount += 1
                }
            }
        }

        return deletedCount
    }

    fun clearAllExports(): Int {
        val dir = exportsDir
        if (!dir.exists() || !dir.isDirectory) return 0
        val files = dir.listFiles() ?: return 0
        var deletedCount = 0
        for (file in files) {
            if (file.isFile && file.delete()) {
                deletedCount += 1
            }
        }
        return deletedCount
    }

    companion object {
        const val EXPORTS_DIR_NAME = "exports"
        const val FILE_PROVIDER_AUTHORITY_SUFFIX = ".fileprovider"
        const val DEFAULT_MAX_EXPORT_AGE_MILLIS = 60L * 60L * 1000L // 1 hour
        const val MAX_CACHED_EXPORT_FILES = 10

        private const val CRLF = "\r\n"
        private val SAFE_FILENAME_CHARS_REGEX = Regex("[^A-Za-z0-9_-]")
        private val FILE_TIMESTAMP_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT)
                .withZone(ZoneOffset.UTC)

        private val FORMULA_TRIGGER_CHARS = setOf('=', '+', '-', '@', '\t', '\r')

        private val PRETTY_JSON = Json {
            prettyPrint = true
            encodeDefaults = true
        }

        private val CSV_HEADERS = listOf(
            "fullname",
            "id",
            "kind",
            "author",
            "subreddit",
            "created_utc",
            "created_iso",
            "score",
            "num_comments",
            "visibility_status",
            "sources",
            "title",
            "body",
            "permalink",
            "url",
            "is_nsfw",
            "is_media",
            "is_bookmarked",
        )

        fun format(
            username: String,
            items: List<RedditActivityItem>,
            format: ExportFormat,
            profileSummary: ProfileSummary? = null,
            exportedAtEpochMillis: Long = System.currentTimeMillis(),
        ): String = when (format) {
            ExportFormat.JSON -> formatAsJson(
                username = username,
                items = items,
                profileSummary = profileSummary,
                exportedAtEpochMillis = exportedAtEpochMillis,
            )

            ExportFormat.CSV -> formatAsCsv(items)

            ExportFormat.MARKDOWN -> formatAsMarkdown(
                username = username,
                items = items,
                profileSummary = profileSummary,
                exportedAtEpochMillis = exportedAtEpochMillis,
            )
        }

        fun formatAsJson(
            username: String,
            items: List<RedditActivityItem>,
            profileSummary: ProfileSummary? = null,
            exportedAtEpochMillis: Long = System.currentTimeMillis(),
        ): String {
            val root = buildJsonObject {
                put("username", username)
                put("exportedAtIso", formatEpochMillisIso(exportedAtEpochMillis))
                put("itemCount", items.size)

                if (profileSummary != null) {
                    put(
                        "profileSummary",
                        buildJsonObject {
                            put("username", profileSummary.username)
                            put("status", profileSummary.status.name)
                            profileSummary.createdUtcSeconds?.let { put("createdUtcSeconds", it) }
                            profileSummary.linkKarma?.let { put("linkKarma", it) }
                            profileSummary.commentKarma?.let { put("commentKarma", it) }
                            put("isVerifiedLive", profileSummary.isVerifiedLive)
                            put("totalRetrievedItems", profileSummary.totalRetrievedItems)
                            put("liveVisibleCount", profileSummary.liveVisibleCount)
                            put("hiddenFromProfileCount", profileSummary.hiddenFromProfileCount)
                            put("archivedDeletedCount", profileSummary.archivedDeletedCount)
                            put("liveUnverifiedCount", profileSummary.liveUnverifiedCount)
                        },
                    )
                }

                put(
                    "items",
                    buildJsonArray {
                        for (item in items) {
                            add(
                                buildJsonObject {
                                    put("fullname", item.fullname)
                                    put("id", item.id)
                                    put("kind", item.kind.name)
                                    put("author", item.author)
                                    put("subreddit", item.subreddit)
                                    item.title?.let { put("title", it) }
                                    put("body", item.body)
                                    item.url?.let { put("url", it) }
                                    put("permalink", item.permalink)
                                    put("score", item.score)
                                    item.numComments?.let { put("numComments", it) }
                                    put("createdUtcSeconds", item.createdUtcSeconds)
                                    put("createdIso", formatEpochSecondsIso(item.createdUtcSeconds))
                                    item.linkId?.let { put("linkId", it) }
                                    item.parentId?.let { put("parentId", it) }
                                    put("isNsfw", item.isNsfw)
                                    put("isMedia", item.isMedia)
                                    put("visibilityStatus", item.visibilityStatus.name)
                                    put(
                                        "sources",
                                        buildJsonArray {
                                            for (source in item.sources.sortedBy { it.name }) {
                                                add(source.name)
                                            }
                                        },
                                    )
                                    put("isBookmarked", item.isBookmarked)
                                },
                            )
                        }
                    },
                )
            }
            return PRETTY_JSON.encodeToString(JsonObject.serializer(), root)
        }

        fun formatAsCsv(items: List<RedditActivityItem>): String {
            val sb = StringBuilder()
            sb.append(CSV_HEADERS.joinToString(",") { escapeCsvField(it) })
            sb.append(CRLF)

            for (item in items) {
                val sourcesJoined = item.sources.sortedBy { it.name }.joinToString("|") { it.name }
                val row = listOf(
                    item.fullname,
                    item.id,
                    item.kind.name,
                    item.author,
                    item.subreddit,
                    item.createdUtcSeconds.toString(),
                    formatEpochSecondsIso(item.createdUtcSeconds),
                    item.score.toString(),
                    item.numComments?.toString().orEmpty(),
                    item.visibilityStatus.name,
                    sourcesJoined,
                    item.title.orEmpty(),
                    item.body,
                    item.permalink,
                    item.url.orEmpty(),
                    item.isNsfw.toString(),
                    item.isMedia.toString(),
                    item.isBookmarked.toString(),
                )
                sb.append(row.joinToString(",") { escapeCsvField(it) })
                sb.append(CRLF)
            }
            return sb.toString()
        }

        fun formatAsMarkdown(
            username: String,
            items: List<RedditActivityItem>,
            profileSummary: ProfileSummary? = null,
            exportedAtEpochMillis: Long = System.currentTimeMillis(),
        ): String {
            val sb = StringBuilder()
            sb.append("# RedTrace Public History Export: u/").append(username).append('\n')
            sb.append('\n')
            sb.append("- **Exported (UTC):** ").append(formatEpochMillisIso(exportedAtEpochMillis)).append('\n')
            sb.append("- **Total Items:** ").append(items.size).append('\n')
            if (profileSummary != null) {
                sb.append("- **Profile Status:** ").append(profileSummary.status.name).append('\n')
                sb.append("- **Live Visible:** ").append(profileSummary.liveVisibleCount)
                    .append(" | **Hidden from Profile:** ").append(profileSummary.hiddenFromProfileCount)
                    .append(" | **Archived Deleted/Removed:** ").append(profileSummary.archivedDeletedCount)
                    .append(" | **Live Unverified:** ").append(profileSummary.liveUnverifiedCount)
                    .append('\n')
            }
            sb.append('\n')

            if (items.isEmpty()) {
                sb.append("_No public history items available for export._\n")
                return sb.toString()
            }

            for ((index, item) in items.withIndex()) {
                val safeLink = UriSecurityPolicy.buildSafePermalinkUrl(item.permalink)
                val sources = item.sources.sortedBy { it.name }.joinToString(", ") { it.name }
                sb.append("## ")
                    .append(index + 1)
                    .append(". [")
                    .append(item.kind.name)
                    .append("] r/")
                    .append(item.subreddit)
                    .append(" — ")
                    .append(formatEpochSecondsIso(item.createdUtcSeconds))
                    .append('\n')
                sb.append('\n')
                sb.append("- **Fullname:** `").append(item.fullname).append("`\n")
                sb.append("- **Status:** ").append(item.visibilityStatus.name)
                    .append(" | **Score:** ").append(item.score)
                if (item.numComments != null) {
                    sb.append(" | **Comments:** ").append(item.numComments)
                }
                sb.append('\n')
                if (sources.isNotEmpty()) {
                    sb.append("- **Sources:** ").append(sources).append('\n')
                }
                if (safeLink != null) {
                    sb.append("- **Permalink:** ").append(safeLink).append('\n')
                }
                if (!item.title.isNullOrBlank()) {
                    sb.append("\n**Title:** ").append(item.title.trim()).append('\n')
                }
                if (item.body.isNotBlank()) {
                    sb.append('\n')
                    for (line in item.body.trim().lines()) {
                        sb.append("> ").append(line).append('\n')
                    }
                }
                sb.append("\n---\n\n")
            }

            return sb.toString()
        }

        /**
         * Neutralizes spreadsheet formula injection (CSV Injection / DDE) by prefixing cells
         * starting with `=`, `+`, `-`, `@`, `\t`, or `\r` (including space-padded triggers)
         * with a leading single quote (`'`).
         */
        fun neutralizeCsvFormula(value: String): String {
            if (value.isEmpty()) return value
            val firstChar = value[0]
            val firstNonSpace = value.trimStart(' ').firstOrNull()
            return if (firstChar in FORMULA_TRIGGER_CHARS || firstNonSpace in FORMULA_TRIGGER_CHARS) {
                "'$value"
            } else {
                value
            }
        }

        /**
         * Applies spreadsheet formula-injection neutralization followed by RFC 4180 quoting.
         */
        fun escapeCsvField(value: String): String {
            val safe = neutralizeCsvFormula(value)
            val requiresQuoting = safe.any { it == ',' || it == '"' || it == '\r' || it == '\n' }
            if (!requiresQuoting) {
                return safe
            }
            val doubledQuotes = safe.replace("\"", "\"\"")
            return "\"$doubledQuotes\""
        }

        fun buildSafeExportFileName(
            username: String,
            format: ExportFormat,
            exportedAtEpochMillis: Long = System.currentTimeMillis(),
        ): String {
            val safeUser = username
                .trim()
                .replace(SAFE_FILENAME_CHARS_REGEX, "_")
                .trim('_')
                .take(32)
                .ifEmpty { "user" }
            val timestamp = FILE_TIMESTAMP_FORMATTER.format(Instant.ofEpochMilli(exportedAtEpochMillis))
            return "redtrace_${safeUser}_${timestamp}.${extensionFor(format)}"
        }

        fun mimeTypeFor(format: ExportFormat): String = when (format) {
            ExportFormat.JSON -> "application/json"
            ExportFormat.CSV -> "text/csv"
            ExportFormat.MARKDOWN -> "text/markdown"
        }

        fun extensionFor(format: ExportFormat): String = when (format) {
            ExportFormat.JSON -> "json"
            ExportFormat.CSV -> "csv"
            ExportFormat.MARKDOWN -> "md"
        }

        private fun formatEpochSecondsIso(epochSeconds: Long): String =
            Instant.ofEpochSecond(epochSeconds).toString()

        private fun formatEpochMillisIso(epochMillis: Long): String =
            Instant.ofEpochMilli(epochMillis).toString()
    }
}
