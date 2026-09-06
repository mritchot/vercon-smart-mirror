package me.ritchot.mirror

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Latin figures and labels. */
val PlexMono = FontFamily(
    Font(R.font.ibm_plex_mono_light, FontWeight.Light),
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
)

/** Japanese text: the variable font pinned to its light instance. */
@OptIn(ExperimentalTextApi::class)
val MPlusCode = FontFamily(
    Font(
        R.font.mplus1code_wght,
        FontWeight.Light,
        variationSettings = FontVariation.Settings(FontVariation.weight(300)),
    ),
)
