package com.music.bitchord.ui.components

import com.music.bitchord.ui.screens.settingsSdkInt

/**
 * Whether this build may draw the liquid-glass treatment: Android S and up,
 * asked through the platform seam so common code never sees `Build`.
 * The default reads the live SDK level, which is what every call site wants.
 */
fun isGlassSupported(sdkInt: Int = settingsSdkInt): Boolean = sdkInt >= 31
