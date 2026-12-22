package mirror.launcher

import android.content.Context
import android.os.PowerManager
import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.math.abs

enum class Mode { ALL, PERSONAL, WORK }

class CalendarState(val events: List<Event>, val status: List<FeedStatus>, val loadedAt: ZonedDateTime?)

private const val REFRESH_MS = 10L * 60_000L
private const val RETRY_MS = 2L * 60_000L
private const val RELAUNCH_AFTER_FAILURES = 4
private const val WINDOW_DAYS = 15L
/*
 * Both agenda views share one bottom line, BOTTOM_MARGIN above the panel's edge,
 * where the 14-day view's hint sits. Measured text boxes are about 1.3 times the
 * type size (a 20 px row is 26 px), which is what the row budgets below count.
 */
private const val BOTTOM_MARGIN = 56
private const val PANEL_HEIGHT = 1080

// Main screen: the column starts at y=508 and holds two section labels, the footer,
// and as many rows as fit above the bottom line.
private const val MAIN_TOP = 508
private const val MAIN_TITLE = 20
private const val MAIN_LABEL = 15
private const val MAIN_TIME_WIDTH = 136 // "09:00–10:00" at 16 px
private const val MAIN_ROW_GAP = 4
private const val MAIN_ROW_HEIGHT = 26
private const val MAIN_FIXED = 26 + 42 + 36 // TODAY label, TOMORROW label with its gap, footer
private val MAIN_ROW_BUDGET: Int =
    (PANEL_HEIGHT - BOTTOM_MARGIN - MAIN_TOP - MAIN_FIXED - 2 * MAIN_ROW_GAP) / (MAIN_ROW_HEIGHT + MAIN_ROW_GAP)

// 14-day view: two weekly pages, each a four-day and a three-day column from y=184.
private const val DAY_ROW_CAP = 14
private const val GRID_HEIGHT = PANEL_HEIGHT - BOTTOM_MARGIN - 26 - 14 - 184 // above the hint's box
private const val PAGE_DAYS = 7
private const val WEEK_TITLE = 19
private const val WEEK_LABEL = 15
private const val WEEK_ROW_GAP = 6
private const val WEEK_TIME_WIDTH = 126 // "09:00–10:00" at 15 px
private const val WEEK_DAY_GAP = 16

/**
 * The largest per-day row cap whose column still fits the panel. Heights are the
 * measured text boxes (about 1.3 times the type size), not the nominal sizes.
 */
private fun rowCapFor(counts: List<Int>): Int {
    val row = 25 + WEEK_ROW_GAP // a 19 px row's box plus the gap below it
    for (cap in DAY_ROW_CAP downTo 1) {
        var h = (counts.size - 1) * WEEK_DAY_GAP
        for (n in counts) {
            h += 20 + WEEK_ROW_GAP + (if (n == 0) 23 else minOf(n, cap) * row - WEEK_ROW_GAP) + (if (n > cap) WEEK_ROW_GAP + 18 else 0)
        }
        if (h <= GRID_HEIGHT) return cap
    }
    return 1
}

