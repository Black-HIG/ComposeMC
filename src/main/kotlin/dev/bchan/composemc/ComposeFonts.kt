package dev.bchan.composemc

import androidx.compose.ui.text.font.FontFamily
import dev.bchan.composemc.internal.platform.BundledFonts

/** Default bundled M PLUS 2 family for ComposeMC application UI. */
object ComposeFonts {
    /** Regular, Medium, SemiBold and Bold M PLUS 2 faces bundled with ComposeMC. */
    val defaultFamily: FontFamily
        get() = BundledFonts.composeFamily
}
