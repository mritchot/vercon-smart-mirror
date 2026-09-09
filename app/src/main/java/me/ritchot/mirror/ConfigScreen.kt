package me.ritchot.mirror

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
private val YMD: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd")

// The panel shares the other views' rhythm: header at y=76, body from y=184, actions
// on the bottom line 56 px above the edge. Controls are 52 px like the mode chips.
private const val CONTROL = 52
private const val ROW_GAP = 12
private const val SECTION_GAP = 16
private const val LABEL_WIDTH = 150
private const val LABEL = 20
private const val VALUE = 24

/** Big-target config panel in two columns: steppers only, no keyboard on the glass. */
@Composable
fun ConfigScreen(
    cfg: ConfigValues,
    status: List<FeedStatus>,
    presence: PresenceState,
    phoneIp: String?,
    today: LocalDate,
    importResult: String?,
    soundResult: String?,
    grants: String,
    p: Palette,
    onChange: (ConfigValues) -> Unit,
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
        Row(Modifier.offset(y = 184.dp), horizontalArrangement = Arrangement.spacedBy(96.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ROW_GAP.dp)) {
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
                    Label(holidayLabel(cfg.holidayUntil), size = VALUE, color = p.hi, spacing = 2f, modifier = Modifier.width(190.dp))
                    StepButton("+", p) { onChange(cfg.copy(holidayUntil = stepHoliday(cfg.holidayUntil, today, 1))) }
                    Button("+7", p) { onChange(cfg.copy(holidayUntil = stepHoliday(cfg.holidayUntil, today, 7))) }
                    Button("OFF", p) { onChange(cfg.copy(holidayUntil = 0L)) }
                }
                Section("NIGHT RED · 夜間モード", p)
                StepperRow("FROM", p, null, {}, {},
                    formatMinutes(cfg.nightStartMin), { onChange(cfg.copy(nightStartMin = cycleMin(cfg.nightStartMin, -15))) }, { onChange(cfg.copy(nightStartMin = cycleMin(cfg.nightStartMin, 15))) })
                StepperRow("UNTIL", p, null, {}, {},
                    formatMinutes(cfg.nightEndMin), { onChange(cfg.copy(nightEndMin = cycleMin(cfg.nightEndMin, -15))) }, { onChange(cfg.copy(nightEndMin = cycleMin(cfg.nightEndMin, 15))) })
                Section("LAMP · 照明 · TRIPLE-TAP THE RIGHT SIDE", p)
                StepperRow("LEVEL", p, null, {}, {},
                    "${cfg.lampLevel}%", { onChange(cfg.copy(lampLevel = (cfg.lampLevel - 10).coerceIn(10, 100))) }, { onChange(cfg.copy(lampLevel = (cfg.lampLevel + 10).coerceIn(10, 100))) })
                StepperRow("WARMTH", p, null, {}, {},
                    warmthLabel(cfg.lampWarmth), { onChange(cfg.copy(lampWarmth = (cfg.lampWarmth - 10).coerceIn(0, 100))) }, { onChange(cfg.copy(lampWarmth = (cfg.lampWarmth + 10).coerceIn(0, 100))) })
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ROW_GAP.dp)) {
                Section("PRESENCE · 在宅", p, first = true)
                val seen = presence.lastSeen?.format(HHMM)
                InfoRow("USER", when {
                    phoneIp == null -> "NOT SET"
                    presence.present -> "HOME" + (seen?.let { " · SEEN $it" } ?: " · WAITING")
                    else -> "AWAY" + (seen?.let { " · LAST SEEN $it" } ?: " · NEVER SEEN")
                }, p)
                StepperRow("AWAY IN", p, null, {}, {},
                    "${cfg.awayMinutes} MIN", { onChange(cfg.copy(awayMinutes = (cfg.awayMinutes - 1).coerceIn(1, 30))) }, { onChange(cfg.copy(awayMinutes = (cfg.awayMinutes + 1).coerceIn(1, 30))) })
                Section("DISPLAY · 画面 · MINUTES WITHOUT A TOUCH", p)
                StepperRow("DIM", p, null, {}, {},
                    minutesLabel(cfg.dimMinutes), { onChange(cfg.copy(dimMinutes = (cfg.dimMinutes - 5).coerceIn(0, 180))) }, { onChange(cfg.copy(dimMinutes = (cfg.dimMinutes + 5).coerceIn(0, 180))) })
                StepperRow("SLEEP", p, null, {}, {},
                    minutesLabel(cfg.sleepMinutes), { onChange(cfg.copy(sleepMinutes = (cfg.sleepMinutes - 5).coerceIn(0, 240))) }, { onChange(cfg.copy(sleepMinutes = (cfg.sleepMinutes + 5).coerceIn(0, 240))) })
                InfoRow("GRANTS", grants, p)
                Section("SOUND · 音 · RING, CALL, AND MEDIA TOGETHER", p)
                StepperRow("VOLUME", p, null, {}, {},
                    if (cfg.volume == 0) "MUTE" else "${cfg.volume * 10}%", { onChange(cfg.copy(volume = (cfg.volume - 1).coerceIn(0, 10))) }, { onChange(cfg.copy(volume = (cfg.volume + 1).coerceIn(0, 10))) })
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("MIC", size = LABEL, color = p.dim, spacing = 6f, modifier = Modifier.width(LABEL_WIDTH.dp))
                    Toggle("ON", !cfg.micMuted, p) { onChange(cfg.copy(micMuted = false)) }
                    Toggle("OFF", cfg.micMuted, p) { onChange(cfg.copy(micMuted = true)) }
                    Box(Modifier.width(16.dp))
                    Button("TEST · 音声", p, onSoundTest)
                }
                if (soundResult != null) Label(soundResult, size = LABEL, color = p.dim, spacing = 3f, modifier = Modifier.padding(start = LABEL_WIDTH.dp))
                Section("FEEDS · カレンダー", p)
                for (cal in Cal.entries) {
                    val st = status.firstOrNull { it.cal == cal }
                    InfoRow(cal.name, when {
                        st == null || !st.configured -> "NOT SET"
                        st.error != null -> "ERROR · ${st.error}" + (st.lastOk?.let { " · LAST OK " + it.format(HHMM) } ?: "")
                        else -> "${st.count} EVENTS · OK " + (st.lastOk?.format(HHMM) ?: "")
                    }, p)
                }
                Label("FEEDS AND PRESENCE ARE SET OVER ADB · SET_FEEDS", size = 15, color = p.faint, spacing = 5f)
            }
        }
        Row(Modifier.align(Alignment.BottomStart).offset(y = (-56).dp), horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Action("REFRESH · 更新", p, onRefresh)
            if (importResult != null) Label(importResult, size = 20, color = p.faint, spacing = 4f)
            Action("INTERCOM · インターホン", p, onIntercom)
            Action("SETTINGS · 設定", p, onSettings)
        }
        Action("BACK · 戻る", p, onBack, Modifier.align(Alignment.BottomEnd).offset(y = (-56).dp))
    }
}

