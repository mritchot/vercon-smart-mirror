package me.ritchot.mirror

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private const val MAINTENANCE_TAPS = 13
private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val YMD: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd")
private val SS: DateTimeFormatter = DateTimeFormatter.ofPattern("ss")

private enum class View { MAIN, AGENDA, DAY, CONFIG }

@Composable
fun MirrorScreen() {
    val context = LocalContext.current
    val store = remember { ConfigStore(context) }
    var cfg by remember { mutableStateOf(store.load()) }
    val now by rememberNow()
    var refreshKey by remember { mutableIntStateOf(0) }
    val networkVersion by rememberNetworkVersion()
    val weather by rememberWeather(networkVersion)
    val calendar by rememberCalendar(store, refreshKey, networkVersion)

    val feedsVersion by FeedsBus.version.collectAsState()
    val phoneIp = remember(feedsVersion) { store.phoneIp() }
    val presence by rememberPresence(phoneIp, cfg.awayMinutes)

    var view by remember { mutableStateOf(View.MAIN) }
    var manualIdle by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf<String?>(null) }
    val autoIdle = presence.configured && !presence.present
    val idle = manualIdle || autoIdle
    var manualMode by remember { mutableStateOf<Mode?>(null) }
    var manualUntil by remember { mutableStateOf<ZonedDateTime?>(null) }
    var importResult by remember { mutableStateOf<String?>(null) }
    var agendaPage by remember { mutableIntStateOf(0) }
    var dayShown by remember { mutableStateOf(now.toLocalDate()) }
    var dayFrom by remember { mutableStateOf(View.AGENDA) }
    var cityIndex by remember { mutableIntStateOf(0) }
    var slideDir by remember { mutableIntStateOf(1) }
    // A visited city falls back to home after a while, and idle always shows home.
    LaunchedEffect(cityIndex) {
        if (cityIndex != 0) {
            delay(90_000L)
            slideDir = -1
            cityIndex = 0
        }
    }
    LaunchedEffect(idle) { if (idle) { slideDir = -1; cityIndex = 0 } }
    // City blocks slide in the swipe direction; the seconds tick underneath without re-animating.
    val citySlide: AnimatedContentTransitionScope<Int>.() -> ContentTransform = {
        (slideInHorizontally(tween(420)) { w -> slideDir * w / 3 } + fadeIn(tween(320)))
            .togetherWith(slideOutHorizontally(tween(320)) { w -> -slideDir * w / 3 } + fadeOut(tween(220)))
    }

    val night = isNight(now, cfg)
    val p = if (night) NightPalette else DayPalette
    val greeting = greetingFor(now, cfg)
    val manualActive = manualMode != null && manualUntil?.isAfter(now) == true
    val mode = if (manualActive) manualMode!! else if (workHidden(now, cfg)) Mode.PERSONAL else Mode.ALL
    val events = calendar.events.inMode(mode)
    // Into idle: always. Out of idle: only while the phone answers on the Wi-Fi.
    // Reads state at call time: pointer handlers capture this lambda once.
    val toggleIdle: () -> Unit = {
        val idleNow = manualIdle || (presence.configured && !presence.present)
        if (!idleNow) {
            manualIdle = true
            view = View.MAIN
        } else if (presence.present || !presence.configured) {
            manualIdle = false
        } else {
            flash = "USER NOT DETECTED · ユーザー未検出"
        }
    }
    val currentToggle by rememberUpdatedState(toggleIdle)
    LaunchedEffect(flash) {
        if (flash != null) {
            delay(3000L)
            flash = null
        }
    }

    NightBrightness(night)

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onLongPress = { currentToggle() }) },
    ) {
        MainBlocks(visible = view == View.MAIN, modifier = if (idle) Modifier else Modifier.swipeHorizontal(cityIndex) { dir ->
            slideDir = dir
            cityIndex = (cityIndex + dir + CITIES.size) % CITIES.size
        }) {
            Rule(p, top = 300)
            Rule(p, top = 472)
            AnimatedContent(targetState = cityIndex, transitionSpec = citySlide, label = "cityBlocks") { idx ->
                val c = CITIES[idx]
                val t = now.withZoneSameInstant(c.zone)
                Box(Modifier.fillMaxSize()) {
                    Row(Modifier.offset(96.dp, 216.dp)) {
                        Label(t.format(YMD), size = 44, weight = FontWeight.Light, color = p.fg, spacing = 2f, modifier = Modifier.alignByBaseline())
                        Spacer(Modifier.width(24.dp))
                        Label(DAY_SHORT[t.dayOfWeek.value - 1], size = 22, color = p.dim, spacing = 7f, modifier = Modifier.alignByBaseline())
                        if (idx != 0) {
                            Spacer(Modifier.width(24.dp))
                            Label("· ${c.kana} · ${offsetLabel(t, now)}", size = 22, color = p.dim, spacing = 5f, modifier = Modifier.alignByBaseline())
                        }
                    }
                    weather[c.name]?.let { w ->
                        Row(Modifier.offset(96.dp, 336.dp), verticalAlignment = Alignment.CenterVertically) {
                            Label("${w.temp}°", size = 96, weight = FontWeight.Light, color = p.hi, spacing = -2f)
                            Spacer(Modifier.width(32.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Label("${w.cond} ${w.kana}", size = 26, color = p.fg, spacing = 5f)
                                Label("H ${w.hi}° / L ${w.lo}° · ${c.name}", size = 22, color = p.dim, spacing = 5f)
                            }
                        }
                    }
                }
            }
            if (idle) {
                val hint = flash ?: if (autoIdle) "留守 · USER AWAY" else "IDLE · 長押しで戻る · LONG-PRESS TO RETURN"
                Label(hint, size = 20, color = p.faint, spacing = 6f,
                    modifier = Modifier.align(Alignment.BottomStart).offset(96.dp, (-56).dp))
            }
        }

        MainBlocks(visible = view == View.MAIN && !idle) {
            AgendaShort(events, now, p, Modifier.offset(96.dp, 508.dp), onTap = { agendaPage = 0; view = View.AGENDA }, onLongPress = { currentToggle() },
                onDay = { d -> dayShown = d; dayFrom = View.MAIN; view = View.DAY })
            VerticalGreeting(greeting, night, p, Modifier.offset(800.dp, 72.dp))
        }

        AnimatedVisibility(
            visible = view == View.AGENDA,
            enter = fadeIn(tween(450, delayMillis = 120)) + slideInVertically(tween(450, delayMillis = 120)) { 24 },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { 24 },
        ) {
            Box(Modifier.fillMaxSize()) {
                AgendaFull(
                    events, now, p, mode, manualActive, cfg, agendaPage,
                    onPage = { agendaPage = it },
                    onMode = { m -> manualMode = m; manualUntil = nextScheduleBoundary(now, cfg) },
                    onConfig = { view = View.CONFIG },
                    onDay = { d -> dayShown = d; dayFrom = View.AGENDA; view = View.DAY },
                )
            }
        }

        AnimatedVisibility(
            visible = view == View.DAY,
            enter = fadeIn(tween(350, delayMillis = 80)) + slideInVertically(tween(350, delayMillis = 80)) { 24 },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { 24 },
        ) {
            Box(Modifier.fillMaxSize()) {
                DayView(events, dayShown, now, p, onDay = { d -> dayShown = d })
            }
        }

        AnimatedVisibility(visible = view == View.CONFIG, enter = fadeIn(tween(300)), exit = fadeOut(tween(200))) {
            Box(Modifier.fillMaxSize()) {
                ConfigScreen(
                    cfg, calendar.status, presence, phoneIp, importResult, p,
                    onChange = { c -> cfg = c; store.save(c) },
                    onRefresh = { refreshKey++; importResult = "REFRESHING" },
                    onBack = { view = View.AGENDA },
                )
            }
        }

        // The clock is one element in every view and is composed last so it sits
        // above the agenda, day, and config layers: a tap on it always lands. At
        // 24 px its digits' ink tops out level with the vertical greeting.
        val small = view != View.MAIN
        val scale by animateFloatAsState(if (small) 64f / 176f else 1f, tween(450), label = "clock")
        val top by animateFloatAsState(if (small) 64f else 24f, tween(450), label = "clockTop")
        Box(
            Modifier.offset(96.dp, top.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0f) }
                .clockTaps(
                    onTap = {
                        view = when (view) {
                            View.DAY -> dayFrom
                            View.CONFIG -> View.AGENDA
                            else -> View.MAIN
                        }
                    },
                    countMaintenance = view == View.MAIN,
                    onLongPress = { currentToggle() },
                ),
        ) {
            AnimatedContent(targetState = cityIndex, transitionSpec = citySlide, label = "cityClock") { idx ->
                val t = now.withZoneSameInstant(CITIES[idx].zone)
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    // Seconds share the date's size and the dim tone, sitting on the main figures' baseline.
                    Label(t.format(HHMM), size = 176, weight = FontWeight.Light, color = p.hi, spacing = -4f, modifier = Modifier.alignByBaseline())
                    Label(t.format(SS), size = 44, weight = FontWeight.Light, color = p.dim, spacing = 2f, modifier = Modifier.alignByBaseline())
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.MainBlocks(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(400, delayMillis = 100)) + slideInVertically(tween(400, delayMillis = 100)) { -16 },
        exit = fadeOut(tween(250)) + slideOutVertically(tween(250)) { -16 },
    ) {
        Box(Modifier.fillMaxSize().then(modifier), content = content)
    }
}

/** Hours ahead of or behind home, as shown beside a visited city. */
private fun offsetLabel(there: ZonedDateTime, home: ZonedDateTime): String {
    val minutes = (there.offset.totalSeconds - home.offset.totalSeconds) / 60
    val sign = if (minutes >= 0) "+" else "-"
    val abs = kotlin.math.abs(minutes)
    return if (abs % 60 == 0) "$sign${abs / 60}H" else "$sign${abs / 60}H${abs % 60}"
}

@Composable
private fun Rule(p: Palette, top: Int) {
    Box(Modifier.offset(96.dp, top.dp).width(COLUMN.dp).height(1.dp).background(p.rule))
}

/** Kana run down in a column; the English subline is rotated and letter-spaced to exactly the same height. */
@Composable
private fun VerticalGreeting(g: Greeting, night: Boolean, p: Palette, modifier: Modifier) {
    val subline = g.english + " · " + if (night) "夜間モード" else "接続確立"
    val measurer = rememberTextMeasurer()
    val base = labelStyle(size = 20, color = p.dim)
    val natural = remember(subline) { measurer.measure(subline, base).size.width }
    // Measure the kana column first; its height comes from the font's own
    // metrics. The subline is then composed with the spacing that makes it
    // exactly that long.
    SubcomposeLayout(modifier) { _ ->
        val kana = subcompose("kana") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                g.kana.forEach { ch ->
                    Label(ch.toString(), size = 60, weight = FontWeight.Light, color = p.hi, family = MPlusCode)
                }
            }
        }.first().measure(Constraints())
        val spacing = ((kana.height - natural).toFloat() / (subline.length - 1)).coerceIn(0f, 12f)
        val sub = subcompose("sub") {
            Label(subline, size = 20, color = p.dim, spacing = spacing, modifier = Modifier.rotatedClockwise())
        }.first().measure(Constraints())
        val gap = 16
        layout(kana.width + gap + sub.width, maxOf(kana.height, sub.height)) {
            kana.place(0, 0)
            sub.place(kana.width + gap, 0)
        }
    }
}

