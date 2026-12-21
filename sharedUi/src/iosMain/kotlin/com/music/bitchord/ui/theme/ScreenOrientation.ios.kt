package com.music.bitchord.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import kotlin.concurrent.Volatile
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationMask
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS

/**
 * What the root view controller should report as its supported orientations
 * while a music video has the screen, or null to hand it back to the sensor.
 *
 * The view controller itself (in iosApp) reads this on every
 * `supportedInterfaceOrientations` query and calls [requestUpdate] — wired to
 * `setNeedsUpdateOfSupportedInterfaceOrientations()` — when it changes.
 */
object IosForcedOrientation {
    @Volatile
    var mask: UIInterfaceOrientationMask? = null

    var requestUpdate: (() -> Unit)? = null

    fun update() {
        requestUpdate?.invoke()
    }
}

private class IosOrientation : ScreenOrientation {
    override fun landscape() = force(UIInterfaceOrientationMaskLandscape)

    override fun portrait() = force(UIInterfaceOrientationMaskPortrait)

    private fun force(mask: UIInterfaceOrientationMask) {
        IosForcedOrientation.mask = mask
        IosForcedOrientation.update()
        val scene = UIApplication.sharedApplication().connectedScenes
            .firstOrNull() as? UIWindowScene ?: return
        // iOS 16+: ask the system to rotate now rather than waiting for the
        // next layout pass. Declared for both targets (deployment is 16.2).
        scene.requestGeometryUpdate(
            UIWindowSceneGeometryPreferencesIOS(interfaceOrientations = mask),
        )
    }
}

@Composable
actual fun rememberScreenOrientation(): ScreenOrientation {
    val orientation = remember { IosOrientation() }
    DisposableEffect(orientation) {
        // Let go of, and the screen hands back to the sensor — the same
        // restore the Android actual does when it leaves composition.
        onDispose {
            IosForcedOrientation.mask = null
            IosForcedOrientation.update()
        }
    }
    return orientation
}
