@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.bitchord.ui.haptics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.music.bitchord.data.nanoTime
import kotlin.concurrent.Volatile
import platform.CoreHaptics.CHHapticEngine
import platform.CoreHaptics.CHHapticEvent
import platform.CoreHaptics.CHHapticEventParameter
import platform.CoreHaptics.CHHapticEventParameterIDHapticIntensity
import platform.CoreHaptics.CHHapticEventParameterIDHapticSharpness
import platform.CoreHaptics.CHHapticEventTypeHapticTransient
import platform.CoreHaptics.CHHapticPattern
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.ptr
import kotlinx.cinterop.memScoped
import platform.Foundation.NSError
import platform.Foundation.NSLock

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

    init {
        // The system can stop the engine under us (another audio session,
        // the motor being reserved elsewhere). Without these handlers the
        // next pattern player raises inside startAtTime: — and an ObjC
        // exception crossing Kotlin frames aborts the process, which is
        // exactly the mid-use crash this device once caused on player taps.
        engine.resetHandler = { restart() }
        engine.stoppedHandler = { restart() }
    }

    private fun restart() {
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            engine.startAndReturnError(error.ptr)
        }
    }

    fun play(haptic: Haptic): Boolean {
        val pattern = synchronizedCompiled(haptic)
        // Every call carries a real error out-param: with a nil one, a
        // stopped engine raises instead of returning NO, and that raise
        // cannot be caught from Kotlin. A failed start is not fatal — the
        // player creation/start below simply comes back false.
        return runCatching {
            memScoped {
                val error = alloc<ObjCObjectVar<NSError?>>()
                engine.startAndReturnError(error.ptr)
                val player = engine.createPlayerWithPattern(pattern, error.ptr) ?: return@memScoped false
                player.startAtTime(0.0, error.ptr)
            }
        }.getOrDefault(false)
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
                        parameterID = CHHapticEventParameterIDHapticIntensity,
                        value = intensity,
                    ),
                    CHHapticEventParameter(
                        parameterID = CHHapticEventParameterIDHapticSharpness,
                        value = sharpness,
                    ),
                ),
                relativeTime = at,
                duration = beat.kind.pulseMs / 1_000.0,
            )
        }
        return CHHapticPattern(events = events, parameters = emptyList<Any?>(), error = null)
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
            // No motor, no engine: iPads report no haptics support, and
            // creating one anyway only buys an exception later. (The
            // try/catch that used to guard this could not catch ObjC
            // exceptions at all — they terminate the process instead.)
            if (!runCatching { CHHapticEngine.capabilitiesForHardware().supportsHaptics }.getOrDefault(false)) {
                return null
            }
            val engine = memScoped {
                val error = alloc<ObjCObjectVar<NSError?>>()
                CHHapticEngine(andReturnError = error.ptr)
            } ?: return null
            val started = memScoped {
                val error = alloc<ObjCObjectVar<NSError?>>()
                engine.startAndReturnError(error.ptr)
            }
            if (!started) return null
            return HapticDevice(engine)
        }
    }
}
