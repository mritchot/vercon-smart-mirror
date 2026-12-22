package mirror.launcher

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
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private const val MAINTENANCE_TAPS = 13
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
    val calendar by rememberCalendar(context, store, refreshKey, networkVersion)

    // The guest lock outlives the process, so a restart comes back locked.
    var manualIdle by remember { mutableStateOf(store.locked()) }
    val setLocked: (Boolean) -> Unit = { on ->
        store.setLocked(on)
        manualIdle = on
    }
    val feedsVersion by FeedsBus.version.collectAsState()
    val phoneIp = remember(feedsVersion) { store.phoneIp() }
    val presence by rememberPresence(store, if (cfg.presenceOn) phoneIp else null, cfg.awayMinutes) { if (cfg.guestLock) setLocked(true) }

    var view by remember { mutableStateOf(View.MAIN) }
    var flash by remember { mutableStateOf<String?>(null) }
    val autoIdle = presence.configured && !presence.present
    val idle = manualIdle || autoIdle
    SideEffect { Foreground.idle = idle }
    if (idle) CloseShade()

    // Display power: minutes without a touch dim the panel, then blank it. Any
    // touch, or the phone coming home, wakes it.
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val untouchedMs = now.toInstant().toEpochMilli() - lastTouch
    val screen = when {
        cfg.sleepMinutes > 0 && untouchedMs >= cfg.sleepMinutes * 60_000L -> Screen.SLEEP
        cfg.dimMinutes > 0 && untouchedMs >= cfg.dimMinutes * 60_000L -> Screen.DIM
        else -> Screen.AWAKE
    }
    LaunchedEffect(presence.phone == Phone.AWAY) { if (presence.phone != Phone.AWAY) lastTouch = System.currentTimeMillis() }

    // Sleep lets the display switch itself off when the app may write the system
    // screen timeout (see Sleeper); otherwise a black shroud stands in. The tap that
    // wakes the panel never reaches the app, so a resume counts as a touch, and the
    // phone coming home wakes it.
    var shroud by remember { mutableStateOf(false) }
    SideEffect { Foreground.shroud = shroud }
    var wasAsleep by remember { mutableStateOf(false) }
    LaunchedEffect(screen) {
        if (screen == Screen.SLEEP) {
            shroud = !Sleeper.sleep(context)
            wasAsleep = true
        } else {
            shroud = false
            if (wasAsleep) {
                wasAsleep = false
                Sleeper.wake(context)
            }
        }
    }
    // A resume also stamps a grace period: the touch that was meant for an app
    // that has just left the front, the intercom's call screen above all, must
    // not read as a hold on the glass beneath.
    var resumedAt by remember { mutableLongStateOf(0L) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                lastTouch = System.currentTimeMillis()
                resumedAt = lastTouch
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Guest lock: a manual idle ends only with the corner pattern (see GuestLock).
    val lock = remember { GuestLock(store.failedUnlocks(), store.failedUnlockAt(), store::setFailedUnlocks) }
    val cornerTap: (Corner) -> Unit = { corner ->
        if (manualIdle && lock.tap(corner, cfg.corners, System.currentTimeMillis())) setLocked(false)
    }
    val currentCorner by rememberUpdatedState(cornerTap)

    var lightOn by remember { mutableStateOf(Light.isOn()) }
    val setLight: (Boolean) -> Unit = { on ->
        Light.set(on, cfg.lampLevel, cfg.lampWarmth)?.let { lightOn = it }
    }
    LaunchedEffect(cfg.lampLevel, cfg.lampWarmth) { if (lightOn) Light.set(true, cfg.lampLevel, cfg.lampWarmth) }
    // Three quick taps on the empty right side toggle the lamp, unless the gesture is off.
    val tapTimes = remember { ArrayDeque<Long>() }
    val rightTap: () -> Unit = {
        if (cfg.lampTap) {
            val t = System.currentTimeMillis()
            tapTimes.addLast(t)
            while (tapTimes.size > 3) tapTimes.removeFirst()
            if (tapTimes.size == 3 && t - tapTimes.first() < TRIPLE_TAP_MS) {
                tapTimes.clear()
                setLight(!lightOn)
            }
        }
    }
    val currentRightTap by rememberUpdatedState(rightTap)
    // Sound settings apply at start and on change. The mute is set again as soon as
    // another app lifts it, and every minute in case that went unheard, so a call app
    // cannot keep the microphone on. ON is applied once and then left alone, so a
    // mute made inside a call stands.
    LaunchedEffect(cfg.volume) { Sound.applyVolume(context, cfg.volume) }
    DisposableEffect(cfg.micMuted) {
        val receiver = if (cfg.micMuted) Sound.keepMuted(context) else null
        onDispose { receiver?.let(context::unregisterReceiver) }
    }
    LaunchedEffect(cfg.micMuted) {
        Sound.applyMic(context, cfg.micMuted)
        while (cfg.micMuted) {
            delay(60_000)
            Sound.applyMic(context, true)
        }
    }
    val scope = rememberCoroutineScope()
    var soundResult by remember { mutableStateOf<String?>(null) }
    var soundJob by remember { mutableStateOf<Job?>(null) }
    // The lobby app's call screen covers the mirror; the watcher wakes the display for
    // it and brings the mirror back once the call is over.
    LaunchedEffect(Unit) { Intercom.watch(context) { cfg } }
    var manualMode by remember { mutableStateOf<Mode?>(null) }
    var manualUntil by remember { mutableStateOf<ZonedDateTime?>(null) }
    var importResult by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(calendar.loadedAt) { if (calendar.loadedAt != null) importResult = null }
    var agendaPage by remember { mutableIntStateOf(0) }
    var dayShown by remember { mutableStateOf(now.toLocalDate()) }
    var dayFrom by remember { mutableStateOf(View.AGENDA) }
    var cityIndex by remember { mutableIntStateOf(0) }
    var slideDir by remember { mutableIntStateOf(1) }
    // Home is always in the swipe; the config panel can drop the other cities.
    val cities = remember(cfg.hiddenCities) { CITIES.filter { it === CITIES[0] || it.name !in cfg.hiddenCities } }
    // A visited city falls back to home after a while, and idle always shows home.
    LaunchedEffect(cityIndex, cfg.cityReturnSec) {
        if (cityIndex != 0 && cfg.cityReturnSec > 0) {
            delay(cfg.cityReturnSec * 1000L)
            slideDir = -1
            cityIndex = 0
        }
    }
    // Idle shows the main screen only: an open agenda, day, or config view would
    // keep the calendar on the glass after the phone has left.
    LaunchedEffect(idle, cities) {
        if (idle) view = View.MAIN
        if (idle || cityIndex >= cities.size) { slideDir = -1; cityIndex = 0 }
    }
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
    // Nothing private is left to draw while idle, not even in a view that is fading out.
    val events = if (idle) emptyList() else calendar.events.inMode(mode)
    // A hold anywhere enters the guest lock, while the lock is on and the mirror
    // has been in front for a moment; the corner pattern is the only way out of
    // it. Reads state at call time: pointer handlers capture this lambda once.
    val enterIdle: () -> Unit = {
        val autoNow = presence.configured && !presence.present
        // Just back in front: the hold was meant for whatever was here before.
        val settled = System.currentTimeMillis() - resumedAt >= RESUME_GRACE_MS
        if (!settled) {
            // nothing
        } else if (!cfg.guestLock) {
            // No hold lock; a hold while away still explains the empty glass.
            if (autoNow) flash = "USER NOT DETECTED · ユーザー未検出"
        } else if (!manualIdle && presence.phone != Phone.AWAY) {
            // Also before the phone answers, because its answer would bring the calendar back.
            setLocked(true)
            view = View.MAIN
        } else if (autoNow && !manualIdle) {
            flash = "USER NOT DETECTED · ユーザー未検出"
        }
    }
    val currentEnterIdle by rememberUpdatedState(enterIdle)
    LaunchedEffect(flash) {
        if (flash != null) {
            delay(3000L)
            flash = null
        }
    }

    PanelBrightness(night, screen, cfg)

    val currentIdle by rememberUpdatedState(idle)
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) {
                // Every touch anywhere counts as activity; nothing is consumed here.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    lastTouch = System.currentTimeMillis()
                }
            }
            .hold(GUEST_HOLD_MS) { currentEnterIdle() }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { pos ->
                        // Under the guest lock a corner belongs to the pattern, not to the lamp.
                        val corner = if (manualIdle) cornerOf(pos.x, pos.y, size.width, size.height) else null
                        if (corner != null) currentCorner(corner) else if (pos.x > size.width / 2) currentRightTap()
                    },
                )
            }
            // On the parent, because a layer that handles touches hides them from the layers beneath it.
            .then(if (view != View.MAIN || idle || shroud) Modifier else Modifier.swipeHorizontal(cities) { dir ->
                slideDir = dir
                cityIndex = (cityIndex + dir + cities.size) % cities.size
            }),
    ) {
        MainBlocks(visible = view == View.MAIN) {
            Rule(p, top = 300)
            Rule(p, top = 472)
            AnimatedContent(targetState = cityIndex, transitionSpec = citySlide, label = "cityBlocks") { idx ->
                val c = cities.getOrElse(idx) { cities[0] }
                val t = now.withZoneSameInstant(c.zone)
                Box(Modifier.fillMaxSize()) {
                    Row(Modifier.offset(96.dp, 216.dp).width(COLUMN.dp)) {
                        Label(t.format(YMD), size = 44, weight = FontWeight.Light, color = p.fg, spacing = 2f, modifier = Modifier.alignByBaseline())
                        Spacer(Modifier.width(24.dp))
                        Label(DAY_SHORT[t.dayOfWeek.value - 1], size = 22, color = p.dim, spacing = 7f, modifier = Modifier.alignByBaseline())
                        if (idx != 0) {
                            Spacer(Modifier.width(20.dp))
                            Label("${c.kana} ${offsetLabel(t, now)}", size = 22, color = p.dim, spacing = 3f, ellipsis = true,
                                modifier = Modifier.alignByBaseline().weight(1f, fill = false))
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
                val hint = flash ?: if (presence.phone == Phone.AWAY && !manualIdle) "留守 · USER AWAY" else "待機 · IDLE"
                Label(hint, size = 20, color = p.faint, spacing = 6f,
                    modifier = Modifier.align(Alignment.BottomStart).offset(96.dp, (-56).dp))
            }
        }

        // Not even fading out while idle: a layer takes taps for as long as it fades.
        if (!idle) {
            MainBlocks(visible = view == View.MAIN, fromHidden = true) {
                AgendaShort(events, now, p, Modifier.offset(96.dp, 508.dp), onTap = { agendaPage = 0; view = View.AGENDA },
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
                    // A day view left open over midnight moves on with the date.
                    DayView(events, maxOf(dayShown, now.toLocalDate()), now, p, onDay = { d -> dayShown = d })
                }
            }

            AnimatedVisibility(visible = view == View.CONFIG, enter = fadeIn(tween(300)), exit = fadeOut(tween(200))) {
                Box(Modifier.fillMaxSize()) {
                    // The grant checks are binder calls; once on entry is enough.
                    val grants = remember(view) { grantLabels(context) }
                    ConfigScreen(
                        cfg, calendar.status, presence, phoneIp, now.toLocalDate(), importResult, soundResult, grants, lightOn, p,
                        onChange = { c -> cfg = c; store.save(c) },
                        onLamp = setLight,
                        onSoundTest = { if (soundJob?.isActive != true) soundJob = scope.launch { Sound.test(context) { soundResult = it } } },
                        onIntercom = { Apps.intercom(context) },
                        onSettings = { Apps.settings(context) },
                        onRefresh = { refreshKey++; importResult = "REFRESHING" },
                        onBack = { view = View.AGENDA },
                    )
                }
            }
        }

        // The clock is one element in every view and is composed last so it sits
        // above the agenda, day, and config layers: a tap on it always lands. At
        // 24 px its digits' ink tops out level with the vertical greeting.
        val small = view != View.MAIN
        val scale by animateFloatAsState(if (small) 64f / 176f else 1f, tween(450), label = "clock")
        val top by animateFloatAsState(if (small) 64f else 24f, tween(450), label = "clockTop")
        Box(
            Modifier.offset { IntOffset(96, top.roundToInt()) }
                .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0f) }
                .clockTaps(
                    onTap = {
                        if (currentIdle) currentCorner(Corner.TL)
                        view = when (view) {
                            View.DAY -> dayFrom
                            View.CONFIG -> View.AGENDA
                            else -> View.MAIN
                        }
                    },
                    countMaintenance = view == View.MAIN && !idle,
                ),
        ) {
            AnimatedContent(targetState = cityIndex, transitionSpec = citySlide, label = "cityClock") { idx ->
                val t = now.withZoneSameInstant(cities.getOrElse(idx) { cities[0] }.zone)
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    // Seconds share the date's size and the dim tone, sitting on the main figures' baseline.
                    Label(t.format(HHMM), size = 176, weight = FontWeight.Light, color = p.hi, spacing = -4f, modifier = Modifier.alignByBaseline())
                    if (cfg.secondsOn) Label(t.format(SS), size = 44, weight = FontWeight.Light, color = p.dim, spacing = 2f, modifier = Modifier.alignByBaseline())
                }
            }
        }

        // Asleep without the settings grant: a black shroud above everything; its
        // first touch only wakes the panel.
        if (shroud) {
            Box(
                Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        lastTouch = System.currentTimeMillis()
                    }
                },
            )
        }
    }
}

