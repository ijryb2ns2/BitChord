package com.music.bitchord.auth

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSDate
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSHTTPCookieDomain
import platform.Foundation.NSHTTPCookieName
import platform.Foundation.NSHTTPCookiePath
import platform.Foundation.NSHTTPCookieValue
import platform.darwin.NSObject
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.distantPast
import platform.WebKit.WKHTTPCookieStore
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataTypeDiskCache
import platform.UIKit.UIDevice
import platform.WebKit.WKWebsiteDataStore

/**
 * The iOS browser behind the common screen: a [WKWebView] whose cookie jar is
 * the shared WKHTTPCookieStore the rest of the app's web work uses — one jar,
 * so a session captured here is the session requests sign with, and a jar
 * cleared here is really cleared (the flush Android needs has no equivalent;
 * the store persists on its own schedule).
 */
@OptIn(ExperimentalForeignApi::class)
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
    val currentOnPageReady by rememberUpdatedState(onPageReady)
    val currentOnUnavailable by rememberUpdatedState(onCaptureUnavailable)
    val currentOnCaptured by rememberUpdatedState(onCaptured)
    val webViewRef = remember { arrayOfNulls<WKWebView>(1) }
    // WKWebView keeps navigationDelegate weakly: an anonymous delegate built
    // inside the factory is released the moment the factory returns, so
    // didFinishNavigation never arrives, pageReady stays false, and the
    // "Use this profile" button never appears. The composition holds it.
    val delegate = remember {
        object : NSObject(), WKNavigationDelegateProtocol {
            override fun webView(
                webView: WKWebView,
                didFinishNavigation: WKNavigation?,
            ) {
                currentOnPageReady(isMusicOrigin(webView.URL?.absoluteString))
            }
        }
    }

    LaunchedEffect(captureRequest) {
        if (captureRequest == 0) return@LaunchedEffect
        val view = webViewRef[0]
        if (view == null) currentOnUnavailable()
        else captureFrom(view, currentOnCaptured, currentOnUnavailable)
    }

    UIKitView(
        factory = {
            WKWebView(frame = CGRectZero.readValue(), configuration = WKWebViewConfiguration()).apply {
                webViewRef[0] = this
                // Google's ServiceLogin refuses WebKit's raw embedded UA (it
                // stops at `Mobile/15E148`, with no Safari/Version tokens) and
                // answers with a "download Chrome" interstitial instead of the
                // sign-in form. Presenting mobile Safari's exact shape shows
                // the same page Android's WebView gets.
                customUserAgent = safariUserAgent()
                navigationDelegate = delegate
                val jar = configuration.websiteDataStore.httpCookieStore
                if (mode == WebSessionMode.SIGN_IN) {
                    // Forget the Google login this browser holds without
                    // visiting Google's logout endpoint — the same best-effort
                    // clearing Android does — then start from the login page.
                    clearGoogleCookies(jar) {
                        clearHttpCache(this) {
                            loadUrl(this, LOGIN_URL)
                        }
                    }
                } else {
                    initialCookie?.let { installGoogleCookies(jar, it) }
                    loadUrl(this, "$MUSIC_ORIGIN/")
                }
            }
        },
        modifier = modifier.fillMaxSize(),
    )
}

/** The iPhone Safari UA, with the device's own OS version in both tokens. */
private fun safariUserAgent(): String {
    val parts = UIDevice.currentDevice.systemVersion.split(".")
    val major = parts.getOrElse(0) { "17" }
    val minor = parts.getOrElse(1) { "0" }
    return "Mozilla/5.0 (iPhone; CPU iPhone OS ${major}_${minor} like Mac OS X) " +
        "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/$major.$minor " +
        "Mobile/15E148 Safari/604.1"
}

@OptIn(ExperimentalForeignApi::class)
private fun loadUrl(view: WKWebView, url: String) {
    val nsUrl = NSURL(string = url) ?: return
    view.loadRequest(NSURLRequest(uRL = nsUrl))
}

/**
 * Google's cookies only, by name domain rather than every cookie in the jar:
 * the store also holds the Last.fm and Discord logins from their own browsers,
 * and signing out of YouTube Music is not a reason to sign out of those.
 */
