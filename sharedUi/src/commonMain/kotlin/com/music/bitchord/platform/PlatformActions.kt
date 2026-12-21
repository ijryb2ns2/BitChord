package com.music.bitchord.platform

/**
 * The handful of things the screen root asks of the operating system that are
 * not composition: a toast, opening a URL, the share sheet, caching artwork
 * beside the tags that name it, and keeping read access to a picked document
 * tree. Each platform answers in its own idiom; the calls sit where the
 * Android code used `Context`, `Intent` and friends directly.
 */

/** A transient, self-dismissing message (Android's toast, iOS's overlay). */
expect fun showToast(text: String)

/** Hand [url] to the system — the browser, the auth redirect, a video page. */
expect fun openUrl(url: String)

/** Put [text] on the system share sheet. */
expect fun shareText(text: String)

/**
 * Download [sourceUrl] into the platform's artwork cache and return the local
 * file path, or null when there is nothing to cache. Installed once at start:
 * the tagger that owns the cache lives with the app, not the shared UI.
 */
object ArtworkCache {
    var fetch: (String?) -> String? = { null }
}

/**
 * Keep read access to a document-tree URI the user picked (Android persists
 * the grant; iOS security-scopes the URL it is about to read through).
 */
expect fun takePersistableTreePermission(uri: String)
