package com.music.bitchord.playback

import androidx.compose.runtime.Composable
import kotlin.concurrent.Volatile
import com.music.bitchord.data.model.QueueEntryIdentity
import com.music.bitchord.data.model.Song

/**
 * What the screen root asks of the playback engine: the state the player
 * draws with, and the transport and queue operations the controls, the
 * gestures and the menus fire. The Android side answers with the media3
 * controller and the app's queue extensions; the iOS side with its own
 * engine. Callers hold it exactly where the Android code held the
 * controller — nullable while the session is not bound, and every command
 * guarded the same way.
 */
interface Transport {
    /** State reads the root polls. */
    val isPlaying: Boolean
    val playWhenReady: Boolean
    val duration: Long
    val currentPosition: Long
    /** The current item as a song, converted once at the edge. */
    val currentSong: Song?
    /** Index of the current item in the queue, or -1. */
    val currentIndex: Int
    val mediaItemCount: Int
    val maxSeekToPreviousPosition: Long
    val repeatMode: Int
    fun songAt(index: Int): Song?
    fun hasPreviousMediaItem(): Boolean

    /** Transport controls. */
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun seekToNextMediaItem()
    fun seekToPrevious()

    /** Queue edits by index. */
    fun addMediaItem(index: Int, song: Song)
    fun addMediaItems(index: Int, songs: List<Song>)
    fun removeMediaItems(fromIndex: Int, toIndex: Int)
    fun moveMediaItem(fromIndex: Int, toIndex: Int)

    /** The app's queue, radio and version operations. */
    fun toggleAutoplay()
    fun toggleShuffle()
    suspend fun playBoundedContext(
        songs: List<Song>,
        startIndex: Int,
        source: QueueSource,
        continuationToken: String?,
        shuffle: Boolean,
    )
    suspend fun beginRadioQueue()
    suspend fun commitRadioQueue()
    fun setQueueDragActive(active: Boolean)
    suspend fun moveQueueEntryToUser(index: Int, song: Song): Boolean
    suspend fun replayFromHistory(index: Int, song: Song): Boolean
    suspend fun removeQueueItemWithUndo(index: Int, song: Song): Boolean
    suspend fun removeQueueEntriesWithUndo(entries: List<QueueEntryIdentity>): Boolean
    suspend fun clearUserQueueWithUndo(): Boolean
    suspend fun undoQueueEdit(token: String): Boolean
    suspend fun playSongs(songs: List<Song>, startIndex: Int)
    fun autoplaySectionStart(): Int
    fun upgradeQuality()
    fun revertToOriginal()
    fun swapToVersion(targetSong: Song)
}

/** The bound controller (null before the session connects) and its state. */
class TransportBinding(
    val controller: Transport?,
    val state: PlayerState,
)

/**
 * How a platform builds the binding — installed once at start, the way
 * [com.music.bitchord.ui.player.PlayerPlatform] installs its host: the app
 * supplies the engine it owns, the shared root only asks for one.
 */
object TransportPlatform {
    @Volatile
    var binding: @Composable () -> TransportBinding = { TransportBinding(null, PlayerState()) }
}

/** The binding for this composition, built by the installed platform. */
@Composable
fun rememberTransportBinding(): TransportBinding = TransportPlatform.binding()