/**
 * Keeps the system's shade shut while the mirror is idle: its settings button leads past the
 * guest lock. An open shade takes the window's focus, and closing it gives the focus back.
 */
@Suppress("DEPRECATION") // open to every app up to Android 11; later versions refuse it
@Composable
private fun CloseShade() {
    val context = LocalContext.current
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        while (!focused) {
            if (Foreground.mirror) {
                try {
                    context.sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
                } catch (_: SecurityException) {
                    return@LaunchedEffect
                }
            }
            delay(SHADE_MS)
        }
    }
}

/** Blocks that are visible from the start show at once, or with [fromHidden] fade in as well. */
@Composable
private fun BoxScope.MainBlocks(visible: Boolean, fromHidden: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val shown = remember { MutableTransitionState(visible && !fromHidden) }
    shown.targetState = visible
    AnimatedVisibility(
        visibleState = shown,
        enter = fadeIn(tween(400, delayMillis = 100)) + slideInVertically(tween(400, delayMillis = 100)) { -16 },
        exit = fadeOut(tween(250)) + slideOutVertically(tween(250)) { -16 },
    ) {
        Box(Modifier.fillMaxSize(), content = content)
    }
}

/** Hours ahead of or behind home, as shown beside a visited city. */
private fun offsetLabel(there: ZonedDateTime, home: ZonedDateTime): String {
    val minutes = (there.offset.totalSeconds - home.offset.totalSeconds) / 60
    val sign = if (minutes >= 0) "+" else "-"
    val size = abs(minutes)
    return if (size % 60 == 0) "$sign${size / 60}H" else "$sign${size / 60}H${size % 60}"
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
 * thirteen quick taps open Android Settings, a shortcut to Developer options if
 * wireless debugging drops after a reboot. The guest lock is what keeps guests out.
 */
@Composable
private fun Modifier.clockTaps(onTap: () -> Unit, countMaintenance: Boolean): Modifier {
    val context = LocalContext.current
    var taps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }
    return pointerInput(countMaintenance) {
        detectTapGestures(
            onTap = {
                onTap()
                if (!countMaintenance) return@detectTapGestures
                val t = System.currentTimeMillis()
                taps = if (t - lastTap < 1500L) taps + 1 else 1
                lastTap = t
                if (taps >= MAINTENANCE_TAPS) {
                    taps = 0
                    Apps.settings(context)
                }
            },
        )
    }
}

