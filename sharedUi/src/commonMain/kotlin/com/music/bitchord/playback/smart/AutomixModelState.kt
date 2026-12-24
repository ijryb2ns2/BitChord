package com.music.bitchord.playback.smart

/**
 * The Automix model lifecycle, lifted into common so the settings row's
 * `when` is the original one — shape unchanged from the nested original.
 */
sealed interface AutomixModelState {
    data object Ready : State
    /** Not on disk, and nothing fetching them: Automix is off, or has not asked yet. */
    data object Missing : State
    data class Downloading(val fraction: Float) : State
    data object Failed : State
}
