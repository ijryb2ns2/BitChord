package com.music.bitchord.auth

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The phone's WebView behind the common screen — the original implementation. */
@Composable
actual fun MusicWebView(
    mode: WebSessionMode,
    initialCookie: String?,
    captureRequest: Int,
    onPageReady: (Boolean) -> Unit,
    onCaptureUnavailable: () -> Unit,
    onCaptured: (CapturedSession) -> Unit,
    modifier: Modifier,
) {
    YtMusicLoginScreen(
        mode = mode,
        initialCookie = initialCookie,
        onCaptured = onCaptured,
        modifier = modifier,
        captureRequest = captureRequest,
        onCaptureUnavailable = onCaptureUnavailable,
        onPageReady = onPageReady,
    )
}
