package me.ritchot.mirror

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Process
import android.util.Log
import kotlin.system.exitProcess

/**
 * A HOME app that dies strands the mirror on the system fallback. On an
 * uncaught error, log it, ask the alarm service to relaunch in two seconds,
 * and exit cleanly instead of showing the crash dialog.
 */
// Holds the application context only.
@SuppressLint("StaticFieldLeak")
object CrashGuard {
    private var app: Context? = null

    fun install(context: Context) {
        app = context.applicationContext
        Thread.setDefaultUncaughtExceptionHandler { _, error ->
            Log.e("Mirror", "uncaught error, relaunching", error)
            relaunch()
        }
    }

    /** Schedules a fresh start in two seconds and ends this process. */
    fun relaunch() {
        val ctx = app
        if (ctx != null) {
            try {
                val intent = Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                val pending = PendingIntent.getActivity(
                    ctx, 0, intent, PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val alarms = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                alarms.set(AlarmManager.RTC, System.currentTimeMillis() + 2000L, pending)
            } catch (_: Throwable) {
            }
        }
        Process.killProcess(Process.myPid())
        exitProcess(10)
    }
}
