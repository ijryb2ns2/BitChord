@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.bitchord.ui.player

import com.music.bitchord.data.LikeState
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.innertube.InnerTubeXResolver
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.durationMillis
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.PlaybackPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.rate
import platform.AVFAudio.setActive
import platform.AVFoundation.addPeriodicTimeObserverForInterval
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.status
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.darwin.dispatch_get_main_queue
import kotlin.concurrent.Volatile
import kotlin.random.Random

/** The iOS root's handle: [IosPlayback] over AVPlayer. */
actual fun createPlaybackHandle(): PlaybackHandle = IosPlayback

/**
 * The audio engine under [IosPlayback]: one AVPlayer, its quarterly playhead
 * tick, and the end-of-item signal. Resolving a stream is the controller's
 * business; this only plays what it is handed, headers and all — the asset's
 * HTTP headers are the identity InnerTubeX minted the URL for.
 */
internal class IosAudioEngine(
    private val onEnded: () -> Unit,
    private val onTick: (positionMs: Long, durationMs: Long, playing: Boolean, ready: Boolean) -> Unit,
) {

    private val player = AVPlayer()

    // Retained: releasing the token unregisters the observer.
    private var observerToken: Any? = null

    init {
        observerToken = player.addPeriodicTimeObserverForInterval(
            CMTimeMakeWithSeconds(0.25, 600), dispatch_get_main_queue(),
        ) { _ ->
            val item = player.currentItem
            val posSeconds = CMTimeGetSeconds(player.currentTime())
            val durSeconds = item?.let { CMTimeGetSeconds(it.duration) } ?: Double.NaN
            onTick(
                if (posSeconds.isFinite()) (posSeconds * 1000.0).toLong() else 0L,
                if (durSeconds.isFinite() && durSeconds > 0) (durSeconds * 1000.0).toLong() else 0L,
                player.rate != 0f,
                item?.status == AVPlayerItemStatusReadyToPlay,
            )
        }
        NSNotificationCenter.defaultCenter.addObserverForName(
            AVPlayerItemDidPlayToEndTimeNotification, null, null,
        ) { _ -> onEnded() }
    }

    @Volatile
    private var loadFailed = false

    fun load(url: String, headers: Map<String, String>) {
        loadFailed = false
        val nsUrl = NSURL.URLWithString(url)
        if (nsUrl == null) {
            loadFailed = true
            TrackLog.w("BitChord", "IosPlayback: stream URL would not parse", about = url.take(80))
            return
        }
        val asset = AVURLAsset(nsUrl, mapOf<Any?, Any?>("AVURLAssetHTTPHeaderFieldsKey" to headers))
        player.replaceCurrentItemWithPlayerItem(AVPlayerItem(asset))
    }

    /** Whether the current item reached ReadyToPlay. */
    fun ready(): Boolean = player.currentItem?.status == AVPlayerItemStatusReadyToPlay

    /** Whether the current item failed outright: unparseable URL, refused headers, undecodable format. */
    fun failed(): Boolean =
        loadFailed || player.currentItem?.status == AVPlayerItemStatusFailed

    fun play() = player.play()

    fun pause() = player.pause()

    fun seekMs(ms: Long) {
        player.seekToTime(CMTimeMakeWithSeconds(ms / 1000.0, 600))
    }

    fun clearItem() {
        loadFailed = false
        player.replaceCurrentItemWithPlayerItem(null)
    }
}

/**
 * The music video's picture player: a second AVPlayer showing the video-only
 * stream over the audio playing itself, the way the web player's video deck
 * does. One instance for the whole app; surfaces draw it through
 * [IosPlayerHost.MusicVideo].
 */
internal object IosVideoPlayer {

    val player = AVPlayer()

    private var loadedId: String? = null

    @Volatile
    private var ready: Boolean = false

    val aspect = MutableStateFlow(0f)

    fun isReadyFor(videoId: String): Boolean = loadedId == videoId && ready

    fun loadFor(videoId: String, scope: CoroutineScope) {
        if (videoId == loadedId) return
        loadedId = videoId
        ready = false
        scope.launch {
            val stream = try {
                InnerTubeXResolver.extractVideo(videoId, 720)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                TrackLog.w("BitChord", "IosPlayback: no picture for $videoId: ${e.message}", about = videoId)
                null
            } ?: return@launch
            if (loadedId != videoId) return@launch
            val nsUrl = NSURL.URLWithString(stream.url) ?: return@launch
            val asset = AVURLAsset(nsUrl, mapOf<Any?, Any?>("AVURLAssetHTTPHeaderFieldsKey" to stream.headers))
            player.replaceCurrentItemWithPlayerItem(AVPlayerItem(asset))
            aspect.value = stream.aspect
            while (loadedId == videoId && !ready) {
                if (player.currentItem?.status == AVPlayerItemStatusReadyToPlay) {
                    ready = true
                } else {
                    delay(250)
                }
            }
        }
    }