@OptIn(ExperimentalForeignApi::class)
internal fun clearGoogleCookies(jar: WKHTTPCookieStore, done: () -> Unit) {
    jar.getAllCookies { raw ->
        val google = (raw ?: emptyList<Any?>()).filterIsInstance<NSHTTPCookie>().filter { cookie ->
            val domain = cookie.domain.removePrefix(".")
            domain == "google.com" || domain.endsWith(".google.com") ||
                domain == "youtube.com" || domain.endsWith(".youtube.com")
        }
        if (google.isEmpty()) {
            done()
            return@getAllCookies
        }
        var remaining = google.size
        google.forEach { cookie ->
            jar.deleteCookie(cookie) {
                remaining--
                if (remaining <= 0) done()
            }
        }
    }
}

/** The HTTP cache Android's `clearCache(true)` drops on the way into sign-in. */
@OptIn(ExperimentalForeignApi::class)
private fun clearHttpCache(view: WKWebView, done: () -> Unit) {
    view.configuration.websiteDataStore.removeDataOfTypes(
        setOf(WKWebsiteDataTypeDiskCache),
        modifiedSince = NSDate.distantPast(),
        completionHandler = { done() },
    )
}

/**
 * Puts a saved account's Google cookies back in the jar before the channel
 * picker opens, so the picker shows that account rather than whoever signed in
 * last. The header carries no domains, so the few Google-owned names are
 * matched by name and everything else is set on YouTube — good enough for the
 * identities that sign a request, which is all the picker needs.
 */
@OptIn(ExperimentalForeignApi::class)
private fun installGoogleCookies(jar: WKHTTPCookieStore, cookieHeader: String) {
    cookieHeader.split(';').forEach { entry ->
        val name = entry.substringBefore('=').trim()
        val value = entry.substringAfter('=', "").trim()
        if (name.isEmpty() || value.isEmpty()) return@forEach
        val domain = if (name in GOOGLE_NAMES) ".google.com" else ".youtube.com"
        jar.setCookie(
            NSHTTPCookie.cookieWithProperties(mapOf<Any?, Any?>(
                        NSHTTPCookieName to name,
                        NSHTTPCookieValue to value,
                        NSHTTPCookieDomain to domain,
                        NSHTTPCookiePath to "/",
                    )) ?: return@forEach,
            completionHandler = {},
        )
    }
}

private val GOOGLE_NAMES = setOf(
    "SID", "HSID", "SSID", "APISID", "SAPISID", "NID", "DV",
    "__Secure-1PAPISID", "__Secure-3PSID", "__Secure-1PSID",
)

/**
 * Takes the session from [view], if it is holding one.
 *
 * @return whether there was one to take. False means the jar has no signing
 *   secret in it yet — the page is mid-login, or is not a YouTube page at all
 *   — and the caller should leave the screen open rather than saving something
 *   that cannot sign a request. See [cookieHasApiSid].
 */
@OptIn(ExperimentalForeignApi::class)
private fun captureFrom(
    view: WKWebView,
    onCaptured: (CapturedSession) -> Unit,
    onUnavailable: () -> Unit,
) {
    val jar = view.configuration.websiteDataStore.httpCookieStore
    jar.getAllCookies { raw ->
        val header = (raw ?: emptyList<Any?>()).filterIsInstance<NSHTTPCookie>()
            .filter { cookie ->
                val domain = cookie.domain.removePrefix(".")
                domain == "youtube.com" || domain.endsWith(".youtube.com")
            }
            .joinToString("; ") { "${it.name}=${it.value}" }
        if (header.isEmpty() || !cookieHasApiSid(header)) {
            onUnavailable()
            return@getAllCookies
        }
        // The probe returns an object; stringifying it here gives iOS the same
        // encoded shape Android's WebView hands the shared parser.
        view.evaluateJavaScript("JSON.stringify($YTCFG_PROBE)") { result, _ ->
            val captured = buildCapturedSession(header, result as? String)
            if (captured == null) {
                onUnavailable()
                return@evaluateJavaScript
            }
            onCaptured(captured)
        }
    }
}
