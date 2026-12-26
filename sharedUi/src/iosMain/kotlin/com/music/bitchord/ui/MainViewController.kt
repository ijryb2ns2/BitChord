package com.music.bitchord.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import com.music.bitchord.auth.AuthUi
import com.music.bitchord.auth.IosAuthUiHost
import com.music.bitchord.data.DebugLog
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.IosAppSettingsHost
import com.music.bitchord.data.settings.SearchHistory
import com.music.bitchord.data.settings.openPreferences
import com.music.bitchord.ui.player.IosPlayerHost
import com.music.bitchord.ui.player.PlayerPlatform
import com.music.bitchord.ui.screens.IosSettingsHost
import com.music.bitchord.ui.screens.SettingsHost
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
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
        // The shared code's DebugLog has no sink until an application
        // installs one — the phone routes it to logcat, and without this
        // every line the feeds and resolver write vanishes on iOS,
        // failures included. Route it to the same NSLog the track log
        // uses (NSString-wrapped there, so lines cannot trap).
        DebugLog.sink = DebugLog.Sink { level, tag, message, error ->
            when (level) {
                'D' -> TrackLog.d(tag, message)
                'W' -> if (error != null) TrackLog.w(tag, message, error) else TrackLog.w(tag, message)
                'E' -> if (error != null) TrackLog.e(tag, message, error) else TrackLog.e(tag, message)
                else -> TrackLog.i(tag, message)
            }
        }
        val settingsPrefs = openPreferences("bitchord_settings")
        AppSettings.init(settingsPrefs, IosAppSettingsHost)
        SearchHistory.init(settingsPrefs)
        SettingsHost.install(IosSettingsHost)
        // Stream resolution: InnerTubeX over the Darwin transport, its
        // player cache under the app's files directory.
        // Guarded: a resolver that cannot start must not take the whole
        // app down with it — playback then fails per track, in the log.
        runCatching {
            com.music.bitchord.data.innertube.InnerTubeXResolver.init(
                NSHomeDirectory() + "/files",
                com.music.bitchord.ui.player.IosPlayerConfigStore,
                null,
            )
        }
        // Artwork transport: with no network fetcher registered, every
        // AsyncImage on iOS — covers and the account avatar alike — fails
        // silently and draws nothing. Android registers OkHttp's in its
        // SingletonImageLoader factory; iOS registers Ktor's (Darwin
        // engine underneath), with the phone's cache sizes. Installed
        // before the first frame can draw an image.
        SingletonImageLoader.setSafe { context ->
            ImageLoader.Builder(context)
                .components { add(KtorNetworkFetcherFactory()) }
                .memoryCache {
                    MemoryCache.Builder().maxSizePercent(context, 0.20).build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(imageCacheDir())
                        .maxSizeBytes(100L * 1024 * 1024)
                        .build()
                }
                // No crossfade builder on this platform (it is Android's);
                // covers simply land when they arrive.
                .build()
        }
    }
    return ComposeUIViewController { BitChordRoot() }
}

/** The coil disk cache's home: the system caches directory, as Android's is its cacheDir. */
private fun imageCacheDir(): Path {
    val caches = NSFileManager.defaultManager.URLsForDirectory(
        NSCachesDirectory,
        NSUserDomainMask,
    ).firstOrNull() as? NSURL
    val base = caches?.path ?: (NSHomeDirectory() + "/Library/Caches")
    return (base + "/image_cache").toPath()
}

/** Whether [MainViewController] has run its install block this process. */
private var settingsInstalled = false
