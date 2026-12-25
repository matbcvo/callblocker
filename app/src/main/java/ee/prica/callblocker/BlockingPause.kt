package ee.prica.callblocker

import android.content.Context
import android.text.format.DateUtils
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

internal const val ONE_HOUR_MILLIS = 60 * 60 * 1000L

private val MORNING: LocalTime = LocalTime.of(8, 0)

/**
 * Whether calls are screened at [nowMillis]. A pause needs no alarm to end: every call
 * compares the clock with the time the pause runs out.
 */
internal fun isBlockingActive(
    blockingEnabled: Boolean,
    pausedUntilMillis: Long,
    nowMillis: Long,
): Boolean = blockingEnabled && nowMillis >= pausedUntilMillis

/** Eight in the morning on the day after [nowMillis]. */
internal fun tomorrowMorningMillis(nowMillis: Long, timeZone: ZoneId): Long =
    Instant.ofEpochMilli(nowMillis)
        .atZone(timeZone)
        .toLocalDate()
        .plusDays(1)
        .atTime(MORNING)
        .atZone(timeZone)
        .toInstant()
        .toEpochMilli()

/** Just the time, or the weekday as well when the pause does not end today. */
internal fun Context.describePauseEnd(pausedUntilMillis: Long): String {
    val weekday = if (DateUtils.isToday(pausedUntilMillis)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY
    return DateUtils.formatDateTime(
        this,
        pausedUntilMillis,
        DateUtils.FORMAT_SHOW_TIME or weekday,
    )
}