private fun cycleDay(d: Int, by: Int): Int = ((d - 1 + by + 7) % 7) + 1
private fun cycleMin(m: Int, by: Int): Int = ((m + by) % 1440 + 1440) % 1440
private fun minutesLabel(m: Int): String = if (m == 0) "NEVER" else "$m MIN"
private fun warmthLabel(w: Int): String = when (w) { 0 -> "WHITE"; 100 -> "WARM"; else -> "$w%" }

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
private fun InfoRow(label: String, text: String, p: Palette) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label, size = LABEL, color = p.fg, spacing = 6f, modifier = Modifier.width(LABEL_WIDTH.dp))
        Label(text, size = LABEL, color = p.dim, spacing = 3f)
    }
}

// Pointer handlers capture a lambda once; these read the latest one on each tap.
@Composable
private fun StepButton(text: String, p: Palette, onTap: () -> Unit) {
    val current by rememberUpdatedState(onTap)
    Box(Modifier.size(CONTROL.dp).border(1.dp, p.rule).pointerInput(Unit) { detectTapGestures(onTap = { current() }) }, contentAlignment = Alignment.Center) {
        Label(text, size = 26, color = p.hi, weight = FontWeight.Light)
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

/** A bottom-line action in the hint style the other views use. */
@Composable
private fun Action(text: String, p: Palette, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val current by rememberUpdatedState(onTap)
    Label(text, size = 20, color = p.faint, spacing = 6f, modifier = modifier.pointerInput(Unit) { detectTapGestures(onTap = { current() }) })
}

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
