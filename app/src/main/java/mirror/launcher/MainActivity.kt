package mirror.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** What the code outside the screen needs to know about it. */
object Foreground {
    /** Whether the mirror's own activity is in front, for loops that only matter when it is not. */
    @Volatile var mirror = false

    /** Whether the black shroud stands in for a display that cannot switch itself off (see Sleeper). */
    @Volatile var shroud = false

    /** Whether the calendar is hidden, by the guest lock or by the phone's absence; true until the screen knows better. */
    @Volatile var idle = true
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashGuard.install(this)
        // Holds the panel on, and puts the system screen timeout back if a process died asleep.
        Sleeper.awake(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        setContent {
            // The panel is the only target: one dp is one panel pixel, so the
            // layout uses the mock-up's pixel measurements directly.
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1f)) {
                MirrorScreen()
            }
        }
    }

    // The hot corner exists only while something else is in front of the mirror.
    override fun onResume() {
        super.onResume()
        Foreground.mirror = true
        HotCorner.hide(this)
    }

    override fun onPause() {
        super.onPause()
        Foreground.mirror = false
    }

    override fun onStop() {
        super.onStop()
        HotCorner.show(this, ConfigStore(this).load().hotSpotHoldSec)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
