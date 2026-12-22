package mirror.launcher

import biweekly.Biweekly
import biweekly.ICalendar
import biweekly.property.DateStart
import biweekly.util.ICalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date
import java.util.TimeZone

enum class Cal { PERSONAL, WORK }

data class Event(
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    val summary: String,
    val allDay: Boolean,
    val cal: Cal,
)

class FeedStatus(val cal: Cal, val configured: Boolean, val lastOk: ZonedDateTime?, val count: Int, val error: String?)

/**
 * Downloads one iCal feed and expands it into events between [from] and [to].
 * Recurring series are iterated; overridden occurrences (RECURRENCE-ID) replace
 * the generated ones; EXDATEs are honoured by the iterator.
 */
suspend fun fetchEvents(url: String, cal: Cal, from: ZonedDateTime, to: ZonedDateTime): List<Event> {
    val text = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            conn.inputStream.bufferedReader().readText()
        } finally {
            conn.disconnect()
        }
    }
    return withContext(Dispatchers.Default) { expand(text, cal, from, to) }
}

internal fun expand(text: String, cal: Cal, from: ZonedDateTime, to: ZonedDateTime): List<Event> {
    // A 200 that is not a calendar (a captive portal, an interstitial) must not read as an empty feed.
    val ical = Biweekly.parse(text).first() ?: throw IllegalStateException("no calendar in the response")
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
        val summary = e.summary?.value?.trim().orEmpty().ifEmpty { "(untitled)" }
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
        val iterator = e.getDateIterator(seriesZone(ical, startProp))
        // Skip ahead, keeping long events that started before the window.
        iterator.advanceTo(Date(fromDate.time - duration.toMillis()))
        var guard = 0
        while (iterator.hasNext() && guard++ < 2000) {
            val d = iterator.next()
            if (d.time > to.toInstant().toEpochMilli()) break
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
