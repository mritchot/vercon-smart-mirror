package me.ritchot.mirror

import android.content.Context
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.time.ZonedDateTime

class PresenceState(val configured: Boolean, val present: Boolean, val lastSeen: ZonedDateTime?)

private const val LOCKDOWN_PORT = 62078
private const val PROBE_MS = 60_000L
private const val CONNECT_TIMEOUT_MS = 3_000

/**
 * The phone counts as home while its reserved address answers on the port an
 * iPhone always listens on over Wi-Fi. Three tries per minute cover a phone
 * whose radio is dozing; [awayMinutes] without an answer means away.
 *
 * A dark panel keeps probing, but only answers count there: Doze can cut the
 * network, and a miss in the dark must never read as an absence. An answer
 * while dark and away is the phone coming home, and the loop wakes the display
 * itself, because nothing recomposes while the screen is off. A partial wake
 * lock, allowed by the Doze whitelist, keeps the loop's timing while dark and away.
 */
@Composable
fun rememberPresence(ip: String?, awayMinutes: Int): State<PresenceState> {
    val state = remember { mutableStateOf(PresenceState(ip != null, true, null)) }
    val context = LocalContext.current
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    LaunchedEffect(ip, awayMinutes) {
        if (ip == null) {
            state.value = PresenceState(false, true, null)
            return@LaunchedEffect
        }
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mirror:presence")
        lock.setReferenceCounted(false)
        var lastSeenMs = System.currentTimeMillis()
        var lastSeen: ZonedDateTime? = null
        var present = true
        try {
            while (isActive) {
                val dark = !pm.isInteractive
                if (dark && !present) lock.acquire(PROBE_MS + 30_000L) else if (lock.isHeld) lock.release()
                val ok = withContext(Dispatchers.IO) { probe(ip) }
                val now = System.currentTimeMillis()
                if (ok) {
                    lastSeenMs = now
                    lastSeen = ZonedDateTime.now()
                } else if (dark && present) {
                    // A miss in the dark never starts the away clock; it restarts on wake.
                    lastSeenMs = now
                }
                val returned = ok && !present
                // In the dark only an answer changes the state; awake, the away clock rules.
                present = if (dark) present || ok else now - lastSeenMs < awayMinutes * 60_000L
                Log.i("Mirror", "presence probe: " + (if (ok) "answered" else "no answer") + (if (dark) " (dark)" else "") + (if (returned) ", returned" else ""))
                state.value = PresenceState(true, present, lastSeen)
                if (returned && dark) Sleeper.wake(context)
                delay(PROBE_MS)
            }
        } finally {
            if (lock.isHeld) lock.release()
        }
    }
    return state
}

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