private enum class Screen { AWAKE, DIM, SLEEP }

private const val CORNER_PX = 420f
private const val TRIPLE_TAP_MS = 900L
/** The guest lock wants a deliberate rest of the finger, well past the system's 400 ms long press. */
private const val GUEST_HOLD_MS = 1_500L
private const val RESUME_GRACE_MS = 2_000L
private const val SHADE_MS = 500L
private const val HOLD_SLOP_PX = 40f

/**
 * Fires once a finger has rested [holdMs] on the glass without lifting or
 * drifting. It watches in the initial pass, so it sees the touches the agenda
 * column and the clock consume, and it swallows the rest of the gesture so the
 * release is not read as a tap by anything beneath.
 */
private fun Modifier.hold(holdMs: Long, onHold: () -> Unit): Modifier = pointerInput(holdMs) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val lifted = withTimeoutOrNull(holdMs) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull
                if (!change.pressed) return@withTimeoutOrNull
                if ((change.position - down.position).getDistance() > HOLD_SLOP_PX) return@withTimeoutOrNull
            }
        }
        if (lifted != null) return@awaitEachGesture
        onHold()
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { it.consume() }
            if (event.changes.none { it.pressed }) break
        }
    }
}

private fun cornerOf(x: Float, y: Float, w: Int, h: Int): Corner? {
    val left = x < CORNER_PX
    val right = x > w - CORNER_PX
    val top = y < CORNER_PX
    val bottom = y > h - CORNER_PX
    return when {
        top && left -> Corner.TL
        top && right -> Corner.TR
        bottom && right -> Corner.BR
        bottom && left -> Corner.BL
        else -> null
    }
}

