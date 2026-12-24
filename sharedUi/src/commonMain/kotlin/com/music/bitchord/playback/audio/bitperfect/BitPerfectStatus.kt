package com.music.bitchord.playback.audio.bitperfect

/**
 * Bit-perfect output's published status, lifted into common so the settings
 * subtitle, the pipeline dialog, and the sink all speak one type — the shape
 * is unchanged from the original nested class.
 */
data class BitPerfectStatus(
    val active: Boolean = false,
    val driver: String? = null,
    val deviceName: String? = null,
    val sampleRateHz: Int = 0,
    val outputBits: Int = 0,
    val sourceBits: Int = 0,
    val sourceRateHz: Int = 0,
    /** False once any sample of the current track had to be rounded. */
    val exact: Boolean = true,
    /** Whether the active driver's bit-perfect mode was independently verified. */
    val verified: Boolean = false,
    /**
     * The DAC can't take this track as it is, so it is being converted to
     * the best format the DAC has. Never [exact]: check this one first.
     */
    val dacLimited: Boolean = false,
    /** Why the last attempt fell back to normal output, if it did. */
    val fallbackReason: String? = null,
)