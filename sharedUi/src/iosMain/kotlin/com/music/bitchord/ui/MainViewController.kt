package com.music.bitchord.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import com.music.bitchord.auth.AuthUi
import com.music.bitchord.auth.IosAuthUiHost
import com.music.bitchord.data.settings.LibrarySort
import com.music.bitchord.ui.player.IosPlayerHost
import com.music.bitchord.ui.player.PlayerPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import platform.UIKit.UIViewController

/**
 * The app's [AppUiHost] on iOS: the platform answers for itself until the
 * settings wave gives it real prefs-backed flows. Every value here is the
 * honest standing answer — nothing pinned, the default ordering, no
 * downloads on device yet.
 */
internal object IosAppUiHost : AppUiHost {
    override val swipeToPlayNext = MutableStateFlow(false)
    override val pinnedPlaylists = MutableStateFlow(emptyList<String>())
    override val librarySort = MutableStateFlow(LibrarySort.DEFAULT)

    @Composable
    override fun downloadedIds(): Set<String> = emptySet()
}

/** The window's root: install the platform hosts once, then the shared root. */
fun MainViewController(): UIViewController {
    AppUi.install(IosAppUiHost)
    AuthUi.install(IosAuthUiHost)
    PlayerPlatform.install(IosPlayerHost)
    return ComposeUIViewController { BitChordRoot() }
}