/** Fetches every configured feed on a timer; [refreshKey] forces a run. */
@Composable
fun rememberCalendar(context: Context, store: ConfigStore, refreshKey: Int, networkVersion: Int): State<CalendarState> {
    val state = remember { mutableStateOf(CalendarState(emptyList(), emptyList(), null)) }
    val feedsVersion by FeedsBus.version.collectAsState()
    LaunchedEffect(refreshKey, feedsVersion, networkVersion) {
        // A fresh process shows the last fetch from disk while the feeds load.
        if (state.value.loadedAt == null && state.value.events.isEmpty()) {
            val cached = withContext(Dispatchers.IO) { CalendarCache.load(context) }
            if (cached != null && state.value.loadedAt == null) {
                val status = Cal.entries.map { cal -> FeedStatus(cal, store.feedUrl(cal) != null, cached.savedAt, cached.events.count { it.cal == cal }, null) }
                state.value = CalendarState(cached.events, status, null)
                Log.i("Mirror", "calendar: ${cached.events.size} cached events shown, saved ${cached.savedAt.toLocalTime()}")
            }
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        var failures = 0
        while (isActive) {
            // A dark panel is dozing and has no network; fetching then only fails. The
            // list in memory stays, and the first pass after the display wakes refreshes it.
            while (!pm.isInteractive) delay(30_000)
            val now = ZonedDateTime.now()
            val from = now.toLocalDate().atStartOfDay(now.zone)
            val to = from.plusDays(WINDOW_DAYS)
            val events = ArrayList<Event>()
            val status = ArrayList<FeedStatus>()
            var anyFailed = false
            for (cal in Cal.entries) {
                val url = store.feedUrl(cal)
                if (url == null) {
                    status.add(FeedStatus(cal, false, null, 0, null))
                    continue
                }
                try {
                    val got = fetchEvents(url, cal, from, to)
                    events.addAll(got)
                    status.add(FeedStatus(cal, true, ZonedDateTime.now(), got.size, null))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // An Error too: a feed can run the heap out, and the library raises one on a date out of range.
                    anyFailed = true
                    Log.w("Mirror", "feed ${cal.name} failed: ${e.javaClass.simpleName}")
                    val previous = state.value.status.firstOrNull { it.cal == cal }
                    status.add(FeedStatus(cal, true, previous?.lastOk, previous?.count ?: 0, e.javaClass.simpleName))
                    events.addAll(state.value.events.filter { it.cal == cal })
                }
            }
            val sorted = events.sortedBy { it.start.toInstant() }
            state.value = CalendarState(sorted, status, ZonedDateTime.now())
            if (!anyFailed) withContext(Dispatchers.IO) { CalendarCache.save(context, sorted) }
            failures = if (anyFailed) failures + 1 else 0
            // A process can keep failing name resolution long after Wi-Fi returns;
            // a relaunch is the one cure seen to work, so take it after repeated
            // failures, and only with the mirror in front: a relaunch clears the
            // task, which would close a call screen or a pairing dialog. It also
            // lights the panel, so a dark one is left alone. Without a network it
            // would cure nothing and only put off the next one.
            if (failures >= RELAUNCH_AFTER_FAILURES && networksUp.isNotEmpty() && pm.isInteractive && !Foreground.shroud && Foreground.mirror && status.any { it.error == "UnknownHostException" }) {
                val nowMs = System.currentTimeMillis()
                if (relaunchDue(nowMs, store.lastRelaunch(), store.load())) {
                    Log.w("Mirror", "feeds unresolved $failures times, relaunching")
                    store.setLastRelaunch(nowMs)
                    CrashGuard.relaunch()
                }
            }
            delay(if (anyFailed) RETRY_MS else REFRESH_MS)
        }
    }
    return state
}

/**
 * A fresh process starts the dim and sleep times over, so the next relaunch waits an hour longer
 * than the panel needs to go dark. A clock that has been set back does not hold it up.
 */
internal fun relaunchDue(nowMs: Long, lastMs: Long, cfg: ConfigValues): Boolean =
    nowMs < lastMs || nowMs - lastMs >= (maxOf(cfg.dimMinutes, cfg.sleepMinutes) + 60) * 60_000L

fun List<Event>.inMode(mode: Mode): List<Event> = when (mode) {
    Mode.ALL -> this
    Mode.PERSONAL -> filter { it.cal == Cal.PERSONAL }
    Mode.WORK -> filter { it.cal == Cal.WORK }
}

/**
 * A horizontal swipe that never consumes pointer events, so taps on anything
 * underneath, the clock included, keep working. The threshold is set for a
 * finger on the glass, not the system's tiny touch slop.
 */
fun Modifier.swipeHorizontal(key: Any?, onSwipe: (direction: Int) -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var total = 0f
        drag(down.id) { change -> total += change.positionChange().x }
        if (total <= -SWIPE_PX) onSwipe(1) else if (total >= SWIPE_PX) onSwipe(-1)
    }
}

private const val SWIPE_PX = 140f

/** A tap, unless the finger went as far as a swipe. Compose's own tap detector also takes a drag that lifts on the same element. */
private fun Modifier.tapNotSwipe(key: Any?, onTap: () -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        val up = waitForUpOrCancellation() ?: return@awaitEachGesture
        up.consume()
        if (abs(up.position.x - down.position.x) < SWIPE_PX) onTap()
    }
}

