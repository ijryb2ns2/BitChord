package com.music.bitchord.ui.player

import platform.Foundation.* // star: NSLocale's class members arrive as extensions under K2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import com.music.bitchord.data.nanoTime
import kotlin.concurrent.Volatile
import kotlin.math.floor
import kotlin.math.round
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect as SkRect
import platform.UIKit.UIApplication

private val startNanos = nanoTime()

internal actual fun uptimeMillis(): Long = (nanoTime() - startNanos) / 1_000_000L

// Skia blurs at every size, exactly as on the desktop target — no platform
// floor to check.
internal actual val renderEffectBlurSupported: Boolean = true

// The phone's player strip: the marquee runs here the same way it does on
// Android. (The desktop turns it off because a selection cursor and scrolling
// text fight each other under a mouse.)
internal actual val supportsLyricStripMarquee: Boolean = true

@Composable
internal actual fun KeepScreenOn(enabled: Boolean) {
    DisposableEffect(enabled) {
        val app = UIApplication.sharedApplication()
        app.idleTimerDisabled = enabled
        onDispose { app.idleTimerDisabled = false }
    }
}

@Composable
internal actual fun appLanguageTag(): String {
    // Per-app language (Settings → BitChord → Language) sits at the head of
    // the bundle's preferred languages; the system list is the fallback.
    val preferred = NSLocale.preferredLanguages.firstOrNull() as? String
    if (preferred != null) return preferred
    return NSLocale.currentLocale.localeIdentifier.replace("_", "-")
}

/**
 * Back, for one of the player's own layers. Call order is priority order: a
 * later call is the one back reaches first while both are enabled. The root
 * view controller routes its edge swipe here; see [PlayerBack].
 */
@Composable
actual fun PlayerBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val current = rememberUpdatedState(onBack)
    val entry = remember { PlayerBack.Entry { current.value() } }
    DisposableEffect(enabled) {
        if (enabled) PlayerBack.push(entry)
        onDispose { PlayerBack.remove(entry) }
    }
}

/**
 * The iOS back stack for the player's layers — the lyrics, the queue, a
 * drawer, a dialog. The root view controller's left-edge swipe calls
 * [dispatch]; the newest enabled layer takes it, the same order Android's
 * back dispatcher gives them.
 */
object PlayerBack {
    class Entry(val onBack: () -> Unit)

    private val entries = ArrayList<Entry>()
    private val lock = NSLock()

    internal fun push(entry: Entry) {
        lock.lock()
        try {
            entries.remove(entry)
            entries.add(entry)
        } finally {
            lock.unlock()
        }
    }

    internal fun remove(entry: Entry) {
        lock.lock()
        try {
            entries.remove(entry)
        } finally {
            lock.unlock()
        }
    }

    /** Back, from the edge swipe. False when no layer of the player wanted it. */
    fun dispatch(): Boolean {
        lock.lock()
        val top = try {
            entries.lastOrNull()
        } finally {
            lock.unlock()
        } ?: return false
        top.onBack()
        return true
    }
}

/**
 * A touch drag is the only thing that can move this platform's drawer, and a
 * drag is also how the list inside it scrolls — same as Android, where a
 * finger that runs out of list has to take the drawer with it.
 */
internal actual val drawerFollowsListScroll: Boolean get() = true

/** Linear, so a layer moved by a fraction of a pixel lands between two. */
private val subPixelSampling = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)

/**
 * The whole pixels go through the canvas as usual; the fraction left over goes
 * through a layer resampled on its way back, which is the one move Skia will
 * make by less than a pixel vertically. Same sub-pixel text stack as the
 * desktop target, so the desktop's fix applies here too. A layer only while
 * there is a fraction worth moving: a word at rest, or exactly on a pixel,
 * costs what it did.
 */
internal actual fun DrawScope.clipShiftedDown(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    dy: Float,
    block: DrawScope.() -> Unit,
) {
    val whole = floor(dy)
    val fraction = dy - whole
    if (fraction < 0.02f || fraction > 0.98f) {
        clipRect(left = left, top = top, right = right, bottom = bottom) {
            translate(top = round(dy)) { block() }
        }
        return
    }
    val canvas = drawContext.canvas.nativeCanvas
    val paint = Paint().apply {
        imageFilter = ImageFilter.makeMatrixTransform(
            Matrix33.makeTranslate(0f, fraction),
            subPixelSampling,
            null,
        )
    }
    // Room for the pixel the fraction reaches into below the clip.
    canvas.saveLayer(SkRect.makeLTRB(left, top - 1f, right, bottom + 1f), paint)
    // Clipped where it will be *before* the layer moves it, so it lands
    // exactly on the rectangle asked for.
    clipRect(left = left, top = top - fraction, right = right, bottom = bottom - fraction) {
        translate(top = whole) { block() }
    }
    canvas.restore()
    paint.close()
}
