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

actual fun sha256(bytes: ByteArray): ByteArray =
    java.security.MessageDigest.getInstance("SHA-256").digest(bytes)

actual fun normalizeNfd(text: String): String =
    java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)

actual fun normalizeNfkc(text: String): String =
    java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)

actual typealias AtomicLong = java.util.concurrent.atomic.AtomicLong

actual class PlatformLock actual constructor() {
    actual fun <T> withLock(block: () -> T): T = synchronized(this, block)
}

// A wrapper rather than a typealias: the expect class's computeIfAbsent and
// merge take plain Kotlin function types, which java.util.function.Function
// and BiFunction are not — the actualization checker never accepted the raw
// Java class. java.util.concurrent.ConcurrentHashMap stays the storage, so the
// concurrency guarantees are the platform's own.
actual class ConcurrentHashMap<K, V> actual constructor() : MutableMap<K, V> {
    private val delegate = java.util.concurrent.ConcurrentHashMap<K, V>()

    override val size: Int get() = delegate.size
    override fun isEmpty(): Boolean = delegate.isEmpty()
    override fun containsKey(key: K): Boolean = delegate.containsKey(key)
    override fun containsValue(value: V): Boolean = delegate.containsValue(value)
    override fun get(key: K): V? = delegate[key]
    override fun put(key: K, value: V): V? = delegate.put(key, value)
    override fun remove(key: K): V? = delegate.remove(key)
    override fun putAll(from: Map<out K, V>): Unit = delegate.putAll(from)
    override fun clear(): Unit = delegate.clear()
    override val keys: MutableSet<K> get() = delegate.keys
    override val values: MutableCollection<V> get() = delegate.values
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = delegate.entries

    actual fun putIfAbsent(key: K, value: V): V? = delegate.putIfAbsent(key, value)

    // Manual rather than delegate.computeIfAbsent/merge: java.util.function's
    // SAM types actualize against the expect's plain Kotlin function types only
    // under a nullability mismatch (V vs V & Any). The bodies follow
    // java.util.concurrent.ConcurrentHashMap's own semantics — and the iOS
    // actual implements the same shapes.
    actual fun computeIfAbsent(key: K, mappingFunction: (K) -> V): V {
        val existing = delegate[key]
        if (existing != null) return existing
        val created = mappingFunction(key)
        delegate[key] = created
        return created
    }

    actual fun merge(key: K, value: V, remappingFunction: (V, V) -> V): V {
        val existing = delegate[key]
        if (existing == null) {
            delegate[key] = value
            return value
        }
        val merged = remappingFunction(existing, value)
        delegate[key] = merged
        return merged
    }
}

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

actual fun ioDispatcher(): kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO
