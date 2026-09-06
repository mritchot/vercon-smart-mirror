package me.ritchot.mirror

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The mirror's light is a GPIO LED the firmware leaves world-writable. A
 * double-tap on the empty right side of the glass toggles it.
 */
object Light {
    private val node = File("/sys/class/leds/led_gpio3/brightness")

    suspend fun isOn(): Boolean = withContext(Dispatchers.IO) {
        try {
            node.readText().trim().toInt() > 0
        } catch (e: Exception) {
            false
        }
    }

    /** Returns the new state, or null when the node could not be written. */
    suspend fun set(on: Boolean): Boolean? = withContext(Dispatchers.IO) {
        try {
            node.writeText(if (on) "255\n" else "0\n")
            on
        } catch (e: Exception) {
            Log.w("Mirror", "light write failed: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }
}
