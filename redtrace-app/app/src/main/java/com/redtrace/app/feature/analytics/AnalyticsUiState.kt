package com.redtrace.app.feature.analytics

import com.redtrace.app.domain.model.AnalyticsSummary
import com.redtrace.app.domain.model.PostingCadenceMatrix
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

enum class TimezoneMode {
    LOCAL,
    UTC,
}

data class HeatmapPeak(
    val dayIndex: Int,
    val hour: Int,
    val count: Int,
)

data class AnalyticsUiState(
    val username: String = "",
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val timezoneMode: TimezoneMode = TimezoneMode.LOCAL,
    val localTimezoneOffsetMinutes: Int = 0,
    val summary: AnalyticsSummary? = null,
    val errorMessage: String? = null,
) {
    val useUtc: Boolean
        get() = timezoneMode == TimezoneMode.UTC

    val activeCadenceMatrix: PostingCadenceMatrix?
        get() = summary?.let { analytics ->
            when (timezoneMode) {
                TimezoneMode.LOCAL -> analytics.cadenceLocal
                TimezoneMode.UTC -> analytics.cadenceUtc
            }
        }
}

object AnalyticsFormatters {
    val DAY_LABELS: List<String> = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    private val CAKE_DAY_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
            .withZone(ZoneOffset.UTC)

    fun formatCakeDay(createdUtcSeconds: Long?): String {
        if (createdUtcSeconds == null || createdUtcSeconds <= 0L) {
            return "Unavailable"
        }
        return CAKE_DAY_FORMATTER.format(Instant.ofEpochSecond(createdUtcSeconds))
    }

    fun formatAccountAge(
        createdUtcSeconds: Long?,
        nowEpochSeconds: Long = Instant.now().epochSecond,
    ): String {
        if (createdUtcSeconds == null || createdUtcSeconds <= 0L) {
            return "Unavailable"
        }
        val created = Instant.ofEpochSecond(createdUtcSeconds)
        val now = Instant.ofEpochSecond(nowEpochSeconds)
        if (created.isAfter(now)) return "< 1 day"

        val totalDays = ChronoUnit.DAYS.between(created, now)
        val years = totalDays / 365L
        val remainingDaysAfterYears = totalDays % 365L
        val months = remainingDaysAfterYears / 30L

        return when {
            years > 0L && months > 0L -> "${years}y ${months}m"
            years > 0L -> "${years}y"
            months > 0L -> if (months == 1L) "1 month" else "$months months"
            totalDays > 0L -> if (totalDays == 1L) "1 day" else "$totalDays days"
            else -> "< 1 day"
        }
    }

    fun formatTimezoneOffset(offsetMinutes: Int): String {
        if (offsetMinutes == 0) return "UTC"
        val sign = if (offsetMinutes >= 0) "+" else "-"
        val absoluteMinutes = abs(offsetMinutes)
        val hours = absoluteMinutes / 60
        val minutes = absoluteMinutes % 60
        return String.format(Locale.US, "UTC%s%02d:%02d", sign, hours, minutes)
    }

    fun formatPercentage(value: Double): String =
        String.format(Locale.US, "%.1f%%", value.coerceIn(0.0, 100.0))

    fun findPeakSlot(matrix: PostingCadenceMatrix): HeatmapPeak? {
        if (matrix.maxCellCount <= 0) return null
        var bestDay = -1
        var bestHour = -1
        var bestCount = 0

        matrix.countsByDayAndHour.forEachIndexed { dayIdx, hours ->
            hours.forEachIndexed { hourIdx, count ->
                if (count > bestCount) {
                    bestCount = count
                    bestDay = dayIdx
                    bestHour = hourIdx
                }
            }
        }

        return if (bestDay in DAY_LABELS.indices && bestHour in 0..23 && bestCount > 0) {
            HeatmapPeak(dayIndex = bestDay, hour = bestHour, count = bestCount)
        } else {
            null
        }
    }

    fun formatPeakSlot(peak: HeatmapPeak): String {
        val dayName = DAY_LABELS.getOrElse(peak.dayIndex) { "Day" }
        val hourStart = String.format(Locale.US, "%02d:00", peak.hour)
        val hourEnd = String.format(Locale.US, "%02d:59", peak.hour)
        val itemLabel = if (peak.count == 1) "item" else "items"
        return "Peak: $dayName $hourStart–$hourEnd (${peak.count} $itemLabel)"
    }
}
