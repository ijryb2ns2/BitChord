package com.music.bitchord.ui.player

import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.PlaybackPosition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The transport surface the shared root drives: a queue and the engine under
 * it, read back as flows the mini player and the full player draw from.
 *
 * Android and desktop keep their own engines behind their own roots; this is
 * the seam the iOS root shares with them, answered here by the platform warp
 * of [createPlaybackHandle]. The no-op answer stands in where a platform's
 * root does not use it, so the shared root compiles everywhere it is drawn.
 */
interface PlaybackHandle {

    /** The playhead, ticked by the engine; read only where it is drawn. */
    val position: PlaybackPosition

    val currentSong: StateFlow<Song?>
    val isPlaying: StateFlow<Boolean>
    val isLoading: StateFlow<Boolean>
    val queue: StateFlow<List<Song>>
    val queueIndex: StateFlow<Int>
    val durationMs: StateFlow<Long>

    /** Shuffle, in the player's own terms: off, the whole queue, one track. */
    val shuffleEnabled: StateFlow<Boolean>
    val repeatMode: StateFlow<Int>
    val autoplayEnabled: StateFlow<Boolean>

    fun playQueue(songs: List<Song>, startIndex: Int)
    fun togglePlayPause()
    fun next()
    fun previous()
    fun seek(ms: Long)
    fun seekFraction(fraction: Float)
    fun jumpTo(index: Int)
    fun removeFromQueue(index: Int)
    fun moveInQueue(from: Int, to: Int)
    fun clearQueue()
    fun toggleShuffle()
    fun cycleRepeat()
    fun toggleAutoplay()

    /** Whether [previous] would restart this track instead of going back. */
    fun previousRestarts(): Boolean

    /** The heart: optimistic, rolled back when the account refuses it. */
    fun toggleLike(song: Song)

    /** Insert [song] right after the current track. Default: unsupported here. */
    fun playNext(song: Song) {}

    /** Append [song] to the queue. Default: unsupported here. */
    fun addToQueue(song: Song) {}
}

/** The platform's [PlaybackHandle]: the AVPlayer controller on iOS. */
expect fun createPlaybackHandle(): PlaybackHandle

/** Stands in on platforms whose root keeps its own engine. */
internal object NoopPlaybackHandle : PlaybackHandle {

    override val position: PlaybackPosition = PlaybackPosition()
    override val currentSong: StateFlow<Song?> = MutableStateFlow(null)
    override val isPlaying: StateFlow<Boolean> = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = MutableStateFlow(false)
    override val queue: StateFlow<List<Song>> = MutableStateFlow(emptyList())
    override val queueIndex: StateFlow<Int> = MutableStateFlow(-1)
    override val durationMs: StateFlow<Long> = MutableStateFlow(0L)
    override val shuffleEnabled: StateFlow<Boolean> = MutableStateFlow(false)
    override val repeatMode: StateFlow<Int> = MutableStateFlow(0)
    override val autoplayEnabled: StateFlow<Boolean> = MutableStateFlow(true)

    override fun playQueue(songs: List<Song>, startIndex: Int) = Unit
    override fun togglePlayPause() = Unit
    override fun next() = Unit
    override fun previous() = Unit
    override fun seek(ms: Long) = Unit
    override fun seekFraction(fraction: Float) = Unit
    override fun jumpTo(index: Int) = Unit
    override fun removeFromQueue(index: Int) = Unit
    override fun moveInQueue(from: Int, to: Int) = Unit
    override fun clearQueue() = Unit
    override fun toggleShuffle() = Unit
    override fun cycleRepeat() = Unit
    override fun toggleAutoplay() = Unit
    override fun previousRestarts(): Boolean = false
    override fun toggleLike(song: Song) = Unit
}