    fun setPlaying(playing: Boolean) {
        if (playing) player.play() else player.pause()
    }

    fun clear() {
        loadedId = null
        ready = false
        aspect.value = 0f
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
    }
}

/**
 * Where InnerTubeX's remote player config is remembered on iOS: the standard
 * user defaults, the same store the settings wave keeps its prefs in.
 */
internal object IosPlayerConfigStore : InnerTubeXResolver.ConfigStore {

    private val defaults = NSUserDefaults.standardUserDefaults

    override fun getString(key: String): String? = defaults.stringForKey(key)

    // Stored as strings: the long accessors are not both bound in this
    // platform library, and the config values are small.
    override fun getLong(key: String): Long? = defaults.stringForKey(key)?.toLongOrNull()

    override fun putString(key: String, value: String) {
        defaults.setObject(value, key)
    }

    override fun putLong(key: String, value: Long) {
        defaults.setObject(value.toString(), key)
    }
}

/**
 * The iOS playback controller: the queue, the order it plays in, and the
 * stream asks behind each track change.
 *
 * Streams come from InnerTubeX — the same worked-out client catalog the
 * phone resolves through, on the Darwin transport — asked at the quality the
 * settings name, with a second ask in AAC and a third named at the visionOS
 * client before the track is given up on. Addon sources are not ported yet,
 * so YouTube's own catalogue is the one ladder here; a track none of the
 * three asks can serve is skipped like any other unplayable row.
 *
 * A music video plays its audio through this engine either way. Its picture,
 * when [PlayerHost.showsMusicVideoPicture] lets it show, rides
 * [IosVideoPlayer]; under "Replace music videos with tracks" the picture
 * never loads and the video is heard as its song.
 */
internal object IosPlayback : PlaybackHandle {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override val position: PlaybackPosition = PlaybackPosition()

    private val _currentSong = MutableStateFlow<Song?>(null)
    override val currentSong: StateFlow<Song?> = _currentSong

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading

    private val _queue = MutableStateFlow<List<Song>>(emptyList())
    override val queue: StateFlow<List<Song>> = _queue

    private val _queueIndex = MutableStateFlow(-1)
    override val queueIndex: StateFlow<Int> = _queueIndex

    private val _durationMs = MutableStateFlow(0L)
    override val durationMs: StateFlow<Long> = _durationMs

    private val _shuffleEnabled = MutableStateFlow(false)
    override val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled

    private val _repeatMode = MutableStateFlow(0)
    override val repeatMode: StateFlow<Int> = _repeatMode

    private val _autoplayEnabled = MutableStateFlow(true)
    override val autoplayEnabled: StateFlow<Boolean> = _autoplayEnabled

    /** The play order under shuffle: queue indices, current first. */
    private var order: List<Int> = emptyList()

    /** Bumped per load, so a slow resolve cannot land over a newer track. */
    @Volatile
    private var generation = 0

    private val engine = IosAudioEngine(
        onEnded = { scope.launch { onTrackEnded() } },
        onTick = { pos, dur, playing, ready ->
            position.report(pos, isPlaying = playing)
            if (dur > 0) _durationMs.value = dur
            _isPlaying.value = playing
            if (ready) _isLoading.value = false
            // The picture rides the audio's transport, tick for tick.
            IosVideoPlayer.setPlaying(playing)
        },
    )

    init {
        // A music player is heard through the silent switch: playback category.
        runCatching {
            val session = AVAudioSession.sharedInstance()
            session.setCategory(AVAudioSessionCategoryPlayback, null, 0UL, null)
            session.setActive(true, null)
        }
    }

    override fun playQueue(songs: List<Song>, startIndex: Int) {
        if (songs.isEmpty()) return
        _queue.value = songs
        _queueIndex.value = startIndex.coerceIn(songs.indices)
        rebuildOrder()
        loadCurrent()
    }

    override fun togglePlayPause() {
        if (_currentSong.value == null) return
        if (_isPlaying.value) engine.pause() else engine.play()
    }

    override fun next() = advance()

    override fun previous() {
        if (position.positionMs > 3_000L) {
            seek(0L)
            return
        }
        val ord = currentOrder()
        val pos = ord.indexOf(_queueIndex.value)
        val prev = ord.getOrNull(pos - 1)
        if (prev != null) {
            _queueIndex.value = prev
            loadCurrent()
        } else {
            seek(0L)
        }
    }

