package mirror.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat

/** Ways off the mirror and back, shared by the hot corner and the config panel. */
object Apps {
    fun home(context: Context) = start(context, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    fun intercom(context: Context) = start(context, context.packageManager.getLaunchIntentForPackage(Intercom.PACKAGE))
    fun settings(context: Context) = start(context, Intent(Settings.ACTION_SETTINGS))

    private fun start(context: Context, intent: Intent?) {
        if (intent == null) { Log.w("Mirror", "apps: nothing to open"); return }
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w("Mirror", "apps: could not open ${intent.component ?: intent.action}: ${e.message}")
        }
    }
}

/**
 * A faint mark at the middle of the top edge that exists only while another app
 * is in front of the mirror. Holding it for the config panel's TOP EDGE seconds
 * opens a strip with HOME, INTERCOM, and SETTINGS, the way off any screen the
 * panel has no button for. INTERCOM needs an intercom app. SETTINGS is left out while
 * the mirror is locked or idle, because Android's settings can stop this app. Needs the
 * overlay app-op the intercom watcher already uses.
 */
// The overlay view is built on the application context and removed in hide(), so it cannot outlive the process.
@SuppressLint("StaticFieldLeak")
object HotCorner {
    private var holdMs = 5_000L
    private const val STRIP_MS = 10_000L
    private const val CORNER_PX = 96
    /** The strip matches the intercom app's own top banner: full width, this tall. */
    private const val BANNER_PX = 92
    private var view: View? = null
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())

    /** [holdSec] at zero keeps the spot off the glass. */
    fun show(context: Context, holdSec: Int) {
        val app = context.applicationContext
        if (view != null || holdSec <= 0 || !Settings.canDrawOverlays(app)) return
        holdMs = holdSec * 1000L
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val root = FrameLayout(app)
        root.addView(corner(app, root, wm))
        val lp = WindowManager.LayoutParams(
            CORNER_PX, CORNER_PX,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL }
        try {
            wm.addView(root, lp)
            view = root
            params = lp
        } catch (e: Exception) {
            Log.w("Mirror", "hot corner: ${e.message}")
        }
    }

    fun hide(context: Context) {
        val v = view ?: return
        handler.removeCallbacksAndMessages(null)
        try {
            (context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v)
        } catch (_: Exception) {
        }
        view = null
        params = null
    }

    // The hold is the only gesture; no click and no accessibility service reaches the glass.
    @SuppressLint("ClickableViewAccessibility")
    private fun corner(app: Context, root: FrameLayout, wm: WindowManager): View {
        val target = FrameLayout(app)
        target.layoutParams = FrameLayout.LayoutParams(CORNER_PX, CORNER_PX).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL }
        val dot = View(app)
        dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x66D9D2C0) }
        target.addView(dot, FrameLayout.LayoutParams(10, 10).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; setMargins(0, 18, 0, 0) })
        val open = Runnable { strip(app, root, wm) }
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Grow the window to the bar's size now, so the strip is tappable the
                    // instant it appears; a released hold shrinks it back.
                    resize(root, wm, WindowManager.LayoutParams.MATCH_PARENT, BANNER_PX)
                    handler.postDelayed(open, holdMs)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(open)
                    if (root.childCount == 1 && root.getChildAt(0) === target) resize(root, wm, CORNER_PX, CORNER_PX)
                }
            }
            true
        }
        return target
    }

    private fun strip(app: Context, root: FrameLayout, wm: WindowManager) {
        root.removeAllViews()
        val row = LinearLayout(app)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER
        row.setBackgroundColor(0xFF080808.toInt())
        row.setPadding(24, 0, 24, 0)
        val font = ResourcesCompat.getFont(app, R.font.ibm_plex_mono_regular)
        fun button(text: String, action: () -> Unit) {
            val t = TextView(app)
            t.text = text
            t.typeface = font
            t.textSize = 20f / app.resources.displayMetrics.scaledDensity // 20 px on this panel
            t.letterSpacing = 0.2f
            t.isSingleLine = true
            t.setTextColor(Color.parseColor("#EFE9DA"))
            t.setPadding(28, 0, 28, 0)
            t.gravity = Gravity.CENTER
            t.setOnClickListener { Log.i("Mirror", "hot corner: $text"); collapse(app, root, wm); action() }
            row.addView(t, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, BANNER_PX))
        }
        button("HOME · 戻る") { Apps.home(app) }
        if (Intercom.configured) button("INTERCOM · インターホン") { Apps.intercom(app) }
        if (!Foreground.idle) button("SETTINGS · 設定") { if (!Foreground.idle) Apps.settings(app) }
        root.addView(row, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, BANNER_PX))
        resize(root, wm, WindowManager.LayoutParams.MATCH_PARENT, BANNER_PX)
        Log.i("Mirror", "hot corner: strip open")
        handler.postDelayed({ collapse(app, root, wm) }, STRIP_MS)
    }

    private fun collapse(app: Context, root: FrameLayout, wm: WindowManager) {
        handler.removeCallbacksAndMessages(null)
        if (view !== root) return
        Log.i("Mirror", "hot corner: strip closed")
        root.removeAllViews()
        root.addView(corner(app, root, wm))
        resize(root, wm, CORNER_PX, CORNER_PX)
    }

    private fun resize(root: FrameLayout, wm: WindowManager, width: Int, height: Int) {
        val lp = params ?: return
        if (lp.width == width && lp.height == height) return
        lp.width = width
        lp.height = height
        try {
            wm.updateViewLayout(root, lp)
        } catch (e: Exception) {
            Log.w("Mirror", "hot corner resize: ${e.message}")
        }
    }
}
