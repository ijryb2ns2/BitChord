package com.music.bitchord.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

const val MUSIC_ORIGIN = "https://music.youtube.com"

/** Google's own login, pointed back at the Music origin for the session. */
const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin" +
        "?ltmpl=music&service=youtube&prompt=select_account" +
    "&continue=https%3A%2F%2Fmusic.youtube.com%2F"

/** Whether [url] is the Music origin — the only place a session can be read. */
fun isMusicOrigin(url: String?): Boolean = url?.startsWith(MUSIC_ORIGIN) == true

/**
 * The identity of the page as the page itself has it.
 *
 * Returns an object rather than a string so the WebView serialises it — a
 * probe that stringified its own result would come back double-encoded. A page
 * without `ytcfg` (an error page, a redirect that hasn't landed) returns null,
 * which is a fine answer and not an error.
 *
 * iOS wraps this in `JSON.stringify(...)` before evaluating so both platforms
 * hand [buildCapturedSession] the same encoded shape.
 */
const val YTCFG_PROBE = """
(function () {
  try {
    if (!window.ytcfg || !window.ytcfg.get) return null;
    var get = function (key) {
      var value = window.ytcfg.get(key);
      return (value === undefined || value === null || value === '') ? null : String(value);
    };
    return {
      loggedIn: String(!!window.ytcfg.get('LOGGED_IN')),
      pageId: get('DELEGATED_SESSION_ID'),
      dataSyncId: get('DATASYNC_ID'),
      authUser: get('SESSION_INDEX'),
      visitorData: get('VISITOR_DATA'),
      clientVersion: get('INNERTUBE_CLIENT_VERSION')
    };
  } catch (e) {
    return null;
  }
})()
"""

private val json = Json { ignoreUnknownKeys = true }

/**
 * The probe's result as a session to capture, or null when the page has no
 * signed-in identity to take — the caller should leave the screen open rather
 * than saving something that cannot sign a request. See [cookieHasApiSid].
 */
fun buildCapturedSession(cookie: String, probeResult: String?): CapturedSession? {
    val config = probeResult?.let { raw ->
        runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
    } ?: return null
    val loggedIn = config["loggedIn"].let {
        it is JsonPrimitive && it.content == "true"
    }
    if (!loggedIn) return null
    val pageId = config.string("pageId")
    return CapturedSession(
        cookie = cookie,
        // A delegated identity is the most specific answer the live page can
        // give. Otherwise normalise its DATASYNC_ID.
        dataSyncId = pageId ?: normalizeDataSyncId(config.string("dataSyncId")),
        pageId = pageId,
        authUser = config.string("authUser"),
        visitorData = config.string("visitorData"),
        clientVersion = config.string("clientVersion"),
        loggedIn = true,
    )
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
