package com.music.bitchord.data.settings

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import com.music.bitchord.AppIcon
import com.music.bitchord.connect.LanConnect
import com.music.bitchord.data.backup.BackupFrequency
import com.music.bitchord.data.backup.DriveBackup
import com.music.bitchord.ui.screens.DriveBackupView
import com.music.bitchord.ui.screens.DriveFrequencyView
import com.music.bitchord.smart.AutomixModels
import com.music.bitchord.data.LocalMediaRepository
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.sources.DeviceCodecs
import com.music.bitchord.data.stats.Backup
import com.music.bitchord.playback.AudioCache
import com.music.bitchord.playback.AudioOutputStatus
import com.music.bitchord.playback.audio.bitperfect.BitPerfectOutput
import com.music.bitchord.playback.smart.AutomixModels
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.*
import com.music.bitchord.ui.screens.AppIconOption
import com.music.bitchord.ui.screens.BackupImportSummary
import com.music.bitchord.ui.screens.DacVolumeView
import com.music.bitchord.ui.screens.OutputRouteView
import com.music.bitchord.ui.screens.PartySettingsView
import com.music.bitchord.ui.screens.SettingsHost
import com.music.bitchord.playback.karaoke.KaraokeDevice
import com.music.bitchord.ui.screens.ConnectLanView
import com.music.bitchord.ui.screens.KaraokeAlert
import com.music.bitchord.ui.screens.WearWatchState
import com.music.bitchord.ui.screens.WearWatchView
import com.music.bitchord.wear.WatchAppStatus
import com.music.bitchord.wear.WatchInstaller
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * The Android [SettingsHost]: every member forwards to the object the
 * original settings screen called, so the behaviour is the same code path —
 * only the call site moved. Constructed once by the application.
 */
