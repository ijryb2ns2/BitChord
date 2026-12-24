package com.music.bitchord.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.screens.settingsSdkInt

/**
 * Whether this build may draw the liquid-glass treatment: Android S and up,
 * asked through the platform seam so common code never sees `Build`.
 * The default reads the live SDK level, which is what every call site wants.
 */
fun isGlassSupported(sdkInt: Int = settingsSdkInt): Boolean = sdkInt >= 31

/** Whether the liquid glass nav bar is turned on — see [AppSettings.liquidGlass]. */
val LocalLiquidGlassEnabled = staticCompositionLocalOf { false }

/**
 * The hairline along a bar's edge, and what stands in for the glass rim
 * wherever the glass itself is not drawn.
 *
 * A surface filled with the theme's own `surface` colour has no edge of its own
 * against a dark page — it is the same near-black the page is. The glass gets
 * its edge from the highlight, and this is that edge for everything that does
 * not.
 */
internal val GLASS_EDGE_WIDTH = 0.5.dp
internal val GLASS_EDGE_COLOR = Color.White.copy(alpha = 0.10f)

/**
 * Icon and label colour for content sitting on a glass surface.
 *
 * Glass shows whatever is behind it rather than the theme's surface colour, so
 * the usual onSurface greys have nothing dependable to sit against. Pure black
 * or white off the theme's luminance is the only tint that holds against
 * arbitrary artwork, and it is what Echo's own glass nav bar uses.
 */
@Composable
fun glassContentColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) Color.Black else Color.White

/**
 * Renders this composable as a liquid glass surface sampling the app backdrop.
 * The real shader pipeline is Android-only (RenderEffect); iOS and desktop
 * return the receiver unchanged — glass is unsupported there, and every call
 * site already gates on [isGlassSupported].
 */
@Composable
expect fun Modifier.liquidGlass(
    shape: CornerBasedShape,
    /** Drawn over the glass in place of the theme's default tint, when set. */
    surfaceTint: Color? = null,
): Modifier