/** Start and end on the event's own day. When it goes over midnight, the start on the first day and the end on the last. */
internal fun timeLabel(e: Event, day: LocalDate): String {
    val starts = e.start.toLocalDate() == day
    val ends = e.end.toLocalDate() == day && e.end.isAfter(e.start)
    return when {
        e.allDay || !starts && !ends -> "終日"
        else -> (if (starts) e.start.format(HHMM) else "") + (if (ends) "–" + e.end.format(HHMM) else "")
    }
}

private fun dayLabel(d: LocalDate): String =
    DAY_KANJI[d.dayOfWeek.value - 1] + " · " + DAY_SHORT[d.dayOfWeek.value - 1] + " " + d.format(MMDD)

@Composable
private fun Diamond(color: Color?, size: Int = 12, outline: Color? = null) {
    val base = Modifier.size(size.dp).rotate(45f)
    Box(
        when {
            color != null -> base.background(color)
            outline != null -> base.border(1.dp, outline)
            else -> base
        },
    )
}

@Composable
private fun EventRow(
    e: Event, day: LocalDate, p: Palette, next: Boolean, width: Int, titleSize: Int, timeWidth: Int, marker: Boolean,
    gap: Int = 20, calSize: Int = 16, diamond: Int = 12,
) {
    Row(Modifier.width(width.dp), horizontalArrangement = Arrangement.spacedBy(gap.dp), verticalAlignment = Alignment.CenterVertically) {
        if (marker) Diamond(if (next) p.hi else null, size = diamond)
        Label(timeLabel(e, day), size = titleSize - 4, color = p.dim, spacing = 2f, modifier = Modifier.width(timeWidth.dp))
        Box(Modifier.weight(1f)) {
            Label(e.summary, size = titleSize, color = if (next) p.hi else p.fg, spacing = 1f, ellipsis = true)
        }
        Label(e.cal.name, size = calSize, color = p.faint, spacing = 5f)
    }
}

@Composable
private fun SectionLabel(text: String, p: Palette, topGap: Int = 0, size: Int = 20) {
    Label(text, size = size, color = p.dim, spacing = 6f, modifier = Modifier.padding(top = topGap.dp, bottom = 6.dp))
}

