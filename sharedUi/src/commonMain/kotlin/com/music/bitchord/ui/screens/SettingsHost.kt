package com.music.bitchord.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.Volatile
import org.jetbrains.compose.resources.StringResource

/** What the party rows need to show: badge, subtitle, direct-source gating. */
data class PartySettingsView(
    val code: String? = null,
    val memberCount: Int = 0,
    val inParty: Boolean = false,
)

/** The output-route caption's facts, flattened from the platform snapshot. */
data class OutputRouteView(
    val sink: String = "AudioTrack",
    val deviceName: String = "System default",
    val isUsb: Boolean = false,
    val actualEncoding: Int? = null,
    val actualSampleRateHz: Int? = null,
    val sampleRatesHz: List<Int> = emptyList(),
    /** Pre-built with the platform's encoding constants, as the original did. */
    val encodingLabel: String = "",
)

/** One launcher-icon choice, with its label already in shared resources. */
data class AppIconOption(val id: String, val label: StringResource)

/**
 * The services the settings screen drives that are not preferences: party,
 * output route, bit-perfect, Automix models, backup, cache, codecs, the wear
 * installer, and the launcher icons.
 *
 * Installed once by the application (Android wraps the original singletons —
 * the same objects the pre-migration screen called — and iOS installs its own
 * host when the shell wires settings in). [installed] is null only before
 * startup runs; the screen is not reachable then.
 */
interface SettingsHost {
    val party: StateFlow<PartySettingsView>
    val audioRoute: StateFlow<OutputRouteView>

    /** Bit-perfect output status; the type lives in common so the subtitle
     *  formatter and the pipeline dialog share it. */
    val bitPerfectStatus: StateFlow<com.music.bitchord.playback.audio.bitperfect.BitPerfectStatus>
    val bitPerfectReady: StateFlow<Boolean>
    /** Exclusive-output volume, null when the driver exposes none. */
    val dacVolume: StateFlow<DacVolumeView?>

    /** Automix model lifecycle plus its byte tallies. */
    val automixState: StateFlow<com.music.bitchord.playback.smart.AutomixModelState>
    val automixTotalBytes: Long
    val automixPresentBytes: Long
    val automixMissingBytes: Long
    fun deleteAutomixModels()

    /** Whether this device's codecs take the Dolby Atmos toggle. */
    val dolbyAtmosSupported: Boolean

    /** Wear install offered, asked once per composition on Android. */
    fun watchInstallerAvailable(): Boolean

    /** Move the DAC attenuator; the platform applies it to the device. */
    fun setBitPerfectHardwareVolume(db: Double)

    /** Label for the chosen local-music folder. */
    fun localMusicFolderLabel(uri: String): String?

    fun clearSongCache(onDone: () -> Unit)

    /** Drop the image loader's memory and disk caches (the "clear" row). */
    fun clearImageCache()

    /** LAN connect-to-PC state for its settings row. */
    val connectLan: StateFlow<ConnectLanView>

    /** Wear install state for its settings row; refresh via [refreshWatches]. */
    val wearWatch: StateFlow<WearWatchView>
    fun refreshWatches()

    /** Karaoke device capability and the alert flag the row raises. */
    val karaokeUnsupported: StateFlow<Boolean>
    fun setKaraokeAlertAsking(asking: Boolean)

    /** Google Drive backup state for its settings row. */
    val driveBackup: StateFlow<DriveBackupView>

    /** Kick off the AutoMix model download (the row's action). */
    fun downloadAutomixModels()

    /** Backup round trip; the summaries carry what the rows print. */
    fun backupSuggestedName(): String
    suspend fun exportBackup(uriString: String): Result<Int>
    suspend fun importBackup(uriString: String): Result<BackupImportSummary>

    /** Launcher icons: options, current choice, application, and preview. */
    val appIconOptions: List<AppIconOption>
    val currentAppIconId: String
    fun applyAppIcon(id: String)

    /**
     * The Sources page. Android draws its own screen; a platform without the
     * addon registry answers with its honest standing page instead of
     * switches that write nowhere.
     */
    @Composable
    fun SourcesPage(contentPadding: PaddingValues) {}

    @Composable
    fun AppIconPreview(option: AppIconOption, modifier: Modifier)

    companion object {
        @Volatile
        var installed: SettingsHost? = null
            private set

        fun install(host: SettingsHost) {
            installed = host
        }
    }
}

/** Success shape of a backup import: months counted and where they came from. */
data class BackupImportSummary(val months: Int, val from: String)

/** The DAC attenuator's window, flattened from the platform's snapshot. */
data class DacVolumeView(val currentDb: Double, val minDb: Double, val maxDb: Double)

/** What the Connect-to-PC row prints: reachability, peers, pairings. */
data class ConnectLanView(
    val enabled: Boolean = false,
    val peerNames: List<String> = emptyList(),
    val pairedCount: Int = 0,
)

/** Where the wear row stands, with UNKNOWN also covering "still checking". */
enum class WearWatchState { UNKNOWN, NONE, UPDATE_AVAILABLE, NOT_INSTALLED, UP_TO_TO_DATE }

data class WearWatchView(val state: WearWatchState = WearWatchState.UNKNOWN)

enum class DriveFrequencyView { OFF, DAILY, WEEKLY, MONTHLY }

/** What the Drive-backup row prints, with frequency pre-flattened. */
data class DriveBackupView(
    val hasAccount: Boolean = false,
    val needsSignIn: Boolean = false,
    val needsDevice: Boolean = false,
    val frequency: DriveFrequencyView = DriveFrequencyView.OFF,
)
