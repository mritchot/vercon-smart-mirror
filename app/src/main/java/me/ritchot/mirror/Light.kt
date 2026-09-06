package me.ritchot.mirror

import android.util.Log
import java.io.File

/**
 * The mirror's lamp is two LED strips (white and warm) on two PWM channels the
 * firmware leaves world-writable. Their polarity is inverted, so a duty of 0 is
 * fully on and a duty equal to the 40,000 ns period is off. The stock launcher
 * reaches the same channels through two custom system settings, which a
 * third-party app is not allowed to write; the app writes the sysfs nodes directly.
 * A double-tap on the empty right side of the glass toggles the lamp.
 */
object Light {
    private val channels = listOf(
        File("/sys/class/pwm/pwmchip4/pwm0/duty_cycle"), // white
        File("/sys/class/pwm/pwmchip5/pwm0/duty_cycle"), // warm
    )
    private const val PERIOD = 40_000
    /** Brightness when switched on, in percent; both strips share it. */
    private const val LEVEL = 100

    fun isOn(): Boolean = channels.any { readDuty(it) < PERIOD }

    /** Returns the new state, or null when the nodes could not be written. */
    fun set(on: Boolean): Boolean? {
        val duty = if (on) PERIOD - LEVEL * (PERIOD / 100) else PERIOD
        return try {
            for (node in channels) node.writeText("$duty\n")
            Log.i("Mirror", "light: ${if (on) "on" else "off"} (duty=$duty)")
            on
        } catch (e: Exception) {
            Log.w("Mirror", "light write failed: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    private fun readDuty(node: File): Int = try {
        node.readText().trim().toInt()
    } catch (e: Exception) {
        PERIOD
    }
}
