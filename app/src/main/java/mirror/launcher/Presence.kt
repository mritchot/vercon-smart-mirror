package mirror.launcher

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.time.ZonedDateTime

/** Where the phone is, as far as the probes can tell. The calendar shows only while it is HOME. */
enum class Phone { HOME, UNKNOWN, AWAY }

class PresenceState(val configured: Boolean, val phone: Phone, val lastSeen: ZonedDateTime?) {
    val present: Boolean get() = phone == Phone.HOME
}

private const val LOCKDOWN_PORT = 62078
private const val PROBE_MS = 60_000L
private const val UNKNOWN_PROBE_MS = 5_000L
private const val CONNECT_TIMEOUT_MS = 3_000
private const val LONG_ABSENCE_MS = 12L * 3_600_000L
private const val SAVE_SEEN_MS = 3_600_000L

/**
 * What the probes add up to. An answer means HOME for the away time. After that the phone is
 * UNKNOWN until it answers again, and AWAY once a lit panel has missed it for as long; misses in
 * the dark do not count toward AWAY. A new process starts from the saved absence, or from
 * UNKNOWN. Times are milliseconds since boot, which a clock being set does not move.
 */
class PresenceTracker(away: Boolean, private var answeredAt: Long?) {
    var phone: Phone = if (away) Phone.AWAY else Phone.UNKNOWN
        private set
    private var homeAt = 0L
    private var missesAt = 0L

    /** The probes start, with a full away time to go. */
    fun start(now: Long) {
        homeAt = now
        missesAt = now
    }

    /** Without probes the phone counts as home. */
    fun off() {
        phone = Phone.HOME
    }

    fun answer(now: Long) {
        phone = Phone.HOME
        homeAt = now
        missesAt = now
        answeredAt = now
    }

    fun miss(now: Long, dark: Boolean, awayMs: Long) {
        if (dark) missesAt = now else if (now - missesAt >= awayMs) phone = Phone.AWAY
        expire(now, awayMs)
    }

    /** Ends HOME once the last answer is older than the away time. */
    fun expire(now: Long, awayMs: Long) {
        if (phone == Phone.HOME && now - homeAt >= awayMs) phone = Phone.UNKNOWN
    }

    /** Whether an answer now would be the first in twelve hours; a phone that was never seen has not been away. */
    fun longAbsent(now: Long): Boolean = phone != Phone.HOME && answeredAt.let { it != null && now - it >= LONG_ABSENCE_MS }
}

/**
 * The phone counts as home while its reserved address answers on the port an
 * iPhone always listens on over Wi-Fi. Three tries per minute cover a phone
 * whose radio is dozing; [awayMinutes] without an answer means away.
 *
 * This is a convenience and not a lock: whatever answers at that address counts
 * as the phone. After a long absence an answer therefore calls [onLongAbsence]
 * before the calendar comes back.
 *
 * A dark panel keeps probing, but only answers count there: Doze can cut the
 * network, and a miss in the dark must never read as an absence. An answer
 * while dark and away is the phone coming home, and the loop wakes the display
 * itself, because nothing recomposes while the screen is off. The sleep step
 * holds the CPU while the panel is dark (see Sleeper), so the loop keeps its timing.
 */
@Composable
fun rememberPresence(store: ConfigStore, ip: String?, awayMinutes: Int, onLongAbsence: () -> Unit): State<PresenceState> {
    val tracker = remember { PresenceTracker(store.away(), store.lastSeen()?.let { SystemClock.elapsedRealtime() - silence(it) }) }
    val state = remember { mutableStateOf(PresenceState(ip != null, if (ip == null) Phone.HOME else tracker.phone, null)) }
    val context = LocalContext.current
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val awayMs by rememberUpdatedState(awayMinutes * 60_000L)
    val currentLongAbsence by rememberUpdatedState(onLongAbsence)
    // A wake after a long silence hides the calendar before the first frame.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START && state.value.configured) {
                tracker.expire(SystemClock.elapsedRealtime(), awayMs)
                state.value = PresenceState(true, tracker.phone, state.value.lastSeen)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(ip, awayMinutes) {
        if (ip == null) {
            tracker.off()
            store.setAway(false)
            state.value = PresenceState(false, tracker.phone, null)
            return@LaunchedEffect
        }
        tracker.start(SystemClock.elapsedRealtime())
        var lastSeen: ZonedDateTime? = null
        while (isActive) {
            val dark = !pm.isInteractive
            val asked = SystemClock.elapsedRealtime()
            val ok = withContext(Dispatchers.IO) { probe(ip) }
            val now = SystemClock.elapsedRealtime()
            // The tries take seconds. After a minute the CPU has slept in between, and the answer is old.
            if (now - asked >= PROBE_MS) continue
            val was = tracker.phone
            if (ok) {
                if (tracker.longAbsent(now)) currentLongAbsence()
                tracker.answer(now)
                lastSeen = ZonedDateTime.now()
                store.lastSeen().let { if (it == null || silence(it) >= SAVE_SEEN_MS) store.setLastSeen(System.currentTimeMillis()) }
            } else {
                tracker.miss(now, dark, awayMs)
            }
            val returned = ok && was == Phone.AWAY
            Log.i("Mirror", "presence probe: " + (if (ok) "answered" else "no answer") + (if (dark) " (dark)" else "") + (if (returned) ", returned" else ""))
            if ((tracker.phone == Phone.AWAY) != store.away()) store.setAway(tracker.phone == Phone.AWAY)
            state.value = PresenceState(true, tracker.phone, lastSeen)
            if (returned && dark) Sleeper.wake(context)
            // Someone at a lit panel that waits for word of the phone gets it sooner.
            var waited = 0L
            while (waited < PROBE_MS && !(waited >= UNKNOWN_PROBE_MS && tracker.phone == Phone.UNKNOWN && pm.isInteractive)) {
                delay(1_000L)
                waited += 1_000L
            }
        }
    }
    return state
}

/** How long ago [seenAt] was. A clock that has fallen behind it cannot tell, which counts as long. */
private fun silence(seenAt: Long): Long = (System.currentTimeMillis() - seenAt).let { if (it < 0) LONG_ABSENCE_MS else it }

private suspend fun probe(ip: String): Boolean {
    repeat(3) { attempt ->
        try {
            Socket().use { it.connect(InetSocketAddress(ip, LOCKDOWN_PORT), CONNECT_TIMEOUT_MS) }
            return true
        } catch (_: IOException) {
        }
        if (attempt < 2) delay(2_000L)
    }
    return false
}
