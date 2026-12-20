package dev.bchan.composemc.components

import androidx.compose.runtime.*
import java.awt.Color
import java.util.Locale

/** HSV retains the selected hue even when saturation or brightness is zero. */
class ColorPickerState(initial: Color, private val onChange: (Color) -> Unit = {}) {
    var color by mutableStateOf(initial)
        private set

    private val initialHsv = Color.RGBtoHSB(initial.red, initial.green, initial.blue, null)
    var hue by mutableFloatStateOf(initialHsv[0])
        private set

    var saturation by mutableFloatStateOf(initialHsv[1])
        private set

    var brightness by mutableFloatStateOf(initialHsv[2])
        private set

    val hex: String
        get() =
            String.format(
                Locale.ROOT,
                "%02X%02X%02X%02X",
                color.red,
                color.green,
                color.blue,
                color.alpha,
            )

    fun hsv(h: Float = hue, s: Float = saturation, v: Float = brightness) {
        hue = h.coerceIn(0f, 1f)
        saturation = s.coerceIn(0f, 1f)
        brightness = v.coerceIn(0f, 1f)
        val rgb = Color.getHSBColor(hue, saturation, brightness)
        publish(Color(rgb.red, rgb.green, rgb.blue, color.alpha))
    }

    fun rgba(value: Color) {
        sync(value)
        onChange(value)
    }

    /** Accept a parent update without issuing another change request. */
    internal fun sync(value: Color) {
        if (color == value) return
        val hsv = Color.RGBtoHSB(value.red, value.green, value.blue, null)
        if (hsv[1] > 0f && hsv[2] > 0f) hue = hsv[0]
        saturation = hsv[1]
        brightness = hsv[2]
        color = value
    }

    fun channel(index: Int, value: Int) {
        val channels = intArrayOf(color.red, color.green, color.blue, color.alpha)
        require(index in channels.indices)
        channels[index] = value.coerceIn(0, 255)
        rgba(Color(channels[0], channels[1], channels[2], channels[3]))
    }

    fun hex(value: String): Boolean {
        val digits = value.trim().removePrefix("#")
        if (digits.length != 6 && digits.length != 8) return false
        if (digits.any { it.digitToIntOrNull(16) == null }) return false
        val parsed = digits.toLongOrNull(16) ?: return false
        val rgba = if (digits.length == 6) (parsed shl 8) or color.alpha.toLong() else parsed
        rgba(
            Color(
                (rgba shr 24).toInt() and 255,
                (rgba shr 16).toInt() and 255,
                (rgba shr 8).toInt() and 255,
                rgba.toInt() and 255,
            )
        )
        return true
    }

    private fun publish(value: Color) {
        color = value
        onChange(value)
    }
}
