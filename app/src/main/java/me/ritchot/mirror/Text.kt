package me.ritchot.mirror

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp

/** The column every block shares: rules, rows, and the weather line stay inside it. */
const val COLUMN = 684

fun labelStyle(
    size: Int,
    color: Color,
    spacing: Float = 0f,
    weight: FontWeight = FontWeight.Normal,
    family: FontFamily = PlexMono,
): TextStyle = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = size.sp,
    letterSpacing = spacing.sp,
    color = color,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

@Composable
fun Label(
    text: String,
    size: Int,
    color: Color,
    spacing: Float = 0f,
    weight: FontWeight = FontWeight.Normal,
    family: FontFamily = PlexMono,
    modifier: Modifier = Modifier,
    ellipsis: Boolean = false,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = labelStyle(size, color, spacing, weight, family),
        maxLines = 1,
        overflow = if (ellipsis) TextOverflow.Ellipsis else TextOverflow.Clip,
    )
}
