package com.music.bitchord.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import com.music.bitchord.auth.AuthUi
import com.music.bitchord.auth.IosAuthUiHost
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.IosAppSettingsHost
import com.music.bitchord.data.settings.openPreferences
import com.music.bitchord.ui.player.IosPlayerHost
import com.music.bitchord.ui.player.PlayerPlatform
import com.music.bitchord.ui.screens.IosSettingsHost
import com.music.bitchord.ui.screens.SettingsHost
import platform.UIKit.UIViewController

/**
 * The app's [AppUiHost] on iOS: the platform answers for itself until the
 * settings wave gives it real prefs-backed flows. Every value here is the
 * honest standing answer — nothing pinned, the default ordering, no
 * downloads on device yet.
 */
internal object IosAppUiHost : AppUiHost {
    // Prefs-backed since the settings wave: the sheet's toggles land in
    // AppSettings and these flows are what the shared pages read back.
    override val swipeToPlayNext = AppSettings.swipeToPlayNext
    override val pinnedPlaylists = AppSettings.pinnedPlaylists
    override val librarySort = AppSettings.librarySort

    @Composable
    override fun downloadedIds(): Set<String> = emptySet()
}

/** The window's root: install the platform hosts once, then the shared root. */
fun MainViewController(): UIViewController {
    AppUi.install(IosAppUiHost)
    AuthUi.install(IosAuthUiHost)
    PlayerPlatform.install(IosPlayerHost)
    // The settings wave: persist preferences through the common store and
    // give the settings screen the host it checkNotNull's for. Guarded
    // because a window can be rebuilt without the process restarting.
    if (!settingsInstalled) {
        settingsInstalled = true
        AppSettings.init(openPreferences("bitchord_settings"), IosAppSettingsHost)
        SettingsHost.install(IosSettingsHost)
    }
    return ComposeUIViewController { BitChordRoot() }
}

/** Whether [MainViewController] has run its install block this process. */
private var settingsInstalled = false
