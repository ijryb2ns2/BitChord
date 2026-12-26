@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.bitchord.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.music.bitchord.data.canvas.CanvasArtwork
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AudioQuality
import com.music.bitchord.data.settings.LastPlayerScreen
import com.music.bitchord.data.settings.MixBlend
import com.music.bitchord.data.settings.MixTransitionView
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.SmartAnalysis
import com.music.bitchord.data.settings.TransitionWindow
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.Foundation.NSLog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.viewinterop.UIKitView
import com.music.bitchord.data.settings.AppSettings
import kotlinx.coroutines.delay
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVKit.AVPlayerViewController

/**
 * [PlayerSettingsSource] on iOS: every setting stands at the value the phone's
 * AppSettings starts with, held in memory until the settings wave gives this
 * platform real persisted prefs. The setters write the same flows they expose,
 * so the UI reads back exactly what it set.
 */
internal class IosPlayerSettingsSource : PlayerSettingsSource {
    override val animatedCanvas = AppSettings.animatedCanvas
    override val disableArtistVideo = MutableStateFlow(false)
    override val audioQualityCellular = AppSettings.audioQualityCellular
    override val audioQualityWifi = AppSettings.audioQualityWifi
    override val canvasOverCellular = MutableStateFlow(false)
    override val fullBleedArtwork = MutableStateFlow(true)
    override val portraitCoverArt = MutableStateFlow(false)
    override val showTotalDuration = MutableStateFlow(false)
    override val hideSongStatus = MutableStateFlow(false)
    override val hideLyricsPreview = MutableStateFlow(false)
    override val showQueueHistory = MutableStateFlow(false)
    override val hideVolumeBar = MutableStateFlow(false)
    override val hidePlayerHandle = MutableStateFlow(false)
    override val hideStatusBar = MutableStateFlow(false)
    override val lastPlayerScreen = MutableStateFlow(LastPlayerScreen.MAIN)
    override val playerTheme = MutableStateFlow(PlayerTheme.DEFAULT)
    override val lyricsBlur = MutableStateFlow(true)
    override val lyricsOffsetMs = MutableStateFlow(0)
    override val lyricsSourceOrder = MutableStateFlow<List<LyricsSource>>(LyricsSource.offered)
    override val meteredConnection = MutableStateFlow<Boolean?>(null)
    override val streamCeilingOverride = MutableStateFlow<AudioQuality?>(null)
    override val preferUsbDac = MutableStateFlow(false)
    override val disableSpotifyCanvas = MutableStateFlow(false)
    override val prioritizeSpotifyCanvas = MutableStateFlow(false)
    override val reduceAnimation = MutableStateFlow(false)
    override val reduceDynamicBlur = MutableStateFlow(false)
    override val disableBlendEffects = MutableStateFlow(false)
    override val showNerdStats = MutableStateFlow(false)
    override val showBestPart = MutableStateFlow(true)
    override val showListenTogetherButton = MutableStateFlow(false)
    override val smartAnalysis = MutableStateFlow(SmartAnalysis())
    override val automixDetail = MutableStateFlow<String?>(null)
    override val automixCooling = MutableStateFlow(false)
    override val smartFadeEnabled = MutableStateFlow(false)
    override val smartMixInProgress = MutableStateFlow(false)
    override val smartMixBlend = MutableStateFlow<MixBlend?>(null)
    override val smartMixView = MutableStateFlow<MixTransitionView?>(null)
    override val smartMixProgress = MutableStateFlow(0f)
    override val smartMixPreview = MutableStateFlow<MixTransitionView?>(null)
    override val smartTransitionWindow = MutableStateFlow<TransitionWindow?>(null)
    override val spotifyCanvasAutoHide = MutableStateFlow(true)
    override val syncedLyrics = MutableStateFlow(true)
    override val translationLanguage = MutableStateFlow("")
    override val versionAlignmentInProgress = MutableStateFlow(false)
    override val karaokeFeature = MutableStateFlow(false)
    override val karaokeEnabled = MutableStateFlow(false)
    override val karaokeMix = MutableStateFlow(KaraokeMix())
    override val karaokeStatus = MutableStateFlow(KaraokeStatus.Off)
    /** No stem-separation pipeline on this platform yet — the button says why, as on an unsupported phone. */
    override val karaokeUnsupported = MutableStateFlow(true)

    /** The mix view's open bookkeeping; the popup itself reads [smartMixView]. */
    private val mixViewOpen = MutableStateFlow(false)

    override fun setLastPlayerScreen(value: LastPlayerScreen) {
        lastPlayerScreen.value = value
    }

    override fun setLyricsOffsetMs(value: Int) {
        lyricsOffsetMs.value = value
    }

    override fun setKaraokeEnabled(on: Boolean) {
        karaokeEnabled.value = on && karaokeFeature.value && !karaokeUnsupported.value
    }

    override fun setKaraokeLevel(stem: KaraokeStem, value: Float) {
        karaokeMix.value = karaokeMix.value.with(stem, value.coerceIn(0f, 1f))
    }

    override fun setMixViewOpen(open: Boolean) {
        mixViewOpen.value = open
    }
}

/** The slider's own value stands in until the audio wave bridges the system volume. */
internal class IosSystemVolume : SystemVolume {
    override val level = MutableStateFlow(1f)

    override fun set(level: Float) {
        this.level.value = level.coerceIn(0f, 1f)
    }

    override fun refresh() = Unit
}

/**
 * The player's host on iOS. Settings stand at the phone's defaults (see
 * [IosPlayerSettingsSource]); the pieces that talk to Android's engine —
 * canvas lookup, video decode, audio routes, the pipeline dialog, lyric
 * translation (a JVM-only service) — answer honestly with nothing until their
 * waves land. Installed once from `MainViewController` before the first frame.
 */
internal object IosPlayerHost : PlayerHost {
    override val settings: PlayerSettingsSource = IosPlayerSettingsSource()

    override fun cachedCanvas(song: Song): CanvasArtwork? = null

    override suspend fun canvasFor(song: Song): CanvasArtwork? = null

    /** Canvas clips decode through Android's engine; the surface draws nothing until that wave. */
    @Composable
    override fun CanvasVideo(spec: CanvasVideoSpec, modifier: Modifier) = Unit

    /** AVPlayer shows a picture on iOS, so the video deck is live here. */
    override val musicVideoSupported: Boolean = true

    /**
     * "Replace music videos with tracks" is honoured as picture policy: under
     * the setting the video is heard as its song and no picture ever loads.
     * (The party exception Android keeps lives in its app-side Listen
     * Together; there is no party on this platform yet.)
     */
    override fun showsMusicVideoPicture(videoId: String): Boolean =
        !AppSettings.preferMusicOnly.value

    @Composable
    override fun MusicVideo(
        videoId: String,
        fit: Boolean,
        onRenderedChanged: (Boolean) -> Unit,
        modifier: Modifier,
    ) {
        val scope = rememberCoroutineScope()
        val controller = remember { AVPlayerViewController() }
        controller.player = IosVideoPlayer.player
        controller.showsPlaybackControls = false
        controller.videoGravity =
            if (fit) AVLayerVideoGravityResizeAspect else AVLayerVideoGravityResizeAspectFill
        LaunchedEffect(videoId) {
            IosVideoPlayer.loadFor(videoId, scope)
            while (!IosVideoPlayer.isReadyFor(videoId)) {
                delay(300)
            }
            onRenderedChanged(true)
        }
        UIKitView(factory = { controller.view }, modifier = modifier)
    }

    @Composable
    override fun rememberRemoteArtworkUrl(song: Song?): String? = song?.thumbnailUrl

    override val volume: SystemVolume by lazy { IosSystemVolume() }

    @Composable
    override fun rememberAudioOutputs(): List<AudioOutputDevice> = emptyList()

    @Composable
    override fun rememberOutputPicker(onOpen: () -> Unit): () -> Unit = {}

    override fun selectAudioOutput(id: Int?) = Unit

    /** Unknown until the audio wave reports a format; the empty summary reads as unknown, not as a claim. */
    override val outputFormat: StateFlow<OutputFormatUi> = MutableStateFlow(OutputFormatUi())

    /** Never in a party from here; the empty UI is the truth. */
    override val party: StateFlow<PartyUi> = MutableStateFlow(PartyUi())

    /** The translation service lives in jvmSharedMain — no answer on this platform yet. */
    override suspend fun translateLyrics(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageTag: String,
    ): LyricsTranslationResult = LyricsTranslationResult.Unavailable

    override suspend fun romanizeLyrics(
        trackId: String,
        lines: List<LyricLine>,
        targetLanguageTag: String,
    ): LyricsRomanizationResult = LyricsRomanizationResult.Unavailable

    /** No toast view yet; the message reaches the device log where a crash log would find it. */
    override fun showMessage(message: String) {
        NSLog("%@", "BitChord: $message" as platform.Foundation.NSString)
    }

    /** The pipeline dialog describes Android's audio engine; this platform has no such sheet to draw. */
    @Composable
    override fun AudioPipelineDialog(hazeState: HazeState, isPlaying: Boolean, onDismiss: () -> Unit) = Unit
}
