package com.music.bitchord.ui.haptics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.music.bitchord.data.nanoTime
import kotlin.concurrent.Volatile
import platform.CoreHaptics.CHHapticEngine
import platform.CoreHaptics.CHHapticEvent
import platform.CoreHaptics.CHHapticEventParameter
import platform.CoreHaptics.CHHapticEventTypeHapticTransient
import platform.CoreHaptics.CHHapticPattern
import platform.Foundation.NSLock

// CoreHaptics spells these two out as `static const` in the umbrella header,
// which the Kotlin/Native binding does not export. The values are Apple's:
// HapticIntensity = 0, HapticSharpness = 1 (CHHapticEvents.h).
private const val CHHapticEventParameterTypeHapticIntensity: UInt = 0u
private const val CHHapticEventParameterTypeHapticSharpness: UInt = 1u

/**
 * A handle on the device's Taptic Engine, obtained with [rememberHaptics].
 *
 * The iPhone's motor takes Core Haptics transients the way Android's takes
 * primitives: one event per beat of the rhythm below, timed exactly as the
 * vibrator would receive it. A device that cannot start an engine — a
 * simulator, an iPad — gets no handle, which is the same honest answer
 * Android's `hasVibrator()` probe gives.
 */
actual class Haptics {
    private val device: HapticDevice? by lazy { HapticDevice.of() }

    actual fun play(haptic: Haptic) {
        if (!HapticsSettings.enabled) return
        if (device?.play(haptic) == true) PlaybackHapticGate.mark()
    }

    actual fun playPlayback(haptic: Haptic) {
        if (!HapticsSettings.enabled) return
        // The player reports a state change after the control that caused it
        // has already buzzed. One haptic per action is the point; a second
        // arriving on top of the first feels like a defect.
        if (PlaybackHapticGate.recent()) return
        if (device?.play(haptic) == true) PlaybackHapticGate.mark()
    }
}

/** When the last haptic was played, so playback events can skip a duplicate. */
private object PlaybackHapticGate {
    private const val WINDOW_MS = 600L

    @Volatile private var lastAt = 0L

    fun mark() {
        lastAt = nanoTime() / 1_000_000L
    }

    fun recent(): Boolean = nanoTime() / 1_000_000L - lastAt < WINDOW_MS
}

@Composable
actual fun rememberHaptics(): Haptics = remember { Haptics() }

// ── The rhythms ───────────────────────────────────────────────────────────────
// Copied beat for beat from the Android implementation: same kinds, same
// scales, same gaps — the shape of each buzz is the product's, not the
// platform's.

private class Beat(val kind: Kind, val scale: Float, val gapMs: Long) {
    enum class Kind(
        /** Roughly how long the primitive itself lasts. */
        val pulseMs: Long,
        /** Its nominal amplitude, before [Beat.scale]. */
        val amplitude: Int,
    ) {
        Tick(8, 110),
        LowTick(10, 95),
        Click(14, 210),
    }
}

private fun rhythmOf(haptic: Haptic): List<Beat> = when (haptic) {
    Haptic.Tick -> listOf(Beat(Beat.Kind.Tick, 0.35f, 0))
    Haptic.Tap -> listOf(Beat(Beat.Kind.Click, 0.5f, 0))
    Haptic.Select -> listOf(
        Beat(Beat.Kind.Tick, 0.4f, 0),
        Beat(Beat.Kind.Click, 0.75f, 18),
    )
    Haptic.ToggleOn -> listOf(
        Beat(Beat.Kind.Tick, 0.4f, 0),
        Beat(Beat.Kind.Click, 0.9f, 14),
    )
    Haptic.ToggleOff -> listOf(
        Beat(Beat.Kind.Click, 0.75f, 0),
        Beat(Beat.Kind.Tick, 0.3f, 14),
    )
    Haptic.SkipNext -> listOf(
        Beat(Beat.Kind.Tick, 0.4f, 0),
        Beat(Beat.Kind.Tick, 0.55f, 16),
        Beat(Beat.Kind.Click, 0.7f, 16),
    )
    Haptic.SkipPrevious -> listOf(
        Beat(Beat.Kind.Click, 0.7f, 0),
        Beat(Beat.Kind.Tick, 0.55f, 16),
        Beat(Beat.Kind.Tick, 0.4f, 16),
    )
    Haptic.Resume -> listOf(
        Beat(Beat.Kind.LowTick, 0.5f, 0),
        Beat(Beat.Kind.Click, 0.85f, 22),
    )
    Haptic.Pause -> listOf(
        Beat(Beat.Kind.Click, 0.85f, 0),
        Beat(Beat.Kind.LowTick, 0.4f, 22),
    )
    Haptic.Expand -> listOf(
        Beat(Beat.Kind.Tick, 0.3f, 0),
        Beat(Beat.Kind.Tick, 0.45f, 12),
        Beat(Beat.Kind.Click, 0.6f, 12),
    )
    Haptic.Slam -> listOf(
        Beat(Beat.Kind.Click, 1f, 0),
        Beat(Beat.Kind.LowTick, 0.6f, 24),
    )
    // Softer than SkipNext and with a wider gap: the queue changing by itself
    // is information, not a control the listener just pressed.
    Haptic.TrackChange -> listOf(
        Beat(Beat.Kind.LowTick, 0.45f, 0),
        Beat(Beat.Kind.Click, 0.6f, 45),
    )
}

// ── The engine ────────────────────────────────────────────────────────────────

/**
 * One process-wide engine, resolved once: every [Haptic] compiles to a
 * [CHHapticPattern] of transient events on first use and is kept, so a tap
 * costs one pattern player, not one build.
 *
 * iOS has no system-wide touch-feedback switch to honour — the app's own
 * [HapticsSettings.enabled] is the only gate, which is also all the desktop
 * targets have.
 */
private class HapticDevice private constructor(private val engine: CHHapticEngine) {
    private val lock = NSLock()
    private val compiled = HashMap<Haptic, CHHapticPattern>()

    fun play(haptic: Haptic): Boolean {
        val pattern = synchronizedCompiled { haptic }
        val player = engine.createPlayerWithPattern(pattern, null) ?: return false
        player.startAtTime(0.0, null)
        return true
    }

    private fun synchronizedCompiled(haptic: Haptic): CHHapticPattern {
        lock.lock()
        try {
            compiled[haptic]?.let { return it }
            val pattern = compile(rhythmOf(haptic))
            compiled[haptic] = pattern
            return pattern
        } finally {
            lock.unlock()
        }
    }

    private fun compile(beats: List<Beat>): CHHapticPattern {
        val events = ArrayList<CHHapticEvent>(beats.size)
        var at = 0.0
        for (beat in beats) {
            at += beat.gapMs / 1_000.0
            // Amplitude maps the same 1–255 range Android scales down to 0–1;
            // sharpness separates a tick (crisp, light) from a click (firm).
            val intensity = ((beat.kind.amplitude / 255f) * beat.scale).coerceIn(0.05f, 1f)
            val sharpness = when (beat.kind) {
                Beat.Kind.Tick -> 0.85f
                Beat.Kind.LowTick -> 0.4f
                Beat.Kind.Click -> 1f
            }
            events += CHHapticEvent(
                eventType = CHHapticEventTypeHapticTransient,
                parameters = listOf(
                    CHHapticEventParameter(
                        parameterType = CHHapticEventParameterTypeHapticIntensity,
                        value = intensity,
                    ),
                    CHHapticEventParameter(
                        parameterType = CHHapticEventParameterTypeHapticSharpness,
                        value = sharpness,
                    ),
                ),
                relativeTime = at,
                duration = beat.kind.pulseMs / 1_000.0,
            )
        }
        return CHHapticPattern(events = events, parameters = emptyList(), error = null)
    }

    companion object {
        @Volatile
        private var instance: HapticDevice? = null

        private val probeLock = NSLock()

        @Volatile
        private var probed = false

        /** Null where there is no haptic engine, which is a legitimate answer. */
        fun of(): HapticDevice? {
            instance?.let { return it }
            if (probed) return instance
            probeLock.lock()
            try {
                if (probed) return instance
                probed = true
                instance = probe()
                return instance
            } finally {
                probeLock.unlock()
            }
        }

        private fun probe(): HapticDevice? {
            val engine = try {
                CHHapticEngine(error = null)
            } catch (_: Throwable) {
                return null
            }
            val started = try {
                engine.startAndReturnError(null)
            } catch (_: Throwable) {
                false
            }
            if (!started) return null
            return HapticDevice(engine)
        }
    }
}
