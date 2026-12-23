package mirror.launcher

import android.util.Log
import biweekly.ICalDataType
import biweekly.ICalVersion
import biweekly.ICalendar
import biweekly.component.ICalComponent
import biweekly.component.VEvent
import biweekly.component.VTimezone
import biweekly.io.ICalTimeZone
import biweekly.io.ParseContext
import biweekly.io.scribe.component.ICalendarScribe
import biweekly.io.scribe.property.ExceptionRuleScribe
import biweekly.io.scribe.property.RawPropertyScribe
import biweekly.io.scribe.property.RecurrenceRuleScribe
import biweekly.io.text.ICalReader
import biweekly.parameter.ICalParameters
import biweekly.property.DateStart
import biweekly.property.Daylight
import biweekly.property.ExceptionDates
import biweekly.property.ExceptionRule
import biweekly.property.RecurrenceProperty
import biweekly.property.RecurrenceRule
import biweekly.util.Frequency
import biweekly.util.ICalDate
import biweekly.util.Recurrence
import biweekly.util.com.google.ical.compat.javautil.DateIterator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Date
import java.util.GregorianCalendar
import java.util.TimeZone

enum class Cal { PERSONAL, WORK }

data class Event(
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    val summary: String,
    val allDay: Boolean,
    val cal: Cal,
) {
    /** Whether it takes up part of [day]. The midnight it ends at is not part of it, unless it also starts there. */
    fun covers(day: LocalDate): Boolean {
        val first = start.toLocalDate()
        return day == first || day.isAfter(first) && !day.isAfter(end.minusNanos(1).toLocalDate())
    }
}

class FeedStatus(val cal: Cal, val configured: Boolean, val lastOk: ZonedDateTime?, val count: Int, val error: String?)

// What a feed may ask for. A series over its limits is cut off there; a feed over its own is an error.
private const val FEED_BYTES = 4_000_000
private const val PARSED_BYTES = 128_000_000L // by estimate, half of the heap that the manifest asks for
private const val RULES_MAX = 5 // of a kind in one event, which needs one; the library takes them all in one go
private const val INTERVAL_MAX = 10_000
private const val NUMBERS_MAX = 100 // of days in one rule; a month has 31, a week 7
private const val ZONE_RULES = 500 // in all its time zones together, which need two each
private const val ZONE_RULE_BYTES = 100_000L // one date for each year up to 2100
private const val OLD_CHANGES = 100 // DAYLIGHT lines of the older vCalendar form, one for each year
private const val SERIES_SKIPPED = 50_000 // steps before the window; a daily series takes 137 years
private const val SERIES_SHOWN = 2_000
private const val SERIES_MS = 5_000L
private const val FEED_SHOWN = 5_000
private const val FEED_MS = 60_000L
private const val TITLE_MAX = 200 // characters, more than any row holds

private val expanding = Mutex()

/**
 * Downloads one iCal feed and expands it into events between [from] and [to].
 * Recurring series are iterated; overridden occurrences (RECURRENCE-ID) replace
 * the generated ones; excluded dates (EXDATE, EXRULE) are left out.
 */
suspend fun fetchEvents(url: String, cal: Cal, from: ZonedDateTime, to: ZonedDateTime): List<Event> {
    val text = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            readBody(conn.inputStream, FEED_BYTES)
        } finally {
            conn.disconnect()
        }
    }
    // One at a time: a refresh does not stop the one before it, and two would not fit the heap.
    return withContext(Dispatchers.Default) { expanding.withLock { expand(text, cal, from, to) } }
}

