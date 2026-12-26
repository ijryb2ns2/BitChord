package com.music.bitchord.playback.smart

/**
 * The Automix model lifecycle, lifted into common so the settings row's
 * `when` is the original one — shape unchanged from the nested original.
 */
sealed interface AutomixModelState {
    data object Ready : AutomixModelState
    /** Not on disk, and nothing fetching them: Automix is off, or has not asked yet. */
    data object Missing : AutomixModelState
    data class Downloading(val fraction: Float) : AutomixModelState
    /** The fetch failed; [reason] is the short cause the settings row can show as-is. */
    data class Failed(val reason: String? = null) : AutomixModelState
}
