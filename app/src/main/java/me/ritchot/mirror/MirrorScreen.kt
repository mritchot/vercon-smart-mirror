package me.ritchot.mirror

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale

private const val MAINTENANCE_TAPS = 13

private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val YMD: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd")

@Composable
fun MirrorScreen() {
    val now by rememberNow()
    val weather by rememberWeather()
    val time = now.toLocalTime()
    val night = isNight(time)
    val p = if (night) NightPalette else DayPalette
    val greeting = greetingFor(time)

    NightBrightness(night)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Label(now.format(HHMM), size = 176, weight = FontWeight.Light, color = p.hi, spacing = -4,
            modifier = Modifier.offset(96.dp, 72.dp).maintenanceTaps())

        Row(Modifier.offset(96.dp, 264.dp)) {
            Label(now.format(YMD), size = 44, weight = FontWeight.Light, color = p.fg, spacing = 2,
                modifier = Modifier.alignByBaseline())
            Spacer(Modifier.width(24.dp))
            Label(now.dayOfWeek.getDisplayName(JavaTextStyle.SHORT, Locale.ENGLISH).uppercase(Locale.ENGLISH),
                size = 22, color = p.dim, spacing = 7, modifier = Modifier.alignByBaseline())
        }

        Rule(p, top = 348)

        weather?.let { w ->
            Row(Modifier.offset(96.dp, 384.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("${w.temp}°", size = 96, weight = FontWeight.Light, color = p.hi, spacing = -2)
                Spacer(Modifier.width(32.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Label("${w.cond} ${w.kana}", size = 26, color = p.fg, spacing = 5)
                    Label("H ${w.hi}° / L ${w.lo}° · SINGAPORE", size = 22, color = p.dim, spacing = 5)
                }
            }
        }

        Rule(p, top = 520)

        VerticalGreeting(greeting, night, p, Modifier.offset(800.dp, 72.dp))
    }
}

@Composable
private fun Label(
    text: String,
    size: Int,
    color: Color,
    spacing: Int = 0,
    weight: FontWeight = FontWeight.Normal,
    family: FontFamily = PlexMono,
    modifier: Modifier = Modifier,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            fontFamily = family,
            fontWeight = weight,
            fontSize = size.sp,
            lineHeight = size.sp,
            letterSpacing = spacing.sp,
            color = color,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
        ),
    )
}

@Composable
private fun Rule(p: Palette, top: Int) {
    Box(Modifier.offset(96.dp, top.dp).width(620.dp).height(1.dp).background(p.rule))
}

@Composable
private fun VerticalGreeting(g: Greeting, night: Boolean, p: Palette, modifier: Modifier) {
    val subline = g.english + " · " + if (night) "夜間モード" else "接続確立"
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            g.kana.forEach { ch ->
                Label(ch.toString(), size = 60, weight = FontWeight.Light, color = p.hi, family = MPlusCode)
            }
        }
        Label(subline, size = 20, color = p.dim, spacing = 6,
            modifier = Modifier.padding(top = 4.dp).rotatedClockwise())
    }
}

/** Lays the content out rotated a quarter turn clockwise, reading top to bottom. */
private fun Modifier.rotatedClockwise(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        Constraints(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = constraints.maxHeight),
    )
    layout(placeable.height, placeable.width) {
        placeable.placeWithLayer(
            x = -(placeable.width - placeable.height) / 2,
            y = (placeable.width - placeable.height) / 2,
        ) { rotationZ = 90f }
    }
}

/**
 * Thirteen quick taps on the clock open Android Settings. With the stock
 * launcher disabled this is the only on-glass route to Developer options if
 * wireless debugging drops after a reboot. Thirteen keeps guests out of it.
 */
@Composable
private fun Modifier.maintenanceTaps(): Modifier {
    val context = LocalContext.current
    var taps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }
    return pointerInput(Unit) {
        detectTapGestures(onTap = {
            val t = System.currentTimeMillis()
            taps = if (t - lastTap < 1500L) taps + 1 else 1
            lastTap = t
            if (taps >= MAINTENANCE_TAPS) {
                taps = 0
                openSettings(context)
            }
        })
    }
}

private fun openSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}

/** Dims the panel at night. The HOME window is always in front, so no settings permission is needed. */
@Composable
private fun NightBrightness(night: Boolean) {
    val activity = LocalContext.current as? Activity
    LaunchedEffect(night, activity) {
        val window = activity?.window ?: return@LaunchedEffect
        val params = window.attributes
        params.screenBrightness = if (night) 0.35f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = params
    }
}
