package com.music.bitchord.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import coil3.Bitmap as CoilBitmap
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import kotlin.math.floor

@Composable
actual fun rememberBlurredBackdrop(url: String?): Any? {
    val context = LocalPlatformContext.current
    // Remembered: a freshly built request never equals the last one, and Coil
    // would cancel and restart the load on every recomposition.
    return remember(url, context) {
        url ?: return@remember null
        ImageRequest.Builder(context)
            .data(url)
            .transformations(BackdropBlur)
            .build()
    }
}

/**
 * The lower part of a cover, shrunk and blurred — the same three passes of a
 * box blur the Android transformation runs, over the same 48-pixel-wide strip,
 * so the backdrop under a release card reads identically on both phones. Skia
 * bitmaps here are plain CPU memory, so the pixels are read, blurred and
 * written back with the same arithmetic as Android's `Bitmap` calls.
 */
private object BackdropBlur : Transformation() {

    /** The share of the cover, from the bottom, that the backdrop continues. */
    private const val STRIP = 0.4f
    private const val WIDTH = 48
    private const val RADIUS = 3
    private const val PASSES = 3

    override val cacheKey = "backdropBlur:$STRIP:$WIDTH:$RADIUS:$PASSES"

    override suspend fun transform(input: CoilBitmap, size: Size): CoilBitmap {
        val width = input.width
        val height = input.height
        if (width <= 0 || height <= 0) return input
        val top = (height * (1f - STRIP)).toInt().coerceIn(0, height - 1)
        val stripHeight = height - top
        val smallHeight = (stripHeight * WIDTH / width.toFloat()).toInt().coerceAtLeast(4)

        // The bottom strip, as ARGB ints: skia's N32 is BGRA little-endian,
        // which reads back as ARGB byte for byte.
        val stripInfo = ImageInfo(width, stripHeight, ColorType.N32, ColorAlphaType.UNPREMUL)
        val stripBytes = input.readPixels(
            dstInfo = stripInfo,
            dstRowBytes = stripInfo.minRowBytes,
            srcX = 0,
            srcY = top,
        ) ?: return input
        val strip = IntArray(width * stripHeight) { i ->
            val o = i * 4
            ((stripBytes[o + 3].toInt() and 0xFF) shl 24) or
                ((stripBytes[o + 2].toInt() and 0xFF) shl 16) or
                ((stripBytes[o + 1].toInt() and 0xFF) shl 8) or
                (stripBytes[o].toInt() and 0xFF)
        }

        // Shrink first — the blur then runs over a strip WIDTH pixels wide.
        val small = IntArray(WIDTH * smallHeight)
        for (y in 0 until smallHeight) {
            val sy = ((y + 0.5f) * stripHeight / smallHeight - 0.5f)
                .coerceIn(0f, (stripHeight - 1).toFloat())
            val y0 = floor(sy).toInt()
            val y1 = (y0 + 1).coerceAtMost(stripHeight - 1)
            val fy = sy - y0
            for (x in 0 until WIDTH) {
                val sx = ((x + 0.5f) * width / WIDTH - 0.5f).coerceIn(0f, (width - 1).toFloat())
                val x0 = floor(sx).toInt()
                val x1 = (x0 + 1).coerceAtMost(width - 1)
                val fx = sx - x0
                val topLine = strip[y0 * width + x0] * (1 - fx) + strip[y0 * width + x1] * fx
                val bottomLine = strip[y1 * width + x0] * (1 - fx) + strip[y1 * width + x1] * fx
                small[y * WIDTH + x] = (topLine * (1 - fy) + bottomLine * fy).toInt()
            }
        }

        repeat(PASSES) {
            boxBlur(small, WIDTH, smallHeight, RADIUS, horizontal = true)
            boxBlur(small, WIDTH, smallHeight, RADIUS, horizontal = false)
        }

        val out = Bitmap()
        out.allocPixels(ImageInfo(WIDTH, smallHeight, ColorType.N32, ColorAlphaType.UNPREMUL))
        val outBytes = ByteArray(small.size * 4)
        for (i in small.indices) {
            val p = small[i]
            val o = i * 4
            outBytes[o] = (p and 0xFF).toByte()
            outBytes[o + 1] = ((p shr 8) and 0xFF).toByte()
            outBytes[o + 2] = ((p shr 16) and 0xFF).toByte()
            outBytes[o + 3] = ((p shr 24) and 0xFF).toByte()
        }
        out.installPixels(outBytes)
        out.setImmutable()
        return out
    }

    /** One pass of a running-sum box blur along rows or columns, edges clamped. */
    private fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) height else width
        val length = if (horizontal) width else height
        val line = IntArray(length)
        val window = radius * 2 + 1
        for (l in 0 until lines) {
            fun at(i: Int) = if (horizontal) l * width + i else i * width + l
            for (i in 0 until length) line[i] = pixels[at(i)]
            var r = 0
            var g = 0
            var b = 0
            for (k in -radius..radius) {
                val p = line[k.coerceIn(0, length - 1)]
                r += p shr 16 and 0xFF
                g += p shr 8 and 0xFF
                b += p and 0xFF
            }
            for (i in 0 until length) {
                pixels[at(i)] = (0xFF shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                val out = line[(i - radius).coerceIn(0, length - 1)]
                val inn = line[(i + radius + 1).coerceIn(0, length - 1)]
                r += (inn shr 16 and 0xFF) - (out shr 16 and 0xFF)
                g += (inn shr 8 and 0xFF) - (out shr 8 and 0xFF)
                b += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }
}
