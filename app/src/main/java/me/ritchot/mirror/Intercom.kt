package me.ritchot.mirror

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.PowerManager
import android.os.Process
import android.util.Log
import kotlinx.coroutines.delay

/**
 * Keeps the intercom app from stranding the mirror. The lobby app draws its own
 * full-screen call activity over the launcher; when that screen is in front the
 * watcher wakes the display so the ring is visible, and once no ring or call has
 * been heard for the config panel's INTERCOM seconds it brings the mirror back;
 * Settings comes back after its SETTINGS minutes regardless. Either at zero
 * means never. Two one-time shell grants:
 *   appops set me.ritchot.mirror GET_USAGE_STATS allow      (what is in front)
 *   appops set me.ritchot.mirror SYSTEM_ALERT_WINDOW allow  (may start itself from the background)
 */
object Intercom {
    const val PACKAGE = "com.example.intercom"
    private const val SETTINGS = "com.android.settings"
    private const val POLL_MS = 3_000L
    private const val LOG_MS = 15_000L
    private val BUSY_USAGES = setOf(
        AudioAttributes.USAGE_NOTIFICATION_RINGTONE, AudioAttributes.USAGE_VOICE_COMMUNICATION,
        AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING, AudioAttributes.USAGE_NOTIFICATION,
    )

    fun granted(context: Context): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    /** [config] is read on every poll, so a change on the panel applies at once. */
    suspend fun watch(context: Context, config: () -> ConfigValues) {
        if (!granted(context)) {
            Log.w("Mirror", "intercom watcher: usage access not granted, watcher off")
            return
        }
        val usage = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        var foreground: String? = null
        var since = System.currentTimeMillis() - 60_000
        var quietSince = 0L
        var settingsSince = 0L
        var woke = false
        var lastLog = 0L
        val event = UsageEvents.Event()
        while (true) {
            val now = System.currentTimeMillis()
            val quietMs = config().intercomQuietSec * 1000L
            // Android hides third-party overlays over Settings, so the hot corner cannot help there; a timer does.
            val settingsMs = config().settingsReturnMin * 60_000L
            val events = usage.queryEvents(since - 1_000, now)
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) foreground = event.packageName
            }
            since = now
            if (foreground == PACKAGE) {
                val mode = am.mode
                val recording = am.activeRecordingConfigurations.size
                val playing = am.activePlaybackConfigurations.map { it.audioAttributes.usage }
                val busy = mode != AudioManager.MODE_NORMAL || recording > 0 || playing.any { it in BUSY_USAGES }
                if (!pm.isInteractive && !woke) {
                    Sleeper.wake(context)
                    woke = true
                }
                quietSince = if (busy) 0L else if (quietSince == 0L) now else quietSince
                if (now - lastLog >= LOG_MS) {
                    Log.i("Mirror", "intercom in front: mode=$mode recording=$recording playing=$playing busy=$busy quiet=${if (quietSince == 0L) 0 else (now - quietSince) / 1000}s")
                    lastLog = now
                }
                if (quietMs > 0L && quietSince != 0L && now - quietSince >= quietMs) {
                    bringMirrorBack(context)
                    quietSince = 0L
                    foreground = null
                }
            } else {
                woke = false
                quietSince = 0L
            }
            if (foreground == SETTINGS) {
                if (settingsSince == 0L) settingsSince = now
                if (settingsMs > 0L && now - settingsSince >= settingsMs) {
                    Log.i("Mirror", "settings in front for ${settingsMs / 60_000} min")
                    bringMirrorBack(context)
                    settingsSince = 0L
                    foreground = null
                }
            } else {
                settingsSince = 0L
            }
            delay(POLL_MS)
        }
    }

    private fun bringMirrorBack(context: Context) {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        try {
            context.startActivity(intent)
            Log.i("Mirror", "intercom quiet: mirror brought back")
        } catch (e: Exception) {
            Log.w("Mirror", "intercom: could not bring the mirror back: ${e.message}")
        }
    }
}