internal fun expand(
    text: String, cal: Cal, from: ZonedDateTime, to: ZonedDateTime, feedMs: Long = FEED_MS, seriesMs: Long = SERIES_MS,
): List<Event> {
    val began = System.nanoTime()
    val checkTime = { if (System.nanoTime() - began > feedMs * 1_000_000) throw IOException("the calendar takes too long to expand") }
    // A 200 that is not a calendar (a captive portal, an interstitial) must not read as an empty feed.
    val ical = FeedReader(FeedText(text, checkTime)).use { it.readNext() } ?: throw IllegalStateException("no calendar in the response")
    val zone: ZoneId = from.zone
    val overrides = HashSet<String>()
    for (e in ical.events) {
        val rid = e.recurrenceId?.value ?: continue
        val uid = e.uid?.value ?: continue
        overrides.add(uid + "@" + rid.time)
    }
    val out = ArrayList<Event>()
    val fromDate = Date.from(from.toInstant())
    for (e in ical.events) {
        val startProp = e.dateStart ?: continue
        val startVal: ICalDate = startProp.value ?: continue
        val allDay = !startVal.hasTime()
        val summary = e.summary?.value?.trim().orEmpty().ifEmpty { "(untitled)" }.take(TITLE_MAX)
        val uid = e.uid?.value
        val duration: Duration = run {
            val endVal = e.dateEnd?.value
            when {
                endVal != null -> Duration.ofMillis(endVal.time - startVal.time)
                e.duration?.value != null -> Duration.ofMillis(e.duration.value.toMillis())
                allDay -> Duration.ofDays(1)
                else -> Duration.ZERO
            }
        }
        val isOverride = e.recurrenceId != null
        checkTime()
        // Skip ahead, keeping long events that started before the window.
        val first = Date(fromDate.time - duration.toMillis())
        for (d in dates(e, startVal, seriesZone(ical, startProp), first, Date.from(to.toInstant()), seriesMs)) {
            if (!isOverride && uid != null && overrides.contains(uid + "@" + d.time)) continue
            val start: ZonedDateTime
            val end: ZonedDateTime
            if (allDay) {
                // biweekly builds a date-only value at midnight in the default zone, and its
                // iterator keeps that basis; reading it as UTC put every all-day event a day
                // early east of Greenwich.
                val ld = ZonedDateTime.ofInstant(d.toInstant(), ZoneId.systemDefault()).toLocalDate()
                start = ld.atStartOfDay(zone)
                end = start.plusDays(maxOf(1, duration.toDays()))
            } else {
                start = ZonedDateTime.ofInstant(d.toInstant(), zone)
                end = start.plus(duration)
            }
            if (end.isBefore(from) || !start.isBefore(to)) continue
            if (out.size == FEED_SHOWN) throw IOException("too many events in the calendar")
            out.add(Event(start, end, summary, allDay, cal))
        }
    }
    return out.sortedWith(compareBy({ it.start.toInstant() }, { !it.allDay }, { it.summary }))
}

/**
 * The zone a series repeats in: its own, so that its weekday and hour hold there across a
 * clock change. biweekly reads a floating time, a date, and an unknown zone in the default one.
 */
private fun seriesZone(ical: ICalendar, start: DateStart): TimeZone =
    ical.timezoneInfo.getTimezone(start)?.timeZone
        ?: if (start.value.rawComponents?.isUtc == true) TimeZone.getTimeZone("UTC") else TimeZone.getDefault()

/**
 * The text of a feed. It runs [checkTime] at the end of every line, because the library compares some
 * lines with all the ones before, and it adds up about what the library makes of the text: twenty
 * times its size for ordinary events, and over a hundred times for lines of a few characters.
 */
private class FeedText(text: String, val checkTime: () -> Unit) : StringReader(text) {
    private var parsed = 0L
    private var last = 0

    override fun read(): Int = super.read().also {
        when (it) {
            '\r'.code, '\n'.code -> if (it == '\r'.code || last != '\r'.code) {
                checkTime()
                add(500)
            }
            ';'.code -> add(300)
            ','.code -> add(100)
        }
        last = it
    }

    /**
     * Adds a line with a rule. In the older form of a calendar, one line can hold many of them, each
     * gets a copy of the line's parameters, and the library pairs every number with every weekday.
     */
    fun addRule(rule: String, parameters: ICalParameters, context: ParseContext) =
        add(if (context.version == ICalVersion.V1_0) rule.length * (350L * (1 + parameters.size()) + 2 * rule.length) else 700)

    fun add(bytes: Long) {
        parsed += bytes
        if (parsed > PARSED_BYTES) throw IOException("the calendar takes too much memory")
    }
}

