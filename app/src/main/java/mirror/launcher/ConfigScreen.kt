package mirror.launcher

import androidx.compose.foundation.border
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.LocalDate


// The panel shares the other views' rhythm: header at y=76, body from y=184, actions
// on the bottom line 56 px above the edge. Controls are 52 px like the mode chips.
// Three columns: a wide one for the rows that carry a day and a time, two narrow.
private const val CONTROL = 52
private const val ROW_GAP = 10
private const val SECTION_GAP = 12
private const val COLUMN_GAP = 48
private const val WIDE = 704
private const val NARROW = 464
private const val LABEL_WIDTH = 150
private const val LABEL = 20
private const val VALUE = 24

/** Seconds before the mirror comes back after the intercom goes quiet; 0 is off. */
private val QUIET_LADDER = listOf(0, 15, 30, 45, 60, 90, 120, 180, 300)
/** Seconds a visited city stays before the main screen returns home; 0 stays. */
private val RETURN_LADDER = listOf(0, 15, 30, 60, 90, 120, 180, 300)

/** Big-target config panel: steppers and toggles only, no keyboard on the glass. */
@Composable
fun ConfigScreen(
    cfg: ConfigValues,
    status: List<FeedStatus>,
    presence: PresenceState,
    phoneIp: String?,
    today: LocalDate,
    importResult: String?,
    soundResult: String?,
    grants: List<String>,
    lightOn: Boolean,
    p: Palette,
    onChange: (ConfigValues) -> Unit,
    onLamp: (Boolean) -> Unit,
    onSoundTest: () -> Unit,
    onIntercom: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(start = 96.dp, end = 96.dp)) {
        Row(Modifier.offset(x = 248.dp, y = 76.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom) {
            Label(today.format(YMD) + " " + DAY_SHORT[today.dayOfWeek.value - 1], size = 24, color = p.dim, spacing = 6f)
            Label("設定 · CONFIG · CHANGES SAVE AS YOU GO", size = 22, color = p.faint, spacing = 6f)
        }
        Row(Modifier.offset(y = 184.dp), horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP.dp)) {
            // What the glass shows: the calendars and the main screen.
            Column(Modifier.width(WIDE.dp), verticalArrangement = Arrangement.spacedBy(ROW_GAP.dp)) {
                Section("WORK CALENDAR HIDDEN · 仕事カレンダー非表示", p, first = true)
                StepperRow("FROM", p,
                    DAY_SHORT[cfg.hideFromDay - 1], { onChange(cfg.copy(hideFromDay = cycleDay(cfg.hideFromDay, -1))) }, { onChange(cfg.copy(hideFromDay = cycleDay(cfg.hideFromDay, 1))) },
                    formatMinutes(cfg.hideFromMin), { onChange(cfg.copy(hideFromMin = cycleMin(cfg.hideFromMin, -30))) }, { onChange(cfg.copy(hideFromMin = cycleMin(cfg.hideFromMin, 30))) })
                StepperRow("UNTIL", p,
                    DAY_SHORT[cfg.hideToDay - 1], { onChange(cfg.copy(hideToDay = cycleDay(cfg.hideToDay, -1))) }, { onChange(cfg.copy(hideToDay = cycleDay(cfg.hideToDay, 1))) },
                    formatMinutes(cfg.hideToMin), { onChange(cfg.copy(hideToMin = cycleMin(cfg.hideToMin, -30))) }, { onChange(cfg.copy(hideToMin = cycleMin(cfg.hideToMin, 30))) })
                Section("HOLIDAY · 休暇 · WORK HIDDEN UNTIL", p)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("UNTIL", size = LABEL, color = p.dim, spacing = 6f, modifier = Modifier.width(LABEL_WIDTH.dp))
                    StepButton("−", p) { onChange(cfg.copy(holidayUntil = stepHoliday(cfg.holidayUntil, today, -1))) }
                    Label(holidayLabel(cfg.holidayUntil), size = VALUE, color = p.hi, spacing = 2f, modifier = Modifier.width(170.dp))
                    StepButton("+", p) { onChange(cfg.copy(holidayUntil = stepHoliday(cfg.holidayUntil, today, 1))) }
                    Button("+7", p) { onChange(cfg.copy(holidayUntil = stepHoliday(cfg.holidayUntil, today, 7))) }
                    Button("OFF", p) { onChange(cfg.copy(holidayUntil = 0L)) }
                }
                Section("MAIN SCREEN · メイン画面 · SWIPE FOR A CITY", p)
                // Home is always shown; the others can be dropped from the swipe.
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    for (city in CITIES.drop(1)) {
                        val on = city.name !in cfg.hiddenCities
                        Toggle(city.name, on, p) {
                            onChange(cfg.copy(hiddenCities = if (on) cfg.hiddenCities + city.name else cfg.hiddenCities - city.name))
                        }
                    }
                }
                StepperRow("HOME IN", p,
                    secondsLabel(cfg.cityReturnSec, "STAYS"), { onChange(cfg.copy(cityReturnSec = stepLadder(RETURN_LADDER, cfg.cityReturnSec, -1))) }, { onChange(cfg.copy(cityReturnSec = stepLadder(RETURN_LADDER, cfg.cityReturnSec, 1))) })
                OnOffRow("SECONDS", cfg.secondsOn, p) { onChange(cfg.copy(secondsOn = it)) }
                Section("FEEDS · カレンダー", p)
                for (cal in Cal.entries) {
                    val st = status.firstOrNull { it.cal == cal }
                    InfoRow(cal.name, when {
                        st == null || !st.configured -> "NOT SET"
                        st.error != null -> "ERROR · ${st.error}" + (st.lastOk?.let { " · LAST OK " + it.format(HHMM) } ?: "")
                        else -> "${st.count} EVENTS · OK " + (st.lastOk?.format(HHMM) ?: "")
                    }, p)
                }
                Note("FEEDS AND PRESENCE ARE SET OVER ADB · SET_FEEDS", p)
                Section("SYSTEM · システム", p)
                grants.forEachIndexed { i, text -> InfoRow(if (i == 0) "GRANTS" else "", text, p) }
                Note("A 1.5 S HOLD HIDES THE CALENDAR · CORNERS UNLOCK", p)
                Note("13 QUICK TAPS ON THE CLOCK OPEN ANDROID SETTINGS", p)
            }
            // The panel itself: colour, power, brightness, sound.
            Column(Modifier.width(NARROW.dp), verticalArrangement = Arrangement.spacedBy(ROW_GAP.dp)) {
                Section("NIGHT RED · 夜間モード", p, first = true)
                StepperRow("FROM", p,
                    formatMinutes(cfg.nightStartMin), { onChange(cfg.copy(nightStartMin = cycleMin(cfg.nightStartMin, -15))) }, { onChange(cfg.copy(nightStartMin = cycleMin(cfg.nightStartMin, 15))) })
                StepperRow("UNTIL", p,
                    formatMinutes(cfg.nightEndMin), { onChange(cfg.copy(nightEndMin = cycleMin(cfg.nightEndMin, -15))) }, { onChange(cfg.copy(nightEndMin = cycleMin(cfg.nightEndMin, 15))) })
                StepperRow("PANEL", p,
                    "${cfg.nightLevel}%", { onChange(cfg.copy(nightLevel = stepPercent(cfg.nightLevel, false))) }, { onChange(cfg.copy(nightLevel = stepPercent(cfg.nightLevel, true))) })
                Section("DISPLAY · 画面 · IDLE MINUTES", p)
                StepperRow("DIM", p,
                    minutesLabel(cfg.dimMinutes), { onChange(cfg.copy(dimMinutes = (cfg.dimMinutes - 5).coerceIn(0, 180))) }, { onChange(cfg.copy(dimMinutes = (cfg.dimMinutes + 5).coerceIn(0, 180))) })
                StepperRow("SLEEP", p,
                    minutesLabel(cfg.sleepMinutes), { onChange(cfg.copy(sleepMinutes = (cfg.sleepMinutes - 5).coerceIn(0, 240))) }, { onChange(cfg.copy(sleepMinutes = (cfg.sleepMinutes + 5).coerceIn(0, 240))) })
                Section("DIMMED TO · 減光", p)
                StepperRow("DAY", p,
                    "${cfg.dimDay}%", { onChange(cfg.copy(dimDay = stepPercent(cfg.dimDay, false))) }, { onChange(cfg.copy(dimDay = stepPercent(cfg.dimDay, true))) })
                StepperRow("NIGHT", p,
                    "${cfg.dimNight}%", { onChange(cfg.copy(dimNight = stepPercent(cfg.dimNight, false))) }, { onChange(cfg.copy(dimNight = stepPercent(cfg.dimNight, true))) })
                Section("SOUND · 音 · RING, CALL, MEDIA", p)
                StepperRow("VOLUME", p,
                    if (cfg.volume == 0) "MUTE" else "${cfg.volume * 10}%", { onChange(cfg.copy(volume = (cfg.volume - 1).coerceIn(0, 10))) }, { onChange(cfg.copy(volume = (cfg.volume + 1).coerceIn(0, 10))) })
                OnOffRow("MIC", !cfg.micMuted, p) { onChange(cfg.copy(micMuted = !it)) }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button("TEST · 音声", p, onSoundTest)
                    if (soundResult != null) Label(soundResult, size = 15, color = p.dim, spacing = 2f)
                }
            }
            // People and things around the mirror: presence, other apps, the lamp.
            Column(Modifier.width(NARROW.dp), verticalArrangement = Arrangement.spacedBy(ROW_GAP.dp)) {
                Section("PRESENCE · 在宅 · GUEST LOCK", p, first = true)
                val seen = presence.lastSeen?.format(HHMM)
                InfoRow("USER", when {
                    phoneIp == null -> "NOT SET"
                    !cfg.presenceOn -> "OFF"
                    presence.present -> "HOME" + (seen?.let { " · SEEN $it" } ?: " · WAITING")
                    else -> "AWAY" + (seen?.let { " · SEEN $it" } ?: " · NEVER SEEN")
                }, p)
                OnOffRow("PRESENCE", cfg.presenceOn, p) { onChange(cfg.copy(presenceOn = it)) }
                StepperRow("AWAY IN", p,
                    "${cfg.awayMinutes} MIN", { onChange(cfg.copy(awayMinutes = (cfg.awayMinutes - 1).coerceIn(1, 30))) }, { onChange(cfg.copy(awayMinutes = (cfg.awayMinutes + 1).coerceIn(1, 30))) })
                LockRow(cfg, p, onChange)
                Section("BACK TO THE MIRROR · 戻る", p)
                if (Intercom.configured) StepperRow("INTERCOM", p,
                    secondsLabel(cfg.intercomQuietSec, "OFF"), { onChange(cfg.copy(intercomQuietSec = stepLadder(QUIET_LADDER, cfg.intercomQuietSec, -1))) }, { onChange(cfg.copy(intercomQuietSec = stepLadder(QUIET_LADDER, cfg.intercomQuietSec, 1))) })
                StepperRow("SETTINGS", p,
                    minutesLabel(cfg.settingsReturnMin), { onChange(cfg.copy(settingsReturnMin = (cfg.settingsReturnMin - 1).coerceIn(0, 10))) }, { onChange(cfg.copy(settingsReturnMin = (cfg.settingsReturnMin + 1).coerceIn(0, 10))) })
                StepperRow("TOP EDGE", p,
                    secondsLabel(cfg.hotSpotHoldSec, "OFF"), { onChange(cfg.copy(hotSpotHoldSec = (cfg.hotSpotHoldSec - 1).coerceIn(0, 10))) }, { onChange(cfg.copy(hotSpotHoldSec = (cfg.hotSpotHoldSec + 1).coerceIn(0, 10))) })
                Section("LAMP · 照明 · TRIPLE-TAP RIGHT", p)
                OnOffRow("LAMP", lightOn, p, onLamp)
                StepperRow("LEVEL", p,
                    "${cfg.lampLevel}%", { onChange(cfg.copy(lampLevel = (cfg.lampLevel - 10).coerceIn(10, 100))) }, { onChange(cfg.copy(lampLevel = (cfg.lampLevel + 10).coerceIn(10, 100))) })
                StepperRow("WARMTH", p,
                    warmthLabel(cfg.lampWarmth), { onChange(cfg.copy(lampWarmth = (cfg.lampWarmth - 10).coerceIn(0, 100))) }, { onChange(cfg.copy(lampWarmth = (cfg.lampWarmth + 10).coerceIn(0, 100))) })
                OnOffRow("TAP", cfg.lampTap, p) { onChange(cfg.copy(lampTap = it)) }
            }
        }
        Row(Modifier.align(Alignment.BottomStart).offset(y = (-56).dp), horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Action("REFRESH · 更新", p, onRefresh)
            if (importResult != null) Label(importResult, size = 20, color = p.faint, spacing = 4f)
            if (Intercom.configured) Action("INTERCOM · インターホン", p, onIntercom)
            Action("SETTINGS · 設定", p, onSettings)
        }
        Action("BACK · 戻る", p, onBack, Modifier.align(Alignment.BottomEnd).offset(y = (-56).dp))
    }
}

