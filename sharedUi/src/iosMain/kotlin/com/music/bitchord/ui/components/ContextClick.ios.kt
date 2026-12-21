package com.music.bitchord.ui.components

import androidx.compose.ui.Modifier

// A phone holds a card to get its menu — iOS has no secondary button either,
// so, exactly as on Android, the long press is the whole gesture.
actual fun Modifier.contextClick(onClick: (() -> Unit)?): Modifier = this
