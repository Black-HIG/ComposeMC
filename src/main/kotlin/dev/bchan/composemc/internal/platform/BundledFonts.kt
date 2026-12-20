package dev.bchan.composemc.internal.platform

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

internal object BundledFonts {
    const val REGULAR = "assets/composemc/font/mplus2-regular.ttf"
    const val MEDIUM = "assets/composemc/font/mplus2-medium.ttf"
    const val SEMI_BOLD = "assets/composemc/font/mplus2-semibold.ttf"
    const val BOLD = "assets/composemc/font/mplus2-bold.ttf"

    val composeFamily =
        FontFamily(
            Font(REGULAR, FontWeight.Normal),
            Font(MEDIUM, FontWeight.Medium),
            Font(SEMI_BOLD, FontWeight.SemiBold),
            Font(BOLD, FontWeight.Bold),
        )
}
