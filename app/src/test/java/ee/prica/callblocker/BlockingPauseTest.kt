package ee.prica.callblocker

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockingPauseTest {

    private val tallinn = ZoneId.of("Europe/Tallinn")

    private fun millis(localDateTime: String) =
        LocalDateTime.parse(localDateTime).atZone(tallinn).toInstant().toEpochMilli()

    @Test
    fun `blocking resumes exactly when the pause runs out`() {
        assertFalse(isBlockingActive(true, pausedUntilMillis = 1000, nowMillis = 999))
        assertTrue(isBlockingActive(true, pausedUntilMillis = 1000, nowMillis = 1000))
    }

    @Test
    fun `blocking is active when it was never paused`() {
        assertTrue(isBlockingActive(true, pausedUntilMillis = 0, nowMillis = 1000))
    }

    @Test
    fun `a pause running out does not turn on blocking that is switched off`() {
        assertFalse(isBlockingActive(false, pausedUntilMillis = 1000, nowMillis = 2000))
    }

    @Test
    fun `tomorrow morning is eight o'clock the next day`() {
        assertEquals(
            millis("2027-01-01T08:00"),
            tomorrowMorningMillis(millis("2026-12-31T23:50"), tallinn),
        )
        assertEquals(
            millis("2026-12-26T08:00"),
            tomorrowMorningMillis(millis("2026-12-25T00:10"), tallinn),
        )
    }

    @Test
    fun `tomorrow morning is still eight o'clock when the clocks change overnight`() {
        assertEquals(
            millis("2027-03-28T08:00"),
            tomorrowMorningMillis(millis("2027-03-27T20:00"), tallinn),
        )
        assertEquals(
            millis("2026-10-25T08:00"),
            tomorrowMorningMillis(millis("2026-10-24T20:00"), tallinn),
        )
    }
}