/**
 * Reads a feed without the rules that repeat every minute or second; such an event shows once.
 * The library steps through a rule date by date, and for a time zone it does so while it reads.
 */
private class FeedReader(private val text: FeedText) : ICalReader(text) {
    init {
        // Nothing here needs these lines. The library makes a document of 10 KB of each of the first kind, and a whole alarm of each of the others.
        for (name in listOf("XML", "AALARM", "DALARM", "MALARM", "PALARM")) registerScribe(RawPropertyScribe(name))
        // Nor does it need a calendar inside the calendar, which takes twice as much as its line counts for.
        registerScribe(object : ICalendarScribe() {
            override fun _newInstance(): ICalendar = super._newInstance().also { text.add(600) }
        })
        registerScribe(object : RecurrenceRuleScribe() {
            override fun _parseText(value: String, dataType: ICalDataType?, parameters: ICalParameters, context: ParseContext): RecurrenceRule {
                text.addRule(value, parameters, context)
                return super._parseText(value, dataType, parameters, context)
            }
        })
        registerScribe(object : ExceptionRuleScribe() {
            override fun _parseText(value: String, dataType: ICalDataType?, parameters: ICalParameters, context: ParseContext): ExceptionRule {
                text.addRule(value, parameters, context)
                return super._parseText(value, dataType, parameters, context)
            }
        })
    }

    override fun _readNext(): ICalendar? = super._readNext()?.also { ical ->
        for (e in ical.events) refuseRules(e, ::tooMuch)
        // The library builds a time zone from these only after this, and takes every event through all of them.
        if (ical.getProperties(Daylight::class.java).size > OLD_CHANGES) throw IOException("too many clock changes in the calendar")
        val zones = ical.removeComponents(VTimezone::class.java).associateBy { it.timezoneId?.value }
        val changes = zones.values.flatMap { it.standardTimes + it.daylightSavingsTime }
        // A single date takes the library through every rule of its zone, and nothing can stop it there.
        val rules = changes.sumOf { it.getProperties(RecurrenceRule::class.java).size }
        if (rules > ZONE_RULES) throw IOException("too many time zone rules in the calendar")
        text.add(rules * ZONE_RULE_BYTES)
        for (change in changes) {
            // Not meant for a clock change; one that excludes every date would keep the library looking for good.
            change.removeProperties(ExceptionRule::class.java)
            refuseRules(change) { tooMuch(it) || !onceAYear(it) }
        }
        // The library asks here for a zone that is no longer in the feed, without the slash
        // that a name may start with, and every zone it gets keeps a table of all its dates.
        val known = globalTimezoneIdResolver
        val built = zones.mapValues { lazy { FeedZone(it.value, text.checkTime) } }
        setGlobalTimezoneIdResolver { id -> (built[id] ?: built["/$id"])?.value ?: known.resolve(id) }
    }

    /** All rules come out and the good ones go back in, because the library takes a single one out by a search through all. */
    private fun refuseRules(component: ICalComponent, refused: (Recurrence) -> Boolean) {
        for (type in listOf(RecurrenceRule::class.java, ExceptionRule::class.java)) {
            val rules = component.removeProperties(type)
            val kept = rules.filterNot { refused(it.value) }.take(RULES_MAX)
            kept.forEach(component::addProperty)
            if (kept.size < rules.size) Log.w("Mirror", "calendar: rules that ask for too much are left out: ${rules.size - kept.size}")
        }
    }

    /**
     * Every minute or second, by the frequency or by the times listed. The library also counts through a
     * whole interval, and a number that no clock or calendar has can end the reading, take all the memory,
     * or keep it looking for good. So can second 60, which the standard allows for a leap second.
     */
    private fun tooMuch(r: Recurrence): Boolean {
        val days = r.byMonthDay + r.byYearDay + r.byWeekNo + r.bySetPos + r.byDay.map { it.num ?: 0 }
        val lists = listOf(r.byHour to 0..23, r.byMinute to 0..59, r.bySecond to 0..59, r.byMonth to 1..12, days to -366..366)
        return r.frequency == Frequency.SECONDLY || r.frequency == Frequency.MINUTELY || (r.interval ?: 1) > INTERVAL_MAX ||
            lists.any { (numbers, real) -> numbers.size > NUMBERS_MAX || numbers.any { it !in real } } ||
            maxOf(1, r.byMinute.size) * maxOf(1, r.bySecond.size) >= 60
    }

