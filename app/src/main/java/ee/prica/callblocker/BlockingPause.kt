package ee.prica.callblocker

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
