package me.ritchot.mirror

import androidx.compose.ui.graphics.Color
import java.time.ZonedDateTime

class Palette(val hi: Color, val fg: Color, val dim: Color, val faint: Color, val rule: Color, val box: Color)

val DayPalette = Palette(
    hi = Color(0xFFEFE9DA),
    fg = Color(0xFFD9D2C0),
    dim = Color(0x9ED9D2C0),
    faint = Color(0x66D9D2C0),
    rule = Color(0x38D9D2C0),
    box = Color(0x8CD9D2C0),
)

// A step deeper than the mock's brick red, at my request on the glass.
val NightPalette = Palette(
    hi = Color(0xFFA6341F),
    fg = Color(0xFF8A2C1B),
    dim = Color(0x8CA6341F),
    faint = Color(0x66A6341F),
    rule = Color(0x38A6341F),
    box = Color(0x8CA6341F),
)

data class Greeting(val kana: String, val english: String)

/** Night follows the configured window; the day bands are fixed at 11:00 and 17:00. */
fun greetingFor(t: ZonedDateTime, c: ConfigValues): Greeting = when {
    isNight(t, c) -> Greeting("おやすみ", "GOOD NIGHT")
    t.hour < 11 -> Greeting("おはよう", "GOOD MORNING")
    t.hour < 17 -> Greeting("こんにちは", "GOOD AFTERNOON")
    else -> Greeting("こんばんは", "GOOD EVENING")
}
