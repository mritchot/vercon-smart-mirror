package me.ritchot.mirror

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow

/** Bumps when feeds change so the calendar loop refetches at once. */
object FeedsBus {
    val version = MutableStateFlow(0)
}

/**
 * Sets the feed addresses from ADB, the one place they are ever typed:
 *
 *   adb shell am broadcast -a me.ritchot.mirror.SET_FEEDS \
 *     -n me.ritchot.mirror/.FeedsReceiver --es personal <url> --es work <url>
 *
 * The phone's reserved address for presence travels the same way: --es phone <ip>.
 * An empty value clears any of the three.
 *
 * The receiver is guarded by android.permission.DUMP, which the ADB shell holds
 * and ordinary apps cannot obtain, so nothing else on the device can call it.
 */
/** The emulator's alias for the host machine; plain-HTTP test feeds are allowed only here. */
private const val EMULATOR_HOST = "http://10.0.2.2"

class FeedsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val store = ConfigStore(context)
        var changed = 0
        for (cal in Cal.entries) {
            val url = intent.getStringExtra(cal.name.lowercase())?.trim() ?: continue
            if (url.isEmpty()) {
                store.setFeedUrl(cal, null)
                changed++
            } else if (url.startsWith("https://") || url.startsWith(EMULATOR_HOST)) {
                store.setFeedUrl(cal, url)
                changed++
            }
        }
        intent.getStringExtra("phone")?.trim()?.let { ip ->
            if (ip.isEmpty()) {
                store.setPhoneIp(null); changed++
            } else if (Regex("[0-9]{1,3}([.][0-9]{1,3}){3}").matches(ip)) {
                store.setPhoneIp(ip); changed++
            }
        }
        Log.i("Mirror", "feeds set: $changed")
        if (changed > 0) FeedsBus.version.value++
    }

    companion object {
        const val ACTION = "me.ritchot.mirror.SET_FEEDS"
    }
}
