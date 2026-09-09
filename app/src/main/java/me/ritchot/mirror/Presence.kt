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
 */
@Composable
fun rememberPresence(ip: String?, awayMinutes: Int): State<PresenceState> {
    val state = remember { mutableStateOf(PresenceState(ip != null, true, null)) }
    val pm = LocalContext.current.getSystemService(Context.POWER_SERVICE) as PowerManager
    LaunchedEffect(ip, awayMinutes) {
        if (ip == null) {
            state.value = PresenceState(false, true, null)
            return@LaunchedEffect
        }
        var lastSeenMs = System.currentTimeMillis()
        var lastSeen: ZonedDateTime? = null
        while (isActive) {
            // No probing while the panel is dark: Doze blocks the network and every
            // miss would read as an absence. The clock restarts when the display wakes.
            if (!pm.isInteractive) {
                delay(15_000)
                lastSeenMs = System.currentTimeMillis()
                continue
            }
            val ok = withContext(Dispatchers.IO) { probe(ip) }
            val now = System.currentTimeMillis()
            Log.i("Mirror", "presence probe: " + if (ok) "answered" else "no answer")
            if (ok) {
                lastSeenMs = now
                lastSeen = ZonedDateTime.now()
            }
            state.value = PresenceState(true, now - lastSeenMs < awayMinutes * 60_000L, lastSeen)
            delay(PROBE_MS)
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