private fun cycleDay(d: Int, by: Int): Int = ((d - 1 + by + 7) % 7) + 1
private fun cycleMin(m: Int, by: Int): Int = ((m + by) % 1440 + 1440) % 1440
private fun minutesLabel(m: Int): String = if (m == 0) "NEVER" else "$m MIN"
private fun warmthLabel(w: Int): String = when (w) { 0 -> "WHITE"; 100 -> "WARM"; else -> "$w%" }

private fun secondsLabel(s: Int, zero: String): String = when {
    s == 0 -> zero
    s >= 120 && s % 60 == 0 -> "${s / 60} MIN"
    else -> "$s S"
}

/** Moves to the neighbouring rung of [ladder]; a value off the ladder snaps to the rung above it. */
private fun stepLadder(ladder: List<Int>, value: Int, by: Int): Int {
    val at = ladder.indexOfFirst { it >= value }.let { if (it < 0) ladder.lastIndex else it }
    return ladder[(at + by).coerceIn(0, ladder.lastIndex)]
}

/** Brightness steps: single points below ten percent, where a dim panel changes most, fives above. */
private fun stepPercent(v: Int, up: Boolean): Int =
    (if (up) (if (v < 10) v + 1 else v + 5) else (if (v <= 10) v - 1 else v - 5)).coerceIn(1, 100)

