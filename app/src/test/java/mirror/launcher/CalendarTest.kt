package mirror.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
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

    /** Toronto's time zone as a feed may define it, under a name of its own. */
    private val eastern = "BEGIN:VTIMEZONE\r\nTZID:Eastern Standard Time\r\n" +
        "BEGIN:STANDARD\r\nDTSTART:16010101T020000\r\nTZOFFSETFROM:-0400\r\nTZOFFSETTO:-0500\r\nRRULE:FREQ=YEARLY;BYDAY=1SU;BYMONTH=11\r\nEND:STANDARD\r\n" +
        "BEGIN:DAYLIGHT\r\nDTSTART:16010101T020000\r\nTZOFFSETFROM:-0500\r\nTZOFFSETTO:-0400\r\nRRULE:FREQ=YEARLY;BYDAY=2SU;BYMONTH=3\r\nEND:DAYLIGHT\r\nEND:VTIMEZONE\r\n"

    private fun weekly(start: String, rule: String = "FREQ=WEEKLY") =
        "BEGIN:VEVENT\r\nUID:z\r\nDTSTAMP:20260901T000000Z\r\nDTSTART$start\r\nDURATION:PT1H\r\nRRULE:$rule\r\nSUMMARY:Call\r\nEND:VEVENT\r\n"

    @Test
    fun seriesKeepsItsHourAcrossAClockChange() {
        val expected = listOf("MONDAY 21:00 Call", "MONDAY 22:00 Call")
        assertEquals(expected, starts(weekly(";TZID=America/Toronto:20260907T090000")))
        assertEquals(expected, starts(eastern, weekly(";TZID=Eastern Standard Time:20260907T090000")))
    }

    @Test
    fun hoursNextToAClockChangeHold() {
        fun eastern(start: String) = starts(eastern, weekly(";TZID=Eastern Standard Time:$start"))
        val saturdays = listOf("SUNDAY 10:00 Call", "SUNDAY 11:00 Call")
        assertEquals("the evening before", saturdays, eastern("20260905T220000"))
        assertEquals("a series that starts then", saturdays, eastern("20261031T220000"))
        assertEquals("noon on the day", listOf("MONDAY 01:00 Call"), eastern("20261101T120000"))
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

    @Test(timeout = 20_000)
    fun ruleThatRepeatsEveryMinuteOrSecondIsRefused() {
        val once = listOf("MONDAY 09:00 Call")
        val lists = "BYHOUR=${(0..23).joinToString(",")};BYMINUTE=${(0..59).joinToString(",")}"
        for (rule in listOf("FREQ=SECONDLY", "FREQ=SECONDLY;COUNT=2000000000", "FREQ=MINUTELY", "FREQ=DAILY;$lists", "FREQ=HOURLY;INTERVAL=2147483647;BYHOUR=1")) {
            assertEquals(rule, once, starts(weekly(":20261026T090000", rule)))
            assertEquals("$rule from 1990", emptyList<String>(), starts(weekly(":19900101T090000", rule)))
        }
        // The library steps through the rules of a time zone while it reads the feed.
        val zone = "BEGIN:VTIMEZONE\r\nTZID:Odd\r\nBEGIN:STANDARD\r\nDTSTART:19700101T000000\r\nTZOFFSETFROM:+0800\r\nTZOFFSETTO:+0800\r\nRRULE:FREQ=SECONDLY\r\nEND:STANDARD\r\nEND:VTIMEZONE\r\n"
        assertEquals(once + once, starts(zone, weekly(";TZID=Odd:20261026T090000")))
    }

    @Test(timeout = 20_000)
    fun clockChangeKeepsOnlyARuleForOnceAYear() {
        // Summer time starts by the rule. Without it, the one change to standard time in 2000 is the last.
        fun call(rule: String) = starts(
            "BEGIN:VTIMEZONE\r\nTZID:Odd\r\nBEGIN:DAYLIGHT\r\nDTSTART:19990101T000000\r\nTZOFFSETFROM:+0800\r\nTZOFFSETTO:+0900\r\nRRULE:FREQ=YEARLY$rule\r\nEND:DAYLIGHT\r\n" +
                "BEGIN:STANDARD\r\nDTSTART:20000101T000000\r\nTZOFFSETFROM:+0900\r\nTZOFFSETTO:+0800\r\nEND:STANDARD\r\nEND:VTIMEZONE\r\n",
            weekly(";TZID=Odd:20261026T090000", "FREQ=YEARLY"),
        )
        val often = listOf(
            ";BYDAY=MO,TU,WE,TH,FR,SA,SU", ";BYDAY=SU", ";BYMONTH=3;BYDAY=SU", ";BYMONTHDAY=8", ";BYDAY=SU;BYMONTHDAY=1,2,3,4,5,6,7",
            ";BYMONTH=3;BYMONTHDAY=1,2", ";BYYEARDAY=1,2", ";BYMONTH=3;BYDAY=SU;BYMONTHDAY=1,2,3,4,5,6,7,8", ";BYWEEKNO=1", ";BYWEEKNO=1,2;BYDAY=SU", ";BYMONTH=1,2",
            ";BYDAY=0SU",
        )
        for (rule in often) {
            assertEquals(rule, listOf("MONDAY 09:00 Call"), call(rule))
        }
        val once = listOf(
            "", ";BYMONTH=3", ";BYMONTH=3;BYDAY=2SU", ";BYMONTH=3;BYDAY=SU;BYSETPOS=2", ";BYMONTH=3;BYDAY=SU;BYMONTHDAY=8,9,10,11,12,13,14", ";BYMONTH=3;BYMONTHDAY=8",
            ";BYMONTH=3;BYDAY=SU;BYMONTHDAY=26,27,28,29,30,31,32", ";BYDAY=SU;BYYEARDAY=67,68,69,70,71,72,73", ";BYYEARDAY=67", ";BYWEEKNO=10;BYDAY=SU", "\r\nEXRULE:FREQ=YEARLY",
        )
        for (rule in once) {
            assertEquals(rule, listOf("MONDAY 08:00 Call"), call(rule))
        }
    }

    @Test(timeout = 20_000)
    fun longSeriesIsCutOffWithoutTheRestOfTheFeed() {
        assertEquals(14, starts(weekly(":19900101T090000", "FREQ=DAILY;COUNT=20000")).size)
        val other = timed("o", "20260914T183000", "20260914T200000", "Dinner")
        val counted = ical(weekly(":19700101T090000", "FREQ=HOURLY;COUNT=999999999"), other)
        assertEquals(listOf("Dinner"), expand(counted, Cal.WORK, from, to).map { it.summary })
        // Every date of this one costs the library a month of minutes.
        val slow = "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR,SA,SU;BYHOUR=${(0..23).joinToString(",")};BYMINUTE=${(0..58).joinToString(",")};BYSETPOS=-1"
        assertEquals(listOf("Dinner"), expand(ical(weekly(":00010101T090000", slow), other), Cal.WORK, from, to, seriesMs = 100).map { it.summary })
        // The library looks for one that is not excluded in a single step.
        val excluded = List(24_000) { LocalDate.of(1600, 2, 1).plusMonths(it.toLong()).minusDays(1).format(DateTimeFormatter.BASIC_ISO_DATE) + "T235800" }
        val empty = weekly(":16000101T090000", slow).replace("SUMMARY", "EXDATE:${excluded.joinToString(",")}\r\nSUMMARY")
        assertEquals(listOf("Dinner"), expand(ical(empty, other), Cal.WORK, from, to, seriesMs = 100).map { it.summary })
    }

    @Test
    fun excludedDatesAreLeftOut() {
        fun without(start: String, dates: String) = starts(weekly(start).replace("SUMMARY", "EXDATE$dates\r\nSUMMARY"))
        val toronto = ";TZID=America/Toronto:20260907T090000"
        assertEquals(listOf("MONDAY 22:00 Call"), without(toronto, ";TZID=America/Toronto:20261019T090000,20261026T090000"))
        assertEquals(listOf("MONDAY 21:00 Call"), without(toronto, ":20261102T140000Z\r\nEXDATE:20261102T130000Z"))
        assertEquals(listOf("MONDAY 00:00 Call"), without(";VALUE=DATE:20260907", ";VALUE=DATE:20261102"))
    }

    @Test(timeout = 20_000)
    fun exceptionRuleLeavesOutItsDates() {
        fun without(rule: String) = starts(weekly(":20260907T090000", "FREQ=DAILY").replace("SUMMARY", "EXRULE:$rule\r\nSUMMARY"))
        assertEquals(listOf("SATURDAY 09:00 Call", "SUNDAY 09:00 Call"), without("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR").take(2))
        assertEquals(emptyList<String>(), without("FREQ=DAILY"))
    }

    @Test
    fun feedThatAsksForTooMuchIsAnError() {
        val hourly = weekly(":20260907T090000", "FREQ=HOURLY;BYMINUTE=0,5,10,15,20")
        assertThrows(IOException::class.java) { starts(hourly, hourly, hourly, hourly) }
        assertThrows(IOException::class.java) { expand(ical(hourly), Cal.WORK, from, to, feedMs = 0) }
        // Time runs out while the lines are read, and in a time zone that a long series asks for every date.
        assertThrows(IOException::class.java) { expand(ical(), Cal.WORK, from, to, feedMs = 0) }
        val slow = eastern.replace("END:VT", eastern.substringAfter("Time\r\n").substringBefore("END:VT").repeat(199) + "END:VT")
        val long = weekly(";TZID=Eastern Standard Time:19000101T090000", "FREQ=HOURLY;COUNT=999999999")
        assertThrows(IOException::class.java) { expand(ical(slow, long), Cal.WORK, from, to, feedMs = 1_000, seriesMs = 60_000) }
        val unstarted = "BEGIN:VEVENT\r\nUID:u\r\nDTEND;TZID=Eastern Standard Time:20260914T090000\r\nEND:VEVENT\r\n"
        val rules = eastern.replace("END:STANDARD", "RRULE:FREQ=YEARLY;BYDAY=53MO\r\n".repeat(500) + "END:STANDARD")
        assertThrows(IOException::class.java) { expand(ical(rules, unstarted), Cal.WORK, from, to) }
    }

    /** The library makes over a hundred times as much of some lines of a few characters. */
    @Test(timeout = 60_000)
    fun feedThatWouldFillTheMemoryIsAnError() {
        fun read(line: String, version: String = "2.0") =
            expand(ical("BEGIN:VEVENT\r\n" + line.repeat(3_900_000 / line.length) + "END:VEVENT\r\n").replace("VERSION:2.0", "VERSION:$version"), Cal.WORK, from, to)
        for (line in listOf("A;:\n", "A;B:\r", "BEGIN:VCALENDAR\n", "RRULE:\r\n", "A" + ";B".repeat(1_000) + ":\n", "RRULE:BYDAY=" + ",".repeat(1_000) + "\n")) {
            assertThrows(line, IOException::class.java) { read(line) }
        }
        assertThrows(IOException::class.java) { read("RRULE:" + "#1".repeat(1_000) + "\n", "1.0") }
        for (line in listOf("RRULE:MP1 " + "1 ".repeat(2_000) + "MO ".repeat(2_000) + "#0", "RRULE" + ";A".repeat(2_000) + ":" + "#1".repeat(2_000))) {
            assertThrows(IOException::class.java) { expand(ical("BEGIN:VEVENT\r\n$line\r\nEND:VEVENT\r\n").replace("VERSION:2.0", "VERSION:1.0"), Cal.WORK, from, to) }
        }
        val rule = "BEGIN:STANDARD\r\nDTSTART:00010101T020000\r\nTZOFFSETFROM:+0900\r\nTZOFFSETTO:+0800\r\nRRULE:FREQ=YEARLY\r\nEND:STANDARD\r\n"
        val zone = "BEGIN:VTIMEZONE\r\nTZID:Z\r\n" + rule.repeat(500) + "END:VTIMEZONE\r\n"
        val event = "BEGIN:VEVENT\r\n" + "A:\r\n".repeat(200_000) + "END:VEVENT\r\n"
        assertEquals(0, expand(ical(event), Cal.WORK, from, to).size)
        assertThrows(IOException::class.java) { expand(ical(zone, event), Cal.WORK, from, to) }
        assertEquals(0, read("XML:<a xmlns=\"urn:a\"/>\r\n").size)
        val ordinary = "BEGIN:VALARM\r\nACTION:DISPLAY\r\nTRIGGER:-PT30M\r\nEND:VALARM\r\nEND:VEVENT\r\nBEGIN:VEVENT\r\nDTSTART:20250901T010000Z\r\nDTEND:20250901T020000Z\r\n" +
            "DTSTAMP:20260901T010203Z\r\nUID:040000008200E00074C5B7101A82E008@example.com\r\nSEQUENCE:0\r\nSTATUS:CONFIRMED\r\nSUMMARY:Standup, room 4\r\nTRANSP:OPAQUE\r\n" +
            "ATTENDEE;ROLE=REQ-PARTICIPANT;PARTSTAT=ACCEPTED;CN=Someone:mailto:someone@example.com\r\n"
        assertEquals(0, read(ordinary).size)
    }

    @Test(timeout = 20_000)
    fun ruleWithATimeThatCannotBeIsRefused() {
        val rules = listOf(
            "FREQ=DAILY;BYSECOND=3,-4", "FREQ=DAILY;BYMINUTE=-1,0", "FREQ=HOURLY;BYMINUTE=-5,5", "FREQ=WEEKLY;BYHOUR=-1,1;BYSETPOS=3",
            "FREQ=MONTHLY;BYHOUR=1000,3;BYSETPOS=5", "FREQ=DAILY;BYSECOND=0,60", "FREQ=WEEKLY;BYSECOND=59,60;BYSETPOS=0",
        )
        for (rule in rules) assertEquals(rule, listOf("MONDAY 09:00 Call"), starts(weekly(":20261026T090000", rule)))
    }

    @Test(timeout = 20_000)
    fun ruleWithANumberThatNoCalendarHasIsRefused() {
        val zeros = List(65_536) { 0 }.joinToString(",")
        val rules = listOf(
            "FREQ=YEARLY;BYMONTH=13", "FREQ=DAILY;BYMONTH=0,10,11", "FREQ=WEEKLY;BYDAY=MO,TU;BYSETPOS=1,2,367", "FREQ=WEEKLY;BYSETPOS=-366,400000000",
            "FREQ=DAILY;BYMINUTE=$zeros;BYSECOND=$zeros", "FREQ=DAILY;BYDAY=" + "9MO,".repeat(100) + "TU",
        )
        for (rule in rules) assertEquals(rule, listOf("MONDAY 09:00 Call"), starts(weekly(":20261026T090000", rule)))
    }

    @Test(timeout = 15_000)
    fun rulesAreRefusedInOnePass() {
        val rules = "RRULE:FREQ=DAILY;COUNT=1\r\n".repeat(20_000) + "RRULE:FREQ=DAILY;INTERVAL=20000\r\n".repeat(20_000)
        val event = timed("r", "20260914T090000", "20260914T100000", "Call").replace("SUMMARY", rules + "SUMMARY")
        assertEquals(listOf("Call"), expand(ical(event), Cal.WORK, from, to).map { it.summary })
    }

    @Test
    fun eventKeepsItsFirstRulesOnly() {
        fun event(before: Int) = weekly(":20260907T090000", List(before) { "FREQ=YEARLY" }.joinToString("\r\nRRULE:") + "\r\nRRULE:FREQ=WEEKLY")
        assertEquals(listOf("MONDAY 09:00 Call", "MONDAY 09:00 Call"), starts(event(4)))
        assertEquals(emptyList<String>(), starts(event(5)))
    }

    @Test
    fun oldCalendarFormHasALimitOnClockChanges() {
        val event = timed("v", "20260914T090000", "20260914T100000", "Call")
        fun old(changes: Int) = expand(
            ical("DAYLIGHT:TRUE;+09;20260405T020000;20261025T020000;S;D\r\n".repeat(changes), event).replace("VERSION:2.0", "VERSION:1.0"),
            Cal.WORK, from, to,
        )
        assertEquals(1, old(100).size)
        assertThrows(IOException::class.java) { old(101) }
    }

    /** The days of September 2026 on which the only event of a feed shows. */
    private fun days(event: String): List<Int> {
        val e = expand(ical(event), Cal.PERSONAL, from, to).single()
        return (1..30).filter { e.covers(LocalDate.of(2026, 9, it)) }
    }

    @Test
    fun eventShowsOnEveryDayItCovers() {
        assertEquals("over midnight", listOf(13, 14), days(timed("n", "20260913T220000", "20260914T020000", "Party")))
        assertEquals("up to midnight", listOf(13), days(timed("m", "20260913T220000", "20260914T000000", "Party")))
        assertEquals("three-day trip", listOf(12, 13, 14), days(allDay("t", "20260912", "20260915", "Trip")))
        assertEquals("whole years", (1..30).toList(), days(allDay("y", "02000101", "99990101", "Forever")))
    }

    @Test
    fun rowShowsTheTimeThatFallsOnItsDay() {
        fun labels(event: String) = expand(ical(event), Cal.PERSONAL, from, to).single().let { e -> (13..15).map { timeLabel(e, LocalDate.of(2026, 9, it)) } }
        assertEquals("10:00–11:30", labels(timed("a", "20260913T100000", "20260913T113000", "Lunch"))[0])
        assertEquals("over midnight", listOf("23:00", "–02:00"), labels(timed("n", "20260913T230000", "20260914T020000", "Party")).take(2))
        assertEquals("over two midnights", listOf("23:00", "終日", "–02:00"), labels(timed("l", "20260913T230000", "20260915T020000", "Flight")))
        assertEquals("up to midnight", "23:00", labels(timed("m", "20260913T230000", "20260914T000000", "Party"))[0])
        assertEquals("without a length", "09:00", labels(timed("z", "20260913T090000", "20260913T090000", "Reminder"))[0])
    }

    @Test
    fun eventWithoutALengthShowsOnItsDay() {
        assertEquals("at midnight", listOf(14), days(timed("z", "20260914T000000", "20260914T000000", "Reminder")))
        assertEquals("at noon", listOf(14), days(timed("z", "20260914T120000", "20260914T120000", "Reminder")))
    }
}