/**
 * Backlight through the window: the HOME window is always in front, so no
 * settings permission is needed. Awake by day follows the system; the night
 * and dimmed levels come from the config panel; sleep sets the override to off,
 * whether the display then switches itself off or the shroud stands in.
 */
@Composable
private fun PanelBrightness(night: Boolean, screen: Screen, cfg: ConfigValues) {
    val activity = LocalContext.current as? Activity
    LaunchedEffect(night, screen, activity, cfg.nightLevel, cfg.dimDay, cfg.dimNight) {
        val window = activity?.window ?: return@LaunchedEffect
        val params = window.attributes
        params.screenBrightness = when (screen) {
            Screen.SLEEP -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
            Screen.DIM -> (if (night) cfg.dimNight else cfg.dimDay) / 100f
            Screen.AWAKE -> if (night) cfg.nightLevel / 100f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        window.attributes = params
    }
}

/** The one-time shell grants the app depends on, as shown on the config panel in two lines; a reboot has dropped one before. */
private fun grantLabels(context: Context): List<String> {
    fun mark(ok: Boolean) = if (ok) "OK" else "NO"
    return listOf(
        "SLEEP " + mark(Sleeper.canSleep(context)) + " · WATCHER " + mark(Intercom.granted(context)) + " · MIC " + mark(Sound.micPermitted(context)),
        "OVERLAY " + mark(Settings.canDrawOverlays(context)),
    )
}
