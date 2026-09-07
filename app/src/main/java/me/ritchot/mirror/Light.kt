package me.ritchot.mirror

import android.util.Log
import java.io.File

/**
 * The mirror's lamp is two LED strips (white and warm) on two PWM channels the
 * firmware leaves world-writable. Their polarity is inverted, so a duty of 0 is
 * fully on and a duty equal to the 40,000 ns period is off; the enable flag must
 * be 1 or the output stays dark whatever the duty. The stock launcher
 * reaches the same channels through two custom system settings, which a
 * third-party app is not allowed to write; the app writes the sysfs nodes directly.
 * A double-tap on the empty right side of the glass toggles the lamp.
 */
object Light {
    private val channels = listOf(
        File("/sys/class/pwm/pwmchip4/pwm0"), // white
        File("/sys/class/pwm/pwmchip5/pwm0"), // warm
    )
    private const val PERIOD = 40_000
    /** Brightness when switched on, in percent; both strips share it. */
    private const val LEVEL = 100

    /** On means an enabled channel with a duty below the period; the firmware clears enable when it switches off. */
    fun isOn(): Boolean = channels.any { read(it, "enable") == 1 && read(it, "duty_cycle") < PERIOD }

    /** Returns the new state, or null when the nodes could not be written. */
    fun set(on: Boolean): Boolean? {
        val duty = if (on) PERIOD - LEVEL * (PERIOD / 100) else PERIOD
        return try {
            for (channel in channels) {
                File(channel, "duty_cycle").writeText("$duty\n")
                File(channel, "enable").writeText(if (on) "1\n" else "0\n")
            }
            Log.i("Mirror", "light: ${if (on) "on" else "off"} (duty=$duty)")
            on
        } catch (e: Exception) {
            Log.w("Mirror", "light write failed: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    private fun read(channel: File, name: String): Int = try {
        File(channel, name).readText().trim().toInt()
    } catch (e: Exception) {
        PERIOD
    }
}
