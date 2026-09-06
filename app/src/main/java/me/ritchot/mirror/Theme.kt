package me.ritchot.mirror

import androidx.compose.ui.graphics.Color
import java.time.LocalTime

class Palette(val hi: Color, val fg: Color, val dim: Color, val faint: Color, val rule: Color)

val DayPalette = Palette(
    hi = Color(0xFFEFE9DA),
    fg = Color(0xFFD9D2C0),
    dim = Color(0x9ED9D2C0),
    faint = Color(0x66D9D2C0),
    rule = Color(0x38D9D2C0),
)

val NightPalette = Palette(
    hi = Color(0xFFB5462F),
    fg = Color(0xFF9A3C29),
    dim = Color(0x8CB5462F),
    faint = Color(0x66B5462F),
    rule = Color(0x38B5462F),
)

val NIGHT_START: LocalTime = LocalTime.of(21, 0)
val NIGHT_END: LocalTime = LocalTime.of(6, 45)

fun isNight(t: LocalTime): Boolean = !t.isBefore(NIGHT_START) || t.isBefore(NIGHT_END)

class Greeting(val kana: String, val english: String)

/** Time bands: morning 06:45, afternoon 11:00, evening 17:00, night 21:00. */
fun greetingFor(t: LocalTime): Greeting = when {
    t.isBefore(NIGHT_END) -> Greeting("おやすみ", "GOOD NIGHT")
    t.isBefore(LocalTime.of(11, 0)) -> Greeting("おはよう", "GOOD MORNING")
    t.isBefore(LocalTime.of(17, 0)) -> Greeting("こんにちは", "GOOD AFTERNOON")
    t.isBefore(NIGHT_START) -> Greeting("こんばんは", "GOOD EVENING")
    else -> Greeting("おやすみ", "GOOD NIGHT")
}