    /**
     * Whether a clock change comes once a year at most, as it should: on one day, or on one weekday that
     * is numbered or falls among the seven days or in the week listed. The library keeps every date.
     */
    private fun onceAYear(r: Recurrence): Boolean {
        val days = r.byMonthDay.size + r.byYearDay.size
        val weekday = r.byDay.firstOrNull()
        return r.frequency == Frequency.YEARLY &&
            listOf(r.byMonth, r.byWeekNo, r.byDay, r.byHour, r.byMinute, r.bySecond).all { it.size <= 1 } &&
            (r.byMonthDay.isEmpty() || r.byMonth.isNotEmpty()) &&
            if (weekday == null) days <= 1 && r.byWeekNo.isEmpty()
            else days <= 7 && ((weekday.num ?: 0) != 0 || days > 0 || r.byWeekNo.isNotEmpty() || r.bySetPos.size == 1)
    }
}

/**
 * A time zone as the feed defines it. [checkTime] runs for every date in it, while the library reads
 * the feed and while it repeats a series. The library compares the UTC hour of a date, on a twelve-hour
 * clock, with the local hour of a clock change, so the hours next to a change come out an hour off.
 */
private class FeedZone(zone: VTimezone, private val checkTime: () -> Unit) : ICalTimeZone(zone) {
    /** Summer time starts by the standard clock and ends by its own, so it is on while both say so. */
    override fun inDaylightTime(date: Date): Boolean {
        checkTime()
        return useDaylightTime() && summerAt(date.time + rawOffset) && summerAt(date.time + rawOffset + dstSavings)
    }

    /**
     * Whether a local clock that reads [wall], in milliseconds as if it were UTC, is ahead of standard
     * time. For each later date the library walks a rule from its start again, so a far year counts as 2100.
     */
    private fun summerAt(wall: Long): Boolean {
        val clock = Instant.ofEpochMilli(wall).atZone(ZoneOffset.UTC)
        val year = minOf(clock.year, 2100)
        val offset = getOffset(GregorianCalendar.AD, year, clock.monthValue - 1, clock.dayOfMonth, 1, clock.toLocalTime().toSecondOfDay() * 1000)
        return offset > rawOffset
    }
}

/** The dates of one event from [first] to [last]: its start, or its series without the excluded dates. */
private fun dates(e: VEvent, start: ICalDate, zone: TimeZone, first: Date, last: Date, maxMs: Long): List<Date> {
    val began = System.nanoTime()
    fun walk(dates: DateIterator, rules: List<RecurrenceProperty>): List<Date> {
        // The library jumps ahead in a plain rule. One with a count or a set position it
        // steps through from the start, so those steps are taken, and counted, here.
        if (first.after(start) && rules.all { it.value.count == null && it.value.bySetPos.isEmpty() }) dates.advanceTo(first)
        val shown = ArrayList<Date>()
        var skipped = 0
        while (shown.size < SERIES_SHOWN && dates.hasNext()) {
            val d = dates.next()
            if (d.after(last)) break
            if (!d.before(first)) shown.add(d) else skipped++
            if (skipped == SERIES_SKIPPED || System.nanoTime() - began > maxMs * 1_000_000) {
                Log.w("Mirror", "calendar: a series that takes too long is cut off")
                break
            }
        }
        return shown
    }
    // Left in the event, rules or dates that exclude every date would keep the library looking
    // for the next one for hours, or for good. The exception rules are walked on their own.
    val exceptions = e.removeProperties(ExceptionRule::class.java)
    val excluded = exceptions.flatMapTo(HashSet()) { walk(it.getDateIterator(start, zone), listOf(it)) }
    e.removeProperties(ExceptionDates::class.java).forEach { property -> property.values.mapTo(excluded) { Date(it.time) } }
    return walk(e.getDateIterator(zone), e.getProperties(RecurrenceRule::class.java)).filter { it !in excluded }
}
