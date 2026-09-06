package me.ritchot.mirror

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val MMDD: DateTimeFormatter = DateTimeFormatter.ofPattern("MM.dd")

/** Big-target config panel in two columns: steppers only, no keyboard on the glass. */
@Composable
fun ConfigScreen(
    cfg: ConfigValues,
    status: List<FeedStatus>,
    presence: PresenceState,
    phoneIp: String?,
    today: LocalDate,
    importResult: String?,
    p: Palette,
    onChange: (ConfigValues) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    // The shrunken clock owns the top-left corner in every view; the title sits beside it.
    Row(Modifier.offset(x = 344.dp, y = 76.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Label("設定", size = 44, color = p.hi, weight = FontWeight.Light, family = MPlusCode)
        Label("CONFIG · 設定は保存されます", size = 22, color = p.dim, spacing = 6f, modifier = Modifier.padding(bottom = 6.dp))
    }
    Row(Modifier.padding(start = 96.dp, top = 150.dp, end = 96.dp), horizontalArrangement = Arrangement.spacedBy(96.dp)) {
        Column(Modifier.width(816.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Section("WORK CALENDAR HIDDEN · 仕事カレンダー非表示", p)
            StepperRow("FROM", p,
                DAY_SHORT[cfg.hideFromDay - 1], { onChange(cfg.copy(hideFromDay = cycleDay(cfg.hideFromDay, -1))) }, { onChange(cfg.copy(hideFromDay = cycleDay(cfg.hideFromDay, 1))) },
                formatMinutes(cfg.hideFromMin), { onChange(cfg.copy(hideFromMin = cycleMin(cfg.hideFromMin, -30))) }, { onChange(cfg.copy(hideFromMin = cycleMin(cfg.hideFromMin, 30))) })
            StepperRow("UNTIL", p,
                DAY_SHORT[cfg.hideToDay - 1], { onChange(cfg.copy(hideToDay = cycleDay(cfg.hideToDay, -1))) }, { onChange(cfg.copy(hideToDay = cycleDay(cfg.hideToDay, 1))) },
                formatMinutes(cfg.hideToMin), { onChange(cfg.copy(hideToMin = cycleMin(cfg.hideToMin, -30))) }, { onChange(cfg.copy(hideToMin = cycleMin(cfg.hideToMin, 30))) })
            Section("HOLIDAY · 休暇 · WORK HIDDEN UNTIL", p)
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("UNTIL", size = 22, color = p.dim, spacing = 6f, modifier = Modifier.width(120.dp))
                StepButton("−", p) { onChange(cfg.copy(holidayUntil = stepHoliday(cfg.holidayUntil, today, -1))) }
                Label(holidayLabel(cfg.holidayUntil), size = 30, color = p.hi, spacing = 2f, modifier = Modifier.width(230.dp))
                StepButton("+", p) { onChange(cfg.copy(holidayUntil = stepHoliday(cfg.holidayUntil, today, 1))) }
                Button("+7", p) { onChange(cfg.copy(holidayUntil = stepHoliday(cfg.holidayUntil, today, 7))) }
                Button("OFF", p) { onChange(cfg.copy(holidayUntil = 0L)) }
            }
            Section("NIGHT RED · 夜間モード", p)
            StepperRow("FROM", p, null, {}, {},
                formatMinutes(cfg.nightStartMin), { onChange(cfg.copy(nightStartMin = cycleMin(cfg.nightStartMin, -15))) }, { onChange(cfg.copy(nightStartMin = cycleMin(cfg.nightStartMin, 15))) })
            StepperRow("UNTIL", p, null, {}, {},
                formatMinutes(cfg.nightEndMin), { onChange(cfg.copy(nightEndMin = cycleMin(cfg.nightEndMin, -15))) }, { onChange(cfg.copy(nightEndMin = cycleMin(cfg.nightEndMin, 15))) })
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Button("REFRESH · 更新", p, onRefresh)
                Button("BACK · 戻る", p, onBack)
                if (importResult != null) Label(importResult, size = 20, color = p.faint, spacing = 4f, modifier = Modifier.align(Alignment.CenterVertically))
            }
        }
        Column(Modifier.width(816.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Section("PRESENCE · 在宅", p)
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("USER", size = 22, color = p.fg, spacing = 6f, modifier = Modifier.width(180.dp))
                val seen = presence.lastSeen?.format(HHMM)
                Label(
                    when {
                        phoneIp == null -> "NOT SET"
                        presence.present -> "HOME" + (seen?.let { " · SEEN $it" } ?: " · WAITING")
                        else -> "AWAY" + (seen?.let { " · LAST SEEN $it" } ?: " · NEVER SEEN")
                    },
                    size = 22, color = p.dim, spacing = 3f,
                )
            }
            StepperRow("AWAY IN", p, null, {}, {},
                "${cfg.awayMinutes} MIN", { onChange(cfg.copy(awayMinutes = (cfg.awayMinutes - 1).coerceIn(1, 30))) }, { onChange(cfg.copy(awayMinutes = (cfg.awayMinutes + 1).coerceIn(1, 30))) })
            Section("DISPLAY · 画面 · MINUTES WITHOUT A TOUCH", p)
            StepperRow("DIM", p, null, {}, {},
                minutesLabel(cfg.dimMinutes), { onChange(cfg.copy(dimMinutes = (cfg.dimMinutes - 5).coerceIn(0, 180))) }, { onChange(cfg.copy(dimMinutes = (cfg.dimMinutes + 5).coerceIn(0, 180))) })
            StepperRow("SLEEP", p, null, {}, {},
                minutesLabel(cfg.sleepMinutes), { onChange(cfg.copy(sleepMinutes = (cfg.sleepMinutes - 5).coerceIn(0, 240))) }, { onChange(cfg.copy(sleepMinutes = (cfg.sleepMinutes + 5).coerceIn(0, 240))) })
            Section("FEEDS · カレンダー", p)
            for (cal in Cal.entries) {
                val st = status.firstOrNull { it.cal == cal }
                val text = when {
                    st == null || !st.configured -> "NOT SET"
                    st.error != null -> "ERROR · ${st.error}" + (st.lastOk?.let { " · LAST OK " + it.format(HHMM) } ?: "")
                    else -> "${st.count} EVENTS · OK " + (st.lastOk?.format(HHMM) ?: "")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(cal.name, size = 22, color = p.fg, spacing = 6f, modifier = Modifier.width(180.dp))
                    Label(text, size = 22, color = p.dim, spacing = 3f)
                }
            }
            Label("FEEDS AND PRESENCE ARE SET OVER ADB · SET_FEEDS BROADCAST", size = 18, color = p.faint, spacing = 5f)
        }
    }
}