class AndroidSettingsHost(
    private val context: Context,
) : SettingsHost {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override val party: StateFlow<PartySettingsView> =
        ListenTogether.state
            . { s ->
                PartySettingsView(code = s.code, memberCount = s.members.size, inParty = s.inParty)
            }
            .stateIn(scope, SharingStarted.Eagerly, PartySettingsView())

    override val audioRoute: StateFlow<OutputRouteView> =
        AudioOutputStatus.current
            . { s ->
                OutputRouteView(
                    sink = s.sink,
                    deviceName = s.deviceName,
                    isUsb = s.isUsb,
                    actualEncoding = s.actualEncoding,
                    actualSampleRateHz = s.actualSampleRateHz,
                    sampleRatesHz = s.sampleRatesHz.toList(),
                    encodingLabel = AudioOutputStatus.encodingLabel(s),
                )
            }
            .stateIn(scope, SharingStarted.Eagerly, OutputRouteView())

    override val bitPerfectStatus = BitPerfectOutput.status

    override val bitPerfectReady = BitPerfectOutput.ready

    override val dacVolume: StateFlow<DacVolumeView?> =
        BitPerfectOutput.hardwareVolume
            . { snapshot -> snapshot?.let { DacVolumeView(it.currentDb, it.minDb, it.maxDb) } }
            .stateIn(scope, SharingStarted.Eagerly, null)

    override fun setBitPerfectHardwareVolume(db: Double) {
        BitPerfectOutput.setHardwareVolume(db)
    }

    override val automixState = AutomixModels.state

    override val automixTotalBytes: Long
        get() = AutomixModels.totalBytes

    override val automixPresentBytes: Long
        get() = AutomixModels.presentBytes

    override val automixMissingBytes: Long
        get() = AutomixModels.missingBytes

    override fun deleteAutomixModels() {
        AutomixModels.delete()
    }

    override val dolbyAtmosSupported: Boolean
        get() = DeviceCodecs.playsDolbyAtmos

    override fun watchInstallerAvailable(): Boolean = WatchInstaller.available(context)

    override fun localMusicFolderLabel(uri: String): String? =
        LocalMediaRepository.selectedFolderLabel(uri)

    override fun clearSongCache(onDone: () -> Unit) {
        AudioCache.clear(onDone)
    }

    override fun clearImageCache() {
        val loader = coil3.SingletonImageLoader.get(context)
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }

    override val connectLan: StateFlow<ConnectLanView> =
        combine(LanConnect.enabled, LanConnect.peers, LanConnect.paired) { enabled, peers, paired ->
            ConnectLanView(
                enabled = enabled,
                peerNames = peers.map { it.name },
                pairedCount = paired.size,
            )
        }.stateIn(scope, SharingStarted.Eagerly, ConnectLanView())

    override val wearWatch: StateFlow<WearWatchView> =
        WatchInstaller.watches
            .map { list ->
                WearWatchView(
                    state = when {
                        list == null -> WearWatchState.UNKNOWN
                        list.isEmpty() -> WearWatchState.NONE
                        list.any { it.status == WatchAppStatus.UPDATE_AVAILABLE } -> WearWatchState.UPDATE_AVAILABLE
                        list.any { it.status == WatchAppStatus.NOT_INSTALLED } -> WearWatchState.NOT_INSTALLED
                        list.all { it.status == WatchAppStatus.UP_TO_DATE } -> WearWatchState.UP_TO_TO_DATE
                        else -> WearWatchState.UNKNOWN
                    },
                )
            }
            .stateIn(scope, SharingStarted.Eagerly, WearWatchView())

    override fun refreshWatches() {
        WatchInstaller.refresh(context)
    }

    override val karaokeUnsupported: StateFlow<Boolean> = KaraokeDevice.unsupported

    override fun setKaraokeAlertAsking(asking: Boolean) {
        KaraokeAlert.asking = asking
    }

    override val driveBackup: StateFlow<DriveBackupView> =
        DriveBackup.settings
            .map { s ->
                DriveBackupView(
                    hasAccount = s.account != null,
                    needsSignIn = s.needsSignIn,
                    needsDevice = s.needsDevice,
                    frequency = when (s.frequency) {
                        BackupFrequency.OFF -> DriveFrequencyView.OFF
                        BackupFrequency.DAILY -> DriveFrequencyView.DAILY
                        BackupFrequency.WEEKLY -> DriveFrequencyView.WEEKLY
                        BackupFrequency.MONTHLY -> DriveFrequencyView.MONTHLY
                    },
                )
            }
            .stateIn(scope, SharingStarted.Eagerly, DriveBackupView())

    override fun downloadAutomixModels() {
        AutomixModels.download()
    }

    override fun backupSuggestedName(): String = Backup.suggestedName()

    override suspend fun exportBackup(uriString: String): Result<Int> =
        Backup.exportTo(context, Uri.parse(uriString))

    override suspend fun importBackup(uriString: String): Result<BackupImportSummary> =
        Backup.importFrom(context, Uri.parse(uriString)).map { summary ->
            BackupImportSummary(months = summary.months, from = summary.from)
        }

    override val appIconOptions: List<AppIconOption> = listOf(
        AppIconOption("Default", Res.string.app_icon_default),
        AppIconOption("Monochrome", Res.string.app_icon_monochrome),
        AppIconOption("LiquidGlass", Res.string.app_icon_liquid_glass),
        AppIconOption("LiquidGlassDark", Res.string.app_icon_liquid_glass_dark),
        AppIconOption("LiquidGlassClear", Res.string.app_icon_liquid_glass_clear),
        AppIconOption("LiquidGlassClearDark", Res.string.app_icon_liquid_glass_clear_dark),
        AppIconOption("SamsungGlass", Res.string.app_icon_samsung_glass),
        AppIconOption("SamsungGlassDark", Res.string.app_icon_samsung_glass_dark),
        AppIconOption("SamsungGlassClear", Res.string.app_icon_samsung_glass_clear),
        AppIconOption("SamsungGlassClearDark", Res.string.app_icon_samsung_glass_clear_dark),
        AppIconOption("PixelGlass", Res.string.app_icon_pixel_glass),
        AppIconOption("PixelGlassDark", Res.string.app_icon_pixel_glass_dark),
        AppIconOption("PixelGlassClear", Res.string.app_icon_pixel_glass_clear),
        AppIconOption("PixelGlassClearDark", Res.string.app_icon_pixel_glass_clear_dark),
        AppIconOption("NeonSilver", Res.string.app_icon_neon_silver),
        AppIconOption("NeonCyan", Res.string.app_icon_neon_cyan),
        AppIconOption("NeonViolet", Res.string.app_icon_neon_violet),
        AppIconOption("SamsungNeonSilver", Res.string.app_icon_samsung_neon_silver),
        AppIconOption("SamsungNeonCyan", Res.string.app_icon_samsung_neon_cyan),
        AppIconOption("SamsungNeonViolet", Res.string.app_icon_samsung_neon_violet),
        AppIconOption("PixelNeonSilver", Res.string.app_icon_pixel_neon_silver),
        AppIconOption("PixelNeonCyan", Res.string.app_icon_pixel_neon_cyan),
        AppIconOption("PixelNeonViolet", Res.string.app_icon_pixel_neon_violet),
    )

    override val currentAppIconId: String
        get() = AppIcon.current(context).name

    override fun applyAppIcon(id: String) {
        AppIcon.entries.firstOrNull { it.name == id }?.let { AppIcon.apply(context, it) }
    }

    @Composable
    override fun AppIconPreview(option: AppIconOption, modifier: Modifier) {
        val icon = AppIcon.entries.firstOrNull { it.name == option.id } ?: return
        val preview = icon.previewRes
        if (preview == null) {
            // The default wears the device's adaptive mask, exactly as before.
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx ->
                    android.widget.ImageView(ctx).apply { setImageResource(icon.iconRes) }
                },
                modifier = modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp)),
            )
        } else {
            // A glass foreground is the finished icon; scaled it fills the tile.
            androidx.compose.foundation.Image(
                painter = painterResource(preview),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = modifier.scale(1.5f),
            )
        }
    }
}
