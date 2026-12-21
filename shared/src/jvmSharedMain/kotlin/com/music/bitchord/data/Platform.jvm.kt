package com.music.bitchord.data

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import java.util.Locale

// The JVM actuals keep the original platform calls byte-for-byte: Android and
// the desktop build behave exactly as before, and only the iOS target gets
// equivalents written elsewhere.

actual fun nanoTime(): Long = System.nanoTime()

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun sha1(bytes: ByteArray): ByteArray =
    java.security.MessageDigest.getInstance("SHA-1").digest(bytes)

actual fun normalizeNfd(text: String): String =
    java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)

actual fun normalizeNfkc(text: String): String =
    java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)

actual typealias AtomicLong = java.util.concurrent.atomic.AtomicLong

actual class PlatformLock actual constructor() {
    actual fun <T> withLock(block: () -> T): T = synchronized(this, block)
}

actual typealias ConcurrentHashMap<K, V> = java.util.concurrent.ConcurrentHashMap<K, V>

actual fun <E> concurrentKeySet(): MutableSet<E> =
    java.util.concurrent.ConcurrentHashMap.newKeySet()

actual fun platformHttpClient(block: HttpClientConfig<*>.() -> Unit): HttpClient =
    HttpClient(OkHttp) {
        // Same OkHttp instance ExoPlayer streams through — see Http.
        engine { preconfigured = com.music.bitchord.data.Http.client }
        block()
    }

actual object PlatformLocale {
    actual fun defaultTag(): String = Locale.getDefault().toLanguageTag()

    actual fun displayName(languageTag: String, inLanguageTag: String): String =
        Locale.forLanguageTag(languageTag).getDisplayName(Locale.forLanguageTag(inLanguageTag))

    actual fun uppercaseDefault(text: String): String = text.uppercase(Locale.getDefault())

    actual fun formatSignedSeconds(seconds: Float): String =
        String.format(Locale.getDefault(), "%+.1f s", seconds)

    actual fun titlecaseFirstChar(char: Char, inLanguageTag: String): String =
        char.titlecase(Locale.forLanguageTag(inLanguageTag))
}

actual fun urlDecode(value: String): String = java.net.URLDecoder.decode(value, "UTF-8")

actual fun ioDispatcher(): kotlinx.coroutines.Dispatcher = kotlinx.coroutines.Dispatchers.IO
