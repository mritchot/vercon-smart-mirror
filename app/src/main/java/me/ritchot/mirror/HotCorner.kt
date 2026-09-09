package me.ritchot.mirror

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
 * A faint mark in the bottom-right corner that exists only while another app
 * is in front of the mirror. Holding it for [HOLD_MS] opens a strip with
 * HOME, INTERCOM, and SETTINGS, the way off any screen the panel has no button
 * for. Needs the overlay app-op the intercom watcher already uses.
 */
object HotCorner {
    private const val HOLD_MS = 5_000L
    private const val STRIP_MS = 10_000L
    private const val CORNER_PX = 96
    private var view: View? = null
    private val handler = Handler(Looper.getMainLooper())

    fun show(context: Context) {
        val app = context.applicationContext
        if (view != null || !Settings.canDrawOverlays(app)) return
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val root = FrameLayout(app)
        root.addView(corner(app, root, wm))
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.BOTTOM or Gravity.END }
        try {
            wm.addView(root, params)
            view = root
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
    }

    private fun corner(app: Context, root: FrameLayout, wm: WindowManager): View {
        val target = FrameLayout(app)
        target.layoutParams = FrameLayout.LayoutParams(CORNER_PX, CORNER_PX)
        val dot = View(app)
        dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x66D9D2C0) }
        target.addView(dot, FrameLayout.LayoutParams(10, 10).apply { gravity = Gravity.BOTTOM or Gravity.END; setMargins(0, 0, 18, 18) })
        val open = Runnable { strip(app, root, wm) }
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> handler.postDelayed(open, HOLD_MS)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(open)
            }
            true
        }
        return target
    }

    private fun strip(app: Context, root: FrameLayout, wm: WindowManager) {
        root.removeAllViews()
        val row = LinearLayout(app)
        row.orientation = LinearLayout.HORIZONTAL
        row.setBackgroundColor(0xE6000000.toInt())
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
            t.setOnClickListener { collapse(app, root, wm); action() }
            row.addView(t, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 96))
        }
        button("HOME · 戻る") { Apps.home(app) }
        button("INTERCOM") { Apps.intercom(app) }
        button("SETTINGS · 設定") { Apps.settings(app) }
        root.addView(row)
        handler.postDelayed({ collapse(app, root, wm) }, STRIP_MS)
    }

    private fun collapse(app: Context, root: FrameLayout, wm: WindowManager) {
        handler.removeCallbacksAndMessages(null)
        if (view !== root) return
        root.removeAllViews()
        root.addView(corner(app, root, wm))
    }
}
