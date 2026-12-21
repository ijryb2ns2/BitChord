@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.bitchord.ui.theme

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import kotlin.concurrent.Volatile
import kotlinx.cinterop.useContents
import kotlin.math.roundToInt
import platform.UIKit.*

/**
 * What the root view controller should report for the system bars while a
 * page has them, or null to leave them as the page underneath set them.
 *
 * The view controller itself (in iosApp) reads these on every query and calls
 * [requestUpdate] — wired to `setNeedsStatusBarAppearanceUpdate()` and
 * `setNeedsUpdateOfHomeIndicatorAutoHidden()` — when they change.
 */
object IosSystemBars {
    /** Non-null to force the status bar hidden/shown; null for the default. */
    @Volatile
    var statusHidden: Boolean? = null

    /** Non-null to force the home indicator hidden/shown; null for the default. */
    @Volatile
    var systemBarsHidden: Boolean? = null

    /** Non-null to force the status bar glyphs dark/light; null for the default. */
    @Volatile
    var darkIcons: Boolean? = null

    var requestUpdate: (() -> Unit)? = null

    fun update() {
        requestUpdate?.invoke()
    }
}

@Composable
actual fun StatusBarIcons(dark: Boolean) {
    DisposableEffect(dark) {
        val previous = IosSystemBars.darkIcons
        IosSystemBars.darkIcons = dark
        IosSystemBars.update()
        onDispose {
            IosSystemBars.darkIcons = previous
            IosSystemBars.update()
        }
    }
}

@Composable
actual fun HideStatusBar(hidden: Boolean) {
    DisposableEffect(hidden) {
        val previous = IosSystemBars.statusHidden
        IosSystemBars.statusHidden = hidden
        IosSystemBars.update()
        onDispose {
            IosSystemBars.statusHidden = previous
            IosSystemBars.update()
        }
    }
}

@Composable
actual fun HideSystemBars(hidden: Boolean) {
    // Both bars, as on Android: the status bar goes with the home indicator.
    DisposableEffect(hidden) {
        val previousStatus = IosSystemBars.statusHidden
        val previousSystem = IosSystemBars.systemBarsHidden
        IosSystemBars.systemBarsHidden = hidden
        if (hidden) IosSystemBars.statusHidden = true
        IosSystemBars.update()
        onDispose {
            IosSystemBars.statusHidden = previousStatus
            IosSystemBars.systemBarsHidden = previousSystem
            IosSystemBars.update()
        }
    }
}

@Composable
actual fun stableStatusBarInsets(): WindowInsets {
    // The status bar's frame, whether it is showing or not — the same
    // "ignoring visibility" answer Android's statusBarsIgnoringVisibility
    // gives, read once so a bar that hides cannot move the content under it.
    val points = remember { statusBarHeightPoints() }
    val density = LocalDensity.current.density
    return WindowInsets(top = (points * density).roundToInt())
}

private fun statusBarHeightPoints(): Double {
    val scene = UIApplication.sharedApplication().connectedScenes
        .firstOrNull() as? UIWindowScene ?: return 0.0
    val manager = scene.statusBarManager ?: return 0.0
    return manager.statusBarFrame.useContents { size.height } // CGRect fields are origin/size
}
