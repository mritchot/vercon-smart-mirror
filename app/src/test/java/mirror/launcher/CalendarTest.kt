package mirror.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

/** Feed expansion under the mirror's own zone, where a date-only value is eight hours from UTC. */
class CalendarTest {
    private val zone = ZoneId.of("Asia/Singapore")
    private val from = LocalDate.of(2026, 9, 12).atStartOfDay(zone)
    private val to = from.plusDays(15)

    @Before
    fun singapore() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore"))
    }

    private fun ical(vararg events: String) =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//test//EN\r\n" + events.joinToString("") + "END:VCALENDAR\r\n"

    private fun allDay(uid: String, day: String, next: String, summary: String) =
        "BEGIN:VEVENT\r\nUID:$uid\r\nDTSTAMP:20260901T000000Z\r\nDTSTART;VALUE=DATE:$day\r\nDTEND;VALUE=DATE:$next\r\nSUMMARY:$summary\r\nEND:VEVENT\r\n"

    private fun timed(uid: String, start: String, end: String, summary: String) =
        "BEGIN:VEVENT\r\nUID:$uid\r\nDTSTAMP:20260901T000000Z\r\nDTSTART;TZID=Asia/Singapore:$start\r\nDTEND;TZID=Asia/Singapore:$end\r\nSUMMARY:$summary\r\nEND:VEVENT\r\n"

    @Test
    fun allDayEventLandsOnItsOwnDay() {
        val e = expand(ical(allDay("a", "20260912", "20260913", "Laundry day")), Cal.PERSONAL, from, to).single()
        assertTrue(e.allDay)
        assertEquals(LocalDate.of(2026, 9, 12), e.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 9, 13), e.end.toLocalDate())
    }

    @Test
    fun timedEventKeepsItsTimes() {
        val e = expand(ical(timed("t", "20260912T183000", "20260912T200000", "Dinner")), Cal.PERSONAL, from, to).single()
        assertFalse(e.allDay)
        assertEquals("18:30", e.start.format(HHMM))
        assertEquals("20:00", e.end.format(HHMM))
    }

    @Test
    fun overnightEventStartsToday() {
        val e = expand(ical(timed("o", "20260912T230000", "20260913T010000", "Overnight")), Cal.PERSONAL, from, to).single()
        assertEquals(LocalDate.of(2026, 9, 12), e.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 9, 13), e.end.toLocalDate())
    }

    @Test
    fun weeklyAllDayOverrideReplacesItsOccurrence() {
        val series = "BEGIN:VEVENT\r\nUID:s\r\nDTSTAMP:20260901T000000Z\r\nDTSTART;VALUE=DATE:20260907\r\nDTEND;VALUE=DATE:20260908\r\nRRULE:FREQ=WEEKLY;BYDAY=MO\r\nSUMMARY:Bins out\r\nEND:VEVENT\r\n"
        val moved = "BEGIN:VEVENT\r\nUID:s\r\nDTSTAMP:20260901T000000Z\r\nRECURRENCE-ID;VALUE=DATE:20260914\r\nDTSTART;VALUE=DATE:20260915\r\nDTEND;VALUE=DATE:20260916\r\nSUMMARY:Bins out (moved)\r\nEND:VEVENT\r\n"
        val days = expand(ical(series, moved), Cal.PERSONAL, from, to).map { it.start.toLocalDate() to it.summary }
        assertTrue("moved instance present: $days", (LocalDate.of(2026, 9, 15) to "Bins out (moved)") in days)
        assertTrue("original Monday suppressed: $days", days.none { it.first == LocalDate.of(2026, 9, 14) })
        assertTrue("next Monday still there: $days", (LocalDate.of(2026, 9, 21) to "Bins out") in days)
    }

    @Test
    fun weeklyTimedOverrideReplacesItsOccurrence() {
        val series = "BEGIN:VEVENT\r\nUID:w\r\nDTSTAMP:20260901T000000Z\r\nDTSTART;TZID=Asia/Singapore:20260907T090000\r\nDTEND;TZID=Asia/Singapore:20260907T093000\r\nRRULE:FREQ=WEEKLY;BYDAY=MO\r\nSUMMARY:Standup\r\nEND:VEVENT\r\n"
        val moved = "BEGIN:VEVENT\r\nUID:w\r\nDTSTAMP:20260901T000000Z\r\nRECURRENCE-ID;TZID=Asia/Singapore:20260914T090000\r\nDTSTART;TZID=Asia/Singapore:20260914T140000\r\nDTEND;TZID=Asia/Singapore:20260914T143000\r\nSUMMARY:Standup (moved)\r\nEND:VEVENT\r\n"
        val rows = expand(ical(series, moved), Cal.WORK, from, to).map { it.start.format(HHMM) + " " + it.start.toLocalDate() + " " + it.summary }
        assertTrue("moved: $rows", "14:00 2026-09-14 Standup (moved)" in rows)
        assertFalse("original suppressed: $rows", "09:00 2026-09-14 Standup" in rows)
        assertTrue("next week intact: $rows", "09:00 2026-09-21 Standup" in rows)
    }

    /** What starts here in the two weeks from Monday 26 October 2026; Toronto's clocks go back on 1 November. */
    private fun starts(vararg parts: String): List<String> {
        val first = LocalDate.of(2026, 10, 26).atStartOfDay(zone)
        return expand(ical(*parts), Cal.WORK, first, first.plusDays(14)).map { "${it.start.dayOfWeek} ${it.start.format(HHMM)} ${it.summary}" }
    }

    private fun weekly(start: String, rule: String = "FREQ=WEEKLY") =
        "BEGIN:VEVENT\r\nUID:z\r\nDTSTAMP:20260901T000000Z\r\nDTSTART$start\r\nDURATION:PT1H\r\nRRULE:$rule\r\nSUMMARY:Call\r\nEND:VEVENT\r\n"

    @Test
    fun seriesKeepsItsHourAcrossAClockChange() {
        val expected = listOf("MONDAY 21:00 Call", "MONDAY 22:00 Call")
        assertEquals(expected, starts(weekly(";TZID=America/Toronto:20260907T090000")))
        // The same series through a zone that the feed defines itself.
        val eastern = "BEGIN:VTIMEZONE\r\nTZID:Eastern Standard Time\r\n" +
            "BEGIN:STANDARD\r\nDTSTART:16010101T020000\r\nTZOFFSETFROM:-0400\r\nTZOFFSETTO:-0500\r\nRRULE:FREQ=YEARLY;BYDAY=1SU;BYMONTH=11\r\nEND:STANDARD\r\n" +
            "BEGIN:DAYLIGHT\r\nDTSTART:16010101T020000\r\nTZOFFSETFROM:-0500\r\nTZOFFSETTO:-0400\r\nRRULE:FREQ=YEARLY;BYDAY=2SU;BYMONTH=3\r\nEND:DAYLIGHT\r\nEND:VTIMEZONE\r\n"
        assertEquals(expected, starts(eastern, weekly(";TZID=Eastern Standard Time:20260907T090000")))
    }

    @Test
    fun seriesKeepsItsWeekdayInItsOwnZone() {
        // Monday evening in Toronto, and late Monday in UTC, are Tuesday morning here.
        assertEquals(listOf("TUESDAY 09:00 Call", "TUESDAY 10:00 Call"), starts(weekly(";TZID=America/Toronto:20260907T210000", "FREQ=WEEKLY;BYDAY=MO")))
        assertEquals(listOf("TUESDAY 06:00 Call", "TUESDAY 06:00 Call"), starts(weekly(":20260907T220000Z", "FREQ=WEEKLY;BYDAY=MO")))
    }

    @Test
    fun seriesWithoutAUsableZoneRepeatsInTheMirrorsOwn() {
        val expected = listOf("MONDAY 09:00 Call", "MONDAY 09:00 Call")
        assertEquals(expected, starts(weekly(":20260907T090000", "FREQ=WEEKLY;BYDAY=MO")))
        assertEquals(expected, starts(weekly(";TZID=Nowhere/Land:20260907T090000", "FREQ=WEEKLY;BYDAY=MO")))
    }

    @Test
    fun overrideReplacesItsOccurrenceInAnotherZone() {
        val moved = "BEGIN:VEVENT\r\nUID:z\r\nDTSTAMP:20260901T000000Z\r\nRECURRENCE-ID;TZID=America/Toronto:20261102T210000\r\nDTSTART;TZID=America/Toronto:20261102T180000\r\nDURATION:PT1H\r\nSUMMARY:Call (moved)\r\nEND:VEVENT\r\n"
        val rows = starts(weekly(";TZID=America/Toronto:20260907T210000", "FREQ=WEEKLY;BYDAY=MO"), moved)
        assertEquals(listOf("TUESDAY 09:00 Call", "TUESDAY 07:00 Call (moved)"), rows)
    }
}
