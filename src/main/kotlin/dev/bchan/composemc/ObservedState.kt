package dev.bchan.composemc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot

/**
 * Observe external data while this scene is visible; unchanged values do not invalidate Compose.
 * Use immutable values or copies of mutable Minecraft data. Zero samples on every rendered frame.
 */
@Composable
fun <T> rememberObservedState(
    intervalMillis: Long = 50L,
    equivalent: (T, T) -> Boolean = { previous, current -> previous == current },
    read: () -> T,
): State<T> {
    require(intervalMillis >= 0)
    val observations = LocalUiObservations.current
    val currentRead by rememberUpdatedState(read)
    val currentEquivalent by rememberUpdatedState(equivalent)
    val value = remember { mutableStateOf(Snapshot.withoutReadObservation(read)) }
    DisposableEffect(observations, intervalMillis) {
        val observation =
            observations.observe(intervalMillis) {
                val next = Snapshot.withoutReadObservation { currentRead() }
                if (!currentEquivalent(value.value, next)) value.value = next
            }
        onDispose { observation.close() }
    }
    return value
}

internal val LocalUiObservations =
    compositionLocalOf<UiObservations> {
        error("Observed state requires a Minecraft Compose scene")
    }

internal class UiObservations {
    private class Observation(val intervalNanos: Long, val read: () -> Unit) {
        var lastSample = 0L
    }

    private val observations = mutableListOf<Observation>()

    fun observe(intervalMillis: Long, read: () -> Unit): AutoCloseable {
        val observation = Observation(intervalMillis * 1_000_000L, read)
        observations += observation
        return AutoCloseable { observations -= observation }
    }

    fun sample(now: Long) {
        // Sampling cannot create or dispose composition effects.
        observations.forEach {
            if (now - it.lastSample >= it.intervalNanos) {
                it.lastSample = now
                it.read()
            }
        }
    }
}
