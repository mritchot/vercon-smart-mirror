package me.ritchot.mirror

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** The weekly hidden window, the night window, and the next boundary, with the defaults. */
class ConfigTest {
    private val zone = ZoneId.of("Asia/Singapore")
    private val cfg = ConfigValues()
    private fun at(month: Int, day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2026, month, day, hour, minute).atZone(zone)

    @Test
    fun workHiddenFridayAfternoonToSundayEvening() {
        assertFalse(workHidden(at(9, 11, 15, 59), cfg)) // Friday, before 16:00
        assertTrue(workHidden(at(9, 11, 16, 0), cfg)) // from is inclusive
        assertTrue(workHidden(at(9, 12, 12, 0), cfg)) // Saturday
        assertFalse(workHidden(at(9, 13, 19, 0), cfg)) // until is exclusive
        assertFalse(workHidden(at(9, 14, 9, 0), cfg)) // Monday
    }

    @Test
    fun holidayHidesWorkThroughTheDayBefore() {
        val holiday = cfg.copy(holidayUntil = at(9, 16, 0).toLocalDate().toEpochDay())
        assertTrue(workHidden(at(9, 15, 12, 0), holiday))
        assertFalse(workHidden(at(9, 16, 12, 0), holiday))
    }

    @Test
    fun nightWrapsMidnight() {
        assertTrue(isNight(at(9, 12, 23, 0), cfg))
        assertTrue(isNight(at(9, 12, 6, 44), cfg))
        assertFalse(isNight(at(9, 12, 6, 45), cfg))
        assertTrue(isNight(at(9, 12, 19, 15), cfg))
        assertFalse(isNight(at(9, 12, 12, 0), cfg))
    }

    @Test
    fun nextBoundaryIsTheComingEdgeOfTheWindow() {
        assertEquals(at(9, 13, 19, 0), nextScheduleBoundary(at(9, 12, 12, 0), cfg)) // Saturday noon: Sunday 19:00
        assertEquals(at(9, 18, 16, 0), nextScheduleBoundary(at(9, 13, 20, 0), cfg)) // Sunday evening: next Friday 16:00
    }
}