/** Today's remaining events and tomorrow's, inside a fixed row budget. */
@Composable
fun AgendaShort(events: List<Event>, now: ZonedDateTime, p: Palette, modifier: Modifier, onTap: () -> Unit, onDay: (LocalDate) -> Unit) {
    val today = now.toLocalDate()
    val tomorrow = today.plusDays(1)
    val todayRows = events.filter { it.end.isAfter(now) && it.start.isBefore(tomorrow.atStartOfDay(now.zone)) }
    val tomorrowRows = events.filter { it.covers(tomorrow) }
    val total = todayRows.size + tomorrowRows.size
    val showToday = todayRows.take(MAIN_ROW_BUDGET)
    val showTomorrow = tomorrowRows.take(MAIN_ROW_BUDGET - showToday.size)
    val more = total - showToday.size - showTomorrow.size
    val next = todayRows.firstOrNull()

    Column(modifier.width(COLUMN.dp).tapNotSwipe(Unit) { onTap() },
        verticalArrangement = Arrangement.spacedBy(MAIN_ROW_GAP.dp)) {
        SectionLabel("今日 · TODAY", p, size = MAIN_LABEL)
        if (showToday.isEmpty()) Label("—", size = 18, color = p.faint, spacing = 2f, modifier = Modifier.padding(start = 24.dp))
        for (e in showToday) EventRow(e, today, p, e === next, COLUMN, MAIN_TITLE, MAIN_TIME_WIDTH, marker = true, gap = 16, calSize = 12, diamond = 9)
        SectionLabel("明日 · TOMORROW", p, topGap = 16, size = MAIN_LABEL)
        if (showTomorrow.isEmpty() && more == 0) Label("—", size = 18, color = p.faint, spacing = 2f, modifier = Modifier.padding(start = 24.dp))
        for (e in showTomorrow) EventRow(e, tomorrow, p, false, COLUMN, MAIN_TITLE, MAIN_TIME_WIDTH, marker = true, gap = 16, calSize = 12, diamond = 9)
        if (more > 0) {
            val overflowDay = if (todayRows.size > showToday.size) today else tomorrow
            Label("+$more MORE · TAP · 全部", size = MAIN_LABEL, color = p.faint, spacing = 5f,
                modifier = Modifier.padding(top = 16.dp, start = (9 + 16 + MAIN_TIME_WIDTH + 16).dp).tapNotSwipe(overflowDay) { onDay(overflowDay) })
        } else {
            Label("14日 · TAP FOR 14 DAYS", size = MAIN_LABEL, color = p.faint, spacing = 5f, modifier = Modifier.padding(top = 16.dp))
        }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, p: Palette, onTap: () -> Unit) {
    val current by rememberUpdatedState(onTap)
    Row(
        Modifier.height(52.dp).border(1.dp, if (on) p.box else p.rule).padding(horizontal = 22.dp)
            .pointerInput(Unit) { detectTapGestures(onTap = { current() }) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (on) Diamond(p.hi)
        Label(text, size = 22, color = if (on) p.hi else p.dim, spacing = 6f)
    }
}

/** Fourteen days from today as two pages of one week, four days left and three right. */
@Composable
fun AgendaFull(
    events: List<Event>,
    now: ZonedDateTime,
    p: Palette,
    mode: Mode,
    manual: Boolean,
    cfg: ConfigValues,
    page: Int,
    onPage: (Int) -> Unit,
    onMode: (Mode) -> Unit,
    onConfig: () -> Unit,
    onDay: (LocalDate) -> Unit,
) {
    val today = now.toLocalDate()
    // Grouping is by event list and day, not by the clock tick that recomposes this view.
    val (days, byDay) = remember(events, today) {
        val days = (0 until 2 * PAGE_DAYS).map { today.plusDays(it.toLong()) }
        days to days.associateWith { day -> events.filter { it.covers(day) } }
    }
    val boundary = nextScheduleBoundary(now, cfg)
    val hint = when {
        manual -> "MANUAL · AUTO RESUMES " + DAY_SHORT[boundary.dayOfWeek.value - 1] + " " + boundary.format(HHMM)
        holidayActive(now, cfg) -> "HOLIDAY · 休暇 · WORK HIDDEN UNTIL " + LocalDate.ofEpochDay(cfg.holidayUntil).format(MMDD)
        else -> "AUTO · WORK HIDDEN " + DAY_SHORT[cfg.hideFromDay - 1] + " " + formatMinutes(cfg.hideFromMin) + " – " + DAY_SHORT[cfg.hideToDay - 1] + " " + formatMinutes(cfg.hideToMin)
    }
    val shown = days.subList(page * PAGE_DAYS, page * PAGE_DAYS + PAGE_DAYS)
    val first = shown.first().format(MMDD)
    val last = shown.last().format(MMDD)

    Box(
        Modifier.fillMaxSize().padding(start = 96.dp, end = 96.dp)
            .swipeHorizontal(page) { dir -> val next = page + dir; if (next in 0..1) onPage(next) },
    ) {
        Row(Modifier.offset(x = 248.dp, y = 76.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom) {
            Label(today.format(YMD) + " " + DAY_SHORT[today.dayOfWeek.value - 1], size = 24, color = p.dim, spacing = 6f)
            Label((if (page == 0) "前半 · DAYS 1–7" else "後半 · DAYS 8–14") + " · $first – $last", size = 22, color = p.faint, spacing = 6f)
            Row(Modifier.padding(start = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                for (i in 0..1) {
                    Box(Modifier.size(28.dp).pointerInput(i) { detectTapGestures(onTap = { onPage(i) }) }, contentAlignment = Alignment.Center) {
                        if (i == page) Diamond(p.hi) else Diamond(null, outline = p.dim)
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.TopEnd).offset(y = 64.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (m in Mode.entries) Chip(m.name, mode == m, p) { onMode(m) }
            }
            Label(hint, size = 20, color = p.faint, spacing = 5f)
        }
        // Pages slide in the swipe direction, like the city carousel on the main screen.
        AnimatedContent(
            targetState = page,
            modifier = Modifier.offset(y = 184.dp),
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(420)) { w -> dir * w / 3 } + fadeIn(tween(320)))
                    .togetherWith(slideOutHorizontally(tween(320)) { w -> -dir * w / 3 } + fadeOut(tween(220)))
            },
            label = "weekPage",
        ) { shownPage ->
            val pageDays = days.subList(shownPage * PAGE_DAYS, shownPage * PAGE_DAYS + PAGE_DAYS)
            Row(horizontalArrangement = Arrangement.spacedBy(96.dp)) {
            for (part in listOf(pageDays.take(4), pageDays.drop(4))) {
                val cap = rowCapFor(part.map { byDay[it].orEmpty().size })
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WEEK_DAY_GAP.dp)) {
                    for (d in part) {
                        val rows = byDay[d].orEmpty()
                        Column(
                            Modifier.pointerInput(d) { detectTapGestures(onTap = { onDay(d) }) },
                            verticalArrangement = Arrangement.spacedBy(WEEK_ROW_GAP.dp),
                        ) {
                            Label(dayLabel(d), size = WEEK_LABEL, color = p.dim, spacing = 6f)
                            if (rows.isEmpty()) Label("—", size = 18, color = p.faint, spacing = 2f)
                            for (e in rows.take(cap)) EventRow(e, d, p, false, 816, WEEK_TITLE, WEEK_TIME_WIDTH, marker = false, gap = 16, calSize = 12)
                            if (rows.size > cap) Label("+${rows.size - cap}", size = 14, color = p.faint, spacing = 5f, modifier = Modifier.padding(start = (WEEK_TIME_WIDTH + 16).dp))
                        }
                    }
                }
            }
        }
        }
        Label("TAP A DAY · SWIPE FOR THE OTHER SEVEN DAYS · TAP CLOCK TO RETURN", size = 20, color = p.faint, spacing = 6f, modifier = Modifier.align(Alignment.BottomStart).offset(y = (-56).dp))
        Label("CONFIG · 設定", size = 20, color = p.faint, spacing = 6f,
            modifier = Modifier.align(Alignment.BottomEnd).offset(y = (-56).dp).pointerInput(Unit) { detectTapGestures(onTap = { onConfig() }) })
    }
}

/** Every event of one day, full width, in up to two columns. Swipe for the neighboring days, as far as events are loaded. */
@Composable
fun DayView(events: List<Event>, day: LocalDate, now: ZonedDateTime, p: Palette, onDay: (LocalDate) -> Unit) {
    val rows = events.filter { it.covers(day) }
    val today = now.toLocalDate()
    val relative = when (day) {
        today -> "今日 · TODAY"
        today.plusDays(1) -> "明日 · TOMORROW"
        else -> ""
    }
    val perColumn = GRID_HEIGHT / (25 + WEEK_ROW_GAP) // 19 px rows in the week view's rhythm
    Box(
        Modifier.fillMaxSize().padding(start = 96.dp, end = 96.dp)
            .swipeHorizontal(day to today) { dir ->
                val next = day.plusDays(dir.toLong())
                if (next in today..today.plusDays(WINDOW_DAYS - 1)) onDay(next)
            },
    ) {
        Row(Modifier.offset(x = 248.dp, y = 76.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom) {
            Label(dayLabel(day), size = 24, color = p.dim, spacing = 6f)
            Label(listOf(relative, "${rows.size} EVENTS").filter { it.isNotEmpty() }.joinToString(" · "), size = 22, color = p.faint, spacing = 6f)
        }
        Row(Modifier.offset(y = 184.dp), horizontalArrangement = Arrangement.spacedBy(96.dp)) {
            listOf(rows.take(perColumn), rows.drop(perColumn).take(perColumn)).forEachIndexed { i, part ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WEEK_ROW_GAP.dp)) {
                    if (i == 0 && rows.isEmpty()) Label("—", size = 18, color = p.faint, spacing = 2f)
                    for (e in part) EventRow(e, day, p, false, 816, WEEK_TITLE, WEEK_TIME_WIDTH, marker = false, gap = 16, calSize = 12)
                }
            }
        }
        if (rows.size > 2 * perColumn) {
            Label("+${rows.size - 2 * perColumn} NOT SHOWN", size = 20, color = p.faint, spacing = 5f, modifier = Modifier.align(Alignment.BottomEnd).offset(y = (-56).dp))
        }
        Label("SWIPE FOR THE NEXT DAY · 次の日 · TAP CLOCK TO RETURN", size = 20, color = p.faint, spacing = 6f, modifier = Modifier.align(Alignment.BottomStart).offset(y = (-56).dp))
    }
}
