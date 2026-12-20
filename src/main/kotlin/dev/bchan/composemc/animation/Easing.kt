package dev.bchan.composemc.animation

import kotlin.math.pow

enum class Easing(private val curve: (Double) -> Double) {
    LINEAR({ it }),
    CUBIC_IN({ it.pow(3) }),
    CUBIC_OUT({ 1 - (1 - it).pow(3) }),
    CUBIC_IN_OUT({ if (it < 0.5) 4 * it.pow(3) else 1 - (-2 * it + 2).pow(3) / 2 }),
    QUAD_IN_OUT({ if (it < 0.5) 8 * it.pow(4) else 1 - (-2 * it + 2).pow(4) / 2 });

    fun ease(factor: Double): Double = curve(factor)
}