/** Lays the content out rotated a quarter turn clockwise, reading top to bottom. */
private fun Modifier.rotatedClockwise(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        Constraints(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = constraints.maxHeight),
    )
    layout(placeable.height, placeable.width) {
        placeable.placeWithLayer(
            x = -(placeable.width - placeable.height) / 2,
            y = (placeable.width - placeable.height) / 2,
        ) { rotationZ = 90f }
    }
}

/**
 * Taps on the clock: one tap leaves the agenda or config view. In the main view,
 * thirteen quick taps open Android Settings, the on-glass route to Developer
 * options if wireless debugging drops after a reboot. Thirteen keeps guests out.
 */
@Composable
private fun Modifier.clockTaps(onTap: () -> Unit, countMaintenance: Boolean, onLongPress: () -> Unit): Modifier {
    val context = LocalContext.current
    var taps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }
    return pointerInput(countMaintenance) {
        detectTapGestures(
            onLongPress = { onLongPress() },
            onTap = {
                onTap()
                if (!countMaintenance) return@detectTapGestures
                val t = System.currentTimeMillis()
                taps = if (t - lastTap < 1500L) taps + 1 else 1
                lastTap = t
                if (taps >= MAINTENANCE_TAPS) {
                    taps = 0
                    openSettings(context)
                }
            },
        )
    }
}

private fun openSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}

/** Dims the panel at night. The HOME window is always in front, so no settings permission is needed. */
@Composable
private fun NightBrightness(night: Boolean) {
    val activity = LocalContext.current as? Activity
    LaunchedEffect(night, activity) {
        val window = activity?.window ?: return@LaunchedEffect
        val params = window.attributes
        params.screenBrightness = if (night) 0.35f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = params
    }
}
