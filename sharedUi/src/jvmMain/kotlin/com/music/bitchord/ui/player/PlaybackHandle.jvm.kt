package com.music.bitchord.ui.player

/** The desktop's root keeps its own engine; the shared root's handle stands empty. */
actual fun createPlaybackHandle(): PlaybackHandle = NoopPlaybackHandle