/** Steps the holiday end by days; off becomes tomorrow, and stepping to today or earlier turns it off. */
private fun stepHoliday(current: Long, today: LocalDate, days: Int): Long {
    val base = if (current > 0L) LocalDate.ofEpochDay(current) else today
    val next = base.plusDays(days.toLong())
    return if (next.isAfter(today)) next.toEpochDay() else 0L
}

private fun holidayLabel(until: Long): String {
    if (until <= 0L) return "OFF"
    val d = LocalDate.ofEpochDay(until)
    return d.format(MMDD) + " " + DAY_SHORT[d.dayOfWeek.value - 1]
}

@Composable
private fun Section(text: String, p: Palette, first: Boolean = false) {
    Label(text, size = 15, color = p.dim, spacing = 6f, modifier = Modifier.padding(top = if (first) 0.dp else SECTION_GAP.dp))
}

@Composable
private fun Note(text: String, p: Palette) {
    Label(text, size = 15, color = p.faint, spacing = 5f)
}

@Composable
private fun InfoRow(label: String, text: String, p: Palette) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label, size = LABEL, color = p.fg, spacing = 6f, modifier = Modifier.width(LABEL_WIDTH.dp))
        Label(text, size = LABEL, color = p.dim, spacing = 3f, ellipsis = true)
    }
}