private fun cycleDay(d: Int, by: Int): Int = ((d - 1 + by + 7) % 7) + 1
private fun cycleMin(m: Int, by: Int): Int = ((m + by) % 1440 + 1440) % 1440
private fun minutesLabel(m: Int): String = if (m == 0) "NEVER" else "$m MIN"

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
private fun Section(text: String, p: Palette) {
    Label(text, size = 20, color = p.faint, spacing = 6f, modifier = Modifier.padding(top = 2.dp))
}

// Pointer handlers capture a lambda once; these read the latest one on each tap.
@Composable
private fun StepButton(text: String, p: Palette, onTap: () -> Unit) {
    val current by rememberUpdatedState(onTap)
    Box(Modifier.size(64.dp).border(1.dp, p.rule).pointerInput(Unit) { detectTapGestures(onTap = { current() }) }, contentAlignment = Alignment.Center) {
        Label(text, size = 30, color = p.hi, weight = FontWeight.Light)
    }
}

@Composable
private fun Button(text: String, p: Palette, onTap: () -> Unit) {
    val current by rememberUpdatedState(onTap)
    Box(Modifier.height(64.dp).border(1.dp, p.box).padding(horizontal = 28.dp).pointerInput(Unit) { detectTapGestures(onTap = { current() }) }, contentAlignment = Alignment.Center) {
        Label(text, size = 22, color = p.hi, spacing = 6f)
    }
}

@Composable
private fun StepperRow(
    label: String, p: Palette,
    dayText: String?, onDayDown: () -> Unit, onDayUp: () -> Unit,
    timeText: String, onTimeDown: () -> Unit, onTimeUp: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label, size = 22, color = p.dim, spacing = 6f, modifier = Modifier.width(120.dp))
        if (dayText != null) {
            StepButton("−", p, onDayDown)
            Label(dayText, size = 30, color = p.hi, spacing = 4f, modifier = Modifier.width(96.dp))
            StepButton("+", p, onDayUp)
            Box(Modifier.width(24.dp))
        }
        StepButton("−", p, onTimeDown)
        Label(timeText, size = 30, color = p.hi, spacing = 2f, modifier = Modifier.width(130.dp))
        StepButton("+", p, onTimeUp)
    }
}
