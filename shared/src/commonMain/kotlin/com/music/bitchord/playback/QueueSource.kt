package com.music.bitchord.playback

import com.music.bitchord.data.model.PlaybackSourceType

/**
 * Information about where a queue or track was started from in the UI.
 */
data class QueueSource(
    val title: String,
    val type: PlaybackSourceType,
    val id: String? = null,
)