    override fun seek(ms: Long) {
        val target = ms.coerceAtLeast(0L)
        engine.seekMs(target)
        position.report(target, isPlaying = _isPlaying.value)
        IosVideoPlayer.player.seekToTime(CMTimeMakeWithSeconds(target / 1000.0, 600))
    }

    override fun seekFraction(fraction: Float) {
        val dur = _durationMs.value
        if (dur <= 0L) return
        seek((fraction.coerceIn(0f, 1f) * dur.toFloat()).toLong())
    }

    override fun jumpTo(index: Int) {
        if (index !in _queue.value.indices) return
        _queueIndex.value = index
        rebuildOrder()
        loadCurrent()
    }

    override fun removeFromQueue(index: Int) {
        val songs = _queue.value.toMutableList()
        if (index !in songs.indices) return
        val wasCurrent = index == _queueIndex.value
        songs.removeAt(index)
        _queue.value = songs
        if (songs.isEmpty()) {
            clearQueue()
            return
        }
        if (index < _queueIndex.value) _queueIndex.value -= 1
        if (wasCurrent) {
            _queueIndex.value = index.coerceAtMost(songs.lastIndex)
            rebuildOrder()
            loadCurrent()
        } else {
            rebuildOrder()
        }
    }

    override fun moveInQueue(from: Int, to: Int) {
        val songs = _queue.value.toMutableList()
        if (from !in songs.indices || to !in songs.indices || from == to) return
        val current = _queueIndex.value
        val moving = songs.removeAt(from)
        songs.add(to, moving)
        _queue.value = songs
        _queueIndex.value = when {
            current == from -> to
            from < current && to >= current -> current - 1
            from > current && to <= current -> current + 1
            else -> current
        }
        rebuildOrder()
    }

    override fun clearQueue() {
        generation++
        engine.pause()
        engine.clearItem()
        IosVideoPlayer.clear()
        _queue.value = emptyList()
        _queueIndex.value = -1
        _currentSong.value = null
        _isPlaying.value = false
        _isLoading.value = false
        _durationMs.value = 0L
        position.report(0L, isPlaying = false)
    }

    override fun toggleShuffle() {
        _shuffleEnabled.value = !_shuffleEnabled.value
        rebuildOrder()
    }

    override fun cycleRepeat() {
        _repeatMode.value = (_repeatMode.value + 1) % 3
    }

    override fun toggleAutoplay() {
        _autoplayEnabled.value = !_autoplayEnabled.value
    }

    override fun previousRestarts(): Boolean = position.positionMs > 3_000L

    override fun toggleLike(song: Song) {
        val previous = LikeState.overrides.value[song.videoId] ?: LikeStatus.INDIFFERENT
        val next = if (previous == LikeStatus.LIKE) LikeStatus.INDIFFERENT else LikeStatus.LIKE
        if (previous == next) return
        LikeState.set(song.videoId, next)
        scope.launch {
            YtMusicRepository.rate(song.videoId, next).onFailure {
                LikeState.set(song.videoId, previous)
            }
        }
    }

    // — Queue order —

    private fun currentOrder(): List<Int> =
        if (_shuffleEnabled.value && order.size == _queue.value.size) order
        else _queue.value.indices.toList()

    private fun rebuildOrder() {
        val size = _queue.value.size
        if (size == 0) {
            order = emptyList()
            return
        }
        val current = _queueIndex.value.coerceIn(0, size - 1)
        order = if (_shuffleEnabled.value) {
            val rest = (0 until size).filter { it != current }.shuffled(Random.Default)
            listOf(current) + rest
        } else {
            (0 until size).toList()
        }
    }

    // — Loading —

    private fun loadCurrent() {
        val song = _queue.value.getOrNull(_queueIndex.value) ?: return
        _currentSong.value = song
        _isLoading.value = true
        _durationMs.value = song.durationMillis()
        position.report(0L, isPlaying = false)
        val gen = ++generation
        if (song.isVideo && PlayerPlatform.host.showsMusicVideoPicture(song.videoId)) {
            IosVideoPlayer.loadFor(song.videoId, scope)
        } else {
            IosVideoPlayer.clear()
        }
        scope.launch {
            if (!loadFirstPlayable(song, gen)) {
                if (gen != generation) return@launch
                _isLoading.value = false
                TrackLog.w("BitChord", "IosPlayback: no playable stream served ${song.videoId}", about = song.videoId)
                // Skip the row rather than sit buffering on it forever; a
                // repeat-one has nowhere to skip to, so it stops instead.
                if (_repeatMode.value == 2) {
                    _isPlaying.value = false
                } else {
                    advance()
                }
                return@launch
            }
        }
    }

