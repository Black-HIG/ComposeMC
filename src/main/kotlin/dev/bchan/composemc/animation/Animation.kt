package dev.bchan.composemc.animation

class Animation(
    initial: Boolean = false,
    var length: Float,
    var easing: Easing = Easing.LINEAR,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var last = 0L
    private var currentState = initial
    var state: Boolean
        get() = currentState
        set(value) {
            last = (now() - (if (value) factor else 1 - factor) * length).toLong()
            currentState = value
        }

    val factor: Double
        get() = easing.ease(linearFactor)

    val linearFactor: Double
        get() =
            (if (state) (now() - last) / length else 1 - (now() - last) / length)
                .toDouble()
                .coerceIn(0.0, 1.0)

    val isFinished: Boolean
        get() = if (state) factor == 1.0 else factor == 0.0
}
