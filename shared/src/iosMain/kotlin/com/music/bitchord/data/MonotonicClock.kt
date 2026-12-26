package com.music.bitchord.data

import kotlin.time.TimeSource

/** Milliseconds on a monotonic clock, from Kotlin/Native's monotonic source. */
object MonotonicClock {

    private val origin = TimeSource.Monotonic.markNow()

    @Volatile
    var nowMs: () -> Long = { origin.elapsedNow().inWholeMilliseconds }
}