// Pointer handlers capture a lambda once; these read the latest one on each tap.
@Composable
private fun StepButton(text: String, p: Palette, onTap: () -> Unit) {
    val current by rememberUpdatedState(onTap)
    Box(Modifier.size(CONTROL.dp).border(1.dp, p.rule).pointerInput(Unit) { detectTapGestures(onTap = { current() }) }, contentAlignment = Alignment.Center) {
        Label(text, size = if (text.length == 1) 26 else 15, color = p.hi, weight = FontWeight.Light)
    }
}

@Composable
private fun Button(text: String, p: Palette, onTap: () -> Unit) {
    val current by rememberUpdatedState(onTap)
    Box(Modifier.height(CONTROL.dp).border(1.dp, p.box).padding(horizontal = 22.dp).pointerInput(Unit) { detectTapGestures(onTap = { current() }) }, contentAlignment = Alignment.Center) {
        Label(text, size = LABEL, color = p.hi, spacing = 6f)
    }
}

@Composable
private fun Toggle(text: String, on: Boolean, p: Palette, onTap: () -> Unit) {
    val current by rememberUpdatedState(onTap)
    Box(Modifier.height(CONTROL.dp).border(1.dp, if (on) p.box else p.rule).padding(horizontal = 22.dp).pointerInput(Unit) { detectTapGestures(onTap = { current() }) }, contentAlignment = Alignment.Center) {
        Label(text, size = LABEL, color = if (on) p.hi else p.dim, spacing = 6f)
    }
}

