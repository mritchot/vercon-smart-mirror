package mirror.launcher

import android.app.Activity
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.WindowManager

/**
 * Turns the panel off and on. Awake, the window holds the display on. To sleep,
 * the app drops that hold and sets the system's screen-off timeout to a few
 * seconds, and Android switches the display off by itself; on wake it restores
 * the hold and the timeout it found. Writing the timeout is the "modify system
 * settings" app-op, granted once from the shell and kept across reboots:
 *   appops set mirror.launcher WRITE_SETTINGS allow
 * Without it the caller falls back to a black shroud. The touch panel is a USB
 * device, so a tap on the glass wakes the display; the phone's return and a
 * lobby ring wake it through a one-second wake lock.
 *
 * The board suspends its CPU the moment the display is off and no wake lock is
 * held, and a suspended CPU runs nothing: the intercom app lost its registration
 * that way and a lobby call never reached the mirror. So the sleep step holds a
 * partial wake lock for as long as the panel is dark, which the Doze whitelist
 * permits; on a mains-fed board the idle CPU costs nothing.
 */
object Sleeper {
    private var dark: PowerManager.WakeLock? = null

    private const val ASLEEP_TIMEOUT_MS = 10_000 // the power service clamps shorter values to about this
    private const val DEFAULT_AWAKE_TIMEOUT_MS = 30 * 60_000
    private const val PREF_AWAKE = "screen_off_timeout_awake"

    fun canSleep(context: Context): Boolean = Settings.System.canWrite(context)

    /** Returns true when the display will switch itself off within seconds. */
    fun sleep(context: Context): Boolean {
        if (!canSleep(context)) {
            Log.i("Mirror", "sleep: no settings grant, using the shroud")
            return false
        }
        awakeTimeout(context)
        keepScreenOn(context, false)
        return try {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ASLEEP_TIMEOUT_MS)
            holdCpu(context, true)
            Log.i("Mirror", "sleep: display off in ${ASLEEP_TIMEOUT_MS / 1000} s, CPU held")
            true
        } catch (e: SecurityException) {
            Log.w("Mirror", "sleep: timeout refused: ${e.message}")
            keepScreenOn(context, true)
            false
        }
    }

    /** Wakes a dark display and restores the awake state; safe to call at any time. */
    @Suppress("DEPRECATION")
    fun wake(context: Context) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isInteractive) {
            pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "mirror:wake",
            ).acquire(1_000)
            Log.i("Mirror", "wake: display on")
        }
        awake(context)
    }

    /**
     * The awake state: the window holds the panel on and the system timeout is
     * long again. Also run at every start, so a process that died asleep cannot
     * leave the mirror on a ten-second timeout.
     */
    fun awake(context: Context) {
        keepScreenOn(context, true)
        holdCpu(context, false)
        if (!canSleep(context)) return
        val wanted = awakeTimeout(context)
        val current = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, wanted)
        if (current == wanted) return
        try {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, wanted)
            Log.i("Mirror", "awake: screen timeout back to ${wanted / 1000} s")
        } catch (e: SecurityException) {
            Log.w("Mirror", "awake: timeout refused: ${e.message}")
        }
    }

    /**
     * The timeout to restore on wake: the one the mirror had before the app first
     * touched it, remembered on first sight. A short value found at that moment is
     * the app's own, left by a process that died asleep, and the default stands in.
     */
    private fun awakeTimeout(context: Context): Int {
        val prefs = context.getSharedPreferences("mirror", Context.MODE_PRIVATE)
        val saved = prefs.getInt(PREF_AWAKE, 0)
        if (saved > ASLEEP_TIMEOUT_MS) return saved
        val found = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, DEFAULT_AWAKE_TIMEOUT_MS)
        val chosen = if (found > ASLEEP_TIMEOUT_MS) found else DEFAULT_AWAKE_TIMEOUT_MS
        prefs.edit().putInt(PREF_AWAKE, chosen).apply()
        return chosen
    }

    /** A partial wake lock for the dark hours; held until wake, released with the process if it dies. */
    private fun holdCpu(context: Context, hold: Boolean) {
        if (hold) {
            if (dark?.isHeld == true) return
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            dark = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mirror:dark").also { it.setReferenceCounted(false); it.acquire() }
        } else {
            dark?.let { if (it.isHeld) it.release() }
            dark = null
        }
    }

    private fun keepScreenOn(context: Context, on: Boolean) {
        val window = (context as? Activity)?.window ?: return
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
