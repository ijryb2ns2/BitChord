package com.music.bitchord.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CornerBasedShape

/** No backdrop pipeline on desktop: the receiver is the whole answer. */
@Composable
actual fun Modifier.liquidGlass(
    shape: CornerBasedShape,
    surfaceTint: Color?,
): Modifier = this
