package me.ritchot.mirror

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import android.util.Log

/** Empty device-admin receiver; the force-lock policy is all the app asks for. */
class SleepAdmin : DeviceAdminReceiver()

/**
 * Turns the panel off for real once the app holds the device-admin force-lock
 * policy, granted once from the shell and reversible with remove-active-admin:
 *   dpm set-active-admin me.ritchot.mirror/.SleepAdmin
 * Without the grant the caller falls back to a black shroud. The touch panel is
 * a USB device, so a tap on the glass wakes the display; the phone coming home
 * wakes it through a one-second wake lock.
 */
object Sleeper {
    fun canLock(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(ComponentName(context, SleepAdmin::class.java))
    }

    /** Returns true when the display was switched off. */
    fun sleep(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!dpm.isAdminActive(ComponentName(context, SleepAdmin::class.java))) {
            Log.i("Mirror", "sleep: not a device admin, using the shroud")
            return false
        }
        return try {
            dpm.lockNow()
            Log.i("Mirror", "sleep: display off")
            true
        } catch (e: SecurityException) {
            Log.w("Mirror", "sleep: lockNow refused: ${e.message}")
            false
        }
    }

    @Suppress("DEPRECATION")
    fun wake(context: Context) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isInteractive) return
        pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
            "mirror:wake",
        ).acquire(1_000)
        Log.i("Mirror", "wake: display on")
    }
}
