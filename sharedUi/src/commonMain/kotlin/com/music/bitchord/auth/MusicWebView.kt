package com.music.bitchord.auth

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * The in-app browser both sign-in modes open: Google's own login for
 * [WebSessionMode.SIGN_IN], YouTube Music itself for [WebSessionMode.SWITCH_CHANNEL],
 * and the capture of the live page's `ytcfg` when the listener confirms.
 *
 * The platform actual owns the WebView and the cookie jar — Android's
 * CookieManager, iOS's WKHTTPCookieStore — and speaks the common capture
 * protocol: [onPageReady] once the Music origin is showing, then
 * [onCaptured] or [onCaptureUnavailable] for each [captureRequest].
 */
@Composable
expect fun MusicWebView(
    mode: WebSessionMode,
    /** Cookie snapshot to install before opening an existing account's channel picker. */
    initialCookie: String?,
    /**
     * Raise to take the session from the page as it stands. Ignored at its
     * initial value, so arriving on the screen doesn't capture anything.
     */
    captureRequest: Int,
    /** True once a signed-in YouTube Music page is available for confirmation. */
    onPageReady: (Boolean) -> Unit,
    /** Told when a capture was asked for and there was no session to take. */
    onCaptureUnavailable: () -> Unit,
    onCaptured: (CapturedSession) -> Unit,
    modifier: Modifier = Modifier,
)