    /**
     * The ask ladder, each rung loaded into the engine and *watched*: a rung
     * only counts when its item actually becomes ReadyToPlay. M4A (AAC) is
     * asked first because AVFoundation decodes it everywhere, while the AUTO
     * rung's usual winner — Opus in WebM, which the phone plays happily —
     * is the one format the system player can refuse, and a refused item
     * otherwise reads as a load that never ends.
     */
    private suspend fun loadFirstPlayable(song: Song, gen: Int): Boolean {
        val maxKbps = AppSettings.audioQualityWifi.value.maxKbps
        val asks: List<Pair<String, suspend () -> InnerTubeXResolver.Extracted?>> = listOf(
            "m4a" to { InnerTubeXResolver.extract(song.videoId, maxKbps, requireM4a = true) },
            "auto" to { InnerTubeXResolver.extract(song.videoId, maxKbps) },
            "visionos" to { InnerTubeXResolver.extract(song.videoId, 10_000, client = InnerTubeXResolver.VISIONOS_CLIENT) },
        )
        for ((name, ask) in asks) {
            if (gen != generation) return false
            val stream = try {
                withTimeoutOrNull(ASK_TIMEOUT_MS) { ask() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                TrackLog.w("BitChord", "IosPlayback: $name ask failed for ${song.videoId}: ${e.message}", about = song.videoId)
                null
            }
            if (stream == null) {
                TrackLog.w("BitChord", "IosPlayback: $name ask served nothing for ${song.videoId}", about = song.videoId)
                continue
            }
            TrackLog.d(
                "BitChord",
                "IosPlayback: $name ask -> ${stream.profileId} ${stream.kbps}kbps ${stream.mimeType}",
                about = song.videoId,
            )
            engine.load(stream.url, stream.headers)
            engine.play()
            if (awaitReady(gen)) {
                TrackLog.d("BitChord", "IosPlayback: $name ask playing ${song.videoId}", about = song.videoId)
                return true
            }
            TrackLog.w(
                "BitChord",
                "IosPlayback: $name ask never became ready for ${song.videoId} (failed=${engine.failed()})",
                about = song.videoId,
            )
        }
        return false
    }

    /** Polls the item to ReadyToPlay, giving up on failure or the rung's budget. */
    private suspend fun awaitReady(gen: Int): Boolean {
        var waitedMs = 0L
        while (waitedMs < READY_TIMEOUT_MS) {
            if (gen != generation) return false
            if (engine.ready()) return true
            if (engine.failed()) return false
            delay(READY_POLL_MS)
            waitedMs += READY_POLL_MS
        }
        return gen == generation && engine.ready()
    }

    override fun playNext(song: Song) {
        if (_queue.value.isEmpty()) {
            playQueue(listOf(song), 0)
            return
        }
        val at = (_queueIndex.value + 1).coerceIn(0, _queue.value.size)
        _queue.value = _queue.value.toMutableList().apply { add(at, song) }
        rebuildOrder()
    }

    override fun addToQueue(song: Song) {
        if (_queue.value.isEmpty()) {
            playQueue(listOf(song), 0)
            return
        }
        _queue.value = _queue.value + song
        rebuildOrder()
    }

    private companion object {
        /** One ask's whole budget, cipher-solving included on a cold start. */
        const val ASK_TIMEOUT_MS = 25_000L

        /** How long a loaded item may take to reach ReadyToPlay before its rung is given up. */
        const val READY_TIMEOUT_MS = 12_000L
        const val READY_POLL_MS = 200L
    }

    // — Advance —

    private fun onTrackEnded() {
        if (_repeatMode.value == 2) {
            engine.seekMs(0L)
            engine.play()
            IosVideoPlayer.player.seekToTime(CMTimeMakeWithSeconds(0.0, 600))
            IosVideoPlayer.setPlaying(true)
        } else {
            advance()
        }
    }

    private fun advance() {
        val ord = currentOrder()
        val pos = ord.indexOf(_queueIndex.value)
        val next = ord.getOrNull(pos + 1)
        if (next != null) {
            _queueIndex.value = next
            loadCurrent()
            return
        }
        if (_repeatMode.value == 1 && ord.isNotEmpty()) {
            _queueIndex.value = ord.first()
            loadCurrent()
            return
        }
        // The queue is spent and nothing here starts a radio off its tail —
        // autoplay's continuation lands with the addons wave.
        _isPlaying.value = false
        engine.pause()
    }
}