/** A labelled ON and OFF pair; the lit one is the current state. */
@Composable
private fun OnOffRow(label: String, on: Boolean, p: Palette, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label, size = LABEL, color = p.dim, spacing = 6f, modifier = Modifier.width(LABEL_WIDTH.dp))
        Toggle("ON", on, p) { onChange(true) }
        Toggle("OFF", !on, p) { onChange(false) }
    }
}

/**
 * The guest lock. SET takes a new corner pattern, tapped twice over; the pause that starts an
 * unlock over gives up here. A lock whose pattern is forgotten ends only with the app's data.
 */
@Composable
private fun LockRow(cfg: ConfigValues, p: Palette, onChange: (ConfigValues) -> Unit) {
    var entered by remember { mutableStateOf<List<Corner>?>(null) }
    LaunchedEffect(entered) {
        if (entered != null) {
            delay(PATTERN_GAP_MS)
            entered = null
        }
    }
    val taps = entered
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (taps == null) {
            OnOffRow("LOCK", cfg.guestLock, p) { onChange(cfg.copy(guestLock = it)) }
            StepButton("SET", p) { entered = emptyList() }
        } else {
            val step = (if (taps.size < UNLOCK_TAPS) "NEW " else "AGAIN ") + "${taps.size % UNLOCK_TAPS}/$UNLOCK_TAPS"
            Label(step, size = LABEL, color = p.dim, spacing = 3f, modifier = Modifier.width(LABEL_WIDTH.dp))
            for ((mark, corner) in listOf("┌" to Corner.TL, "┐" to Corner.TR, "└" to Corner.BL, "┘" to Corner.BR)) {
                StepButton(mark, p) { entered = enterCorner(entered.orEmpty(), corner) { onChange(cfg.copy(corners = it)) } }
            }
        }
    }
}

/** A bottom-line action in the hint style the other views use. */
@Composable
private fun Action(text: String, p: Palette, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val current by rememberUpdatedState(onTap)
    Label(text, size = 20, color = p.faint, spacing = 6f, modifier = modifier.pointerInput(Unit) { detectTapGestures(onTap = { current() }) })
}

/** A stepper over one value; the day-and-time form below is for the weekly window. */
@Composable
private fun StepperRow(label: String, p: Palette, valueText: String, onDown: () -> Unit, onUp: () -> Unit) =
    StepperRow(label, p, null, {}, {}, valueText, onDown, onUp)

@Composable
private fun StepperRow(
    label: String, p: Palette,
    dayText: String?, onDayDown: () -> Unit, onDayUp: () -> Unit,
    timeText: String, onTimeDown: () -> Unit, onTimeUp: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label, size = LABEL, color = p.dim, spacing = 6f, modifier = Modifier.width(LABEL_WIDTH.dp))
        if (dayText != null) {
            StepButton("−", p, onDayDown)
            Label(dayText, size = VALUE, color = p.hi, spacing = 4f, modifier = Modifier.width(84.dp))
            StepButton("+", p, onDayUp)
            Box(Modifier.width(16.dp))
        }
        StepButton("−", p, onTimeDown)
        Label(timeText, size = VALUE, color = p.hi, spacing = 2f, modifier = Modifier.width(116.dp))
        StepButton("+", p, onTimeUp)
    }
}
