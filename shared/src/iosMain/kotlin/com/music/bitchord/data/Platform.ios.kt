package com.music.bitchord.data

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.darwin.Darwin
import platform.Foundation.*

// ── Clocks ────────────────────────────────────────────────────────────────────

actual fun nanoTime(): Long =
    (NSProcessInfo.processInfo.systemUptime * 1_000_000_000.0).toLong()

actual fun currentTimeMillis(): Long =
    (NSDate().timeIntervalSince1970() * 1000.0).toLong()

// ── Crypto & text ─────────────────────────────────────────────────────────────

/**
 * SHA-1, the standard FIPS 180-4 shape — the same twenty bytes
 * `MessageDigest.getInstance("SHA-1")` returns on the JVM targets, so the
 * SAPISID signature Innertube builds matches byte for byte.
 */
actual fun sha1(bytes: ByteArray): ByteArray {
    var h0 = 0x67452301
    var h1 = 0xEFCDAB89.toInt()
    var h2 = 0x98BADCFE.toInt()
    var h3 = 0x10325476
    var h4 = 0xC3D2E1F0.toInt()

    val messageLength = bytes.size
    // One 0x80 byte, zeros to the length field, then the 64-bit bit count.
    val paddedLength = ((messageLength + 8) / 64 + 1) * 64
    val padded = ByteArray(paddedLength)
    bytes.copyInto(padded)
    padded[messageLength] = 0x80.toByte()
    val bitCount = messageLength.toLong() shl 3
    for (i in 0 until 8) {
        padded[paddedLength - 1 - i] = ((bitCount ushr (8 * i)) and 0xFF).toByte()
    }

    val w = IntArray(80)
    var chunk = 0
    while (chunk < paddedLength) {
        for (i in 0 until 16) {
            val o = chunk + i * 4
            w[i] = ((padded[o].toInt() and 0xFF) shl 24) or
                ((padded[o + 1].toInt() and 0xFF) shl 16) or
                ((padded[o + 2].toInt() and 0xFF) shl 8) or
                (padded[o + 3].toInt() and 0xFF)
        }
        for (i in 16 until 80) {
            val x = w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]
            w[i] = (x shl 1) or (x ushr 31)
        }
        var a = h0
        var b = h1
        var c = h2
        var d = h3
        var e = h4
        for (i in 0 until 80) {
            val f: Int
            val k: Int
            when {
                i < 20 -> {
                    f = (b and c) or (b.inv() and d)
                    k = 0x5A827999
                }
                i < 40 -> {
                    f = b xor c xor d
                    k = 0x6ED9EBA1
                }
                i < 60 -> {
                    f = (b and c) or (b and d) or (c and d)
                    k = 0x8F1BBCDC.toInt()
                }
                else -> {
                    f = b xor c xor d
                    k = 0xCA62C1D6.toInt()
                }
            }
            val temp = ((a shl 5) or (a ushr 27)) + f + e + k + w[i]
            e = d
            d = c
            c = (b shl 30) or (b ushr 2)
            b = a
            a = temp
        }
        h0 += a
        h1 += b
        h2 += c
        h3 += d
        h4 += e
        chunk += 64
    }

    val digest = ByteArray(20)
    fun put(value: Int, at: Int) {
        digest[at] = (value ushr 24).toByte()
        digest[at + 1] = (value ushr 16).toByte()
        digest[at + 2] = (value ushr 8).toByte()
        digest[at + 3] = value.toByte()
    }
    put(h0, 0)
    put(h1, 4)
    put(h2, 8)
    put(h3, 12)
    put(h4, 16)
    return digest
}

actual fun normalizeNfd(text: String): String =
    (text as NSString).decomposedStringWithCanonicalMapping

actual fun normalizeNfkc(text: String): String =
    (text as NSString).precomposedStringWithCompatibilityMapping

// ── Concurrency ───────────────────────────────────────────────────────────────

actual class AtomicLong actual constructor(initialValue: Long) {
    private val lock = NSLock()
    private var value: Long = initialValue

    actual fun get(): Long {
        lock.lock()
        try {
            return value
        } finally {
            lock.unlock()
        }
    }

    actual fun incrementAndGet(): Long {
        lock.lock()
        try {
            value += 1
            return value
        } finally {
            lock.unlock()
        }
    }
}

actual class PlatformLock actual constructor() {
    private val lock = NSLock()

    actual fun <T> withLock(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}

/**
 * The concurrent map the JVM targets get from `java.util.concurrent`:
 * every operation runs under one [NSLock]. The keys/values/entries views are
 * snapshots — nothing in the app mutates a map through them, and snapshot
 * iteration matches the weakly consistent reads ConcurrentHashMap offers well
 * enough for the caches here.
 */
actual class ConcurrentHashMap<K, V> actual constructor() : MutableMap<K, V> {
    private val lock = NSLock()
    private val delegate = LinkedHashMap<K, V>()

    private inline fun <T> guarded(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }

    override val size: Int
        get() = guarded { delegate.size }

    override fun isEmpty(): Boolean = guarded { delegate.isEmpty() }

    override fun containsKey(key: K): Boolean = guarded { delegate.containsKey(key) }

    override fun containsValue(value: V): Boolean = guarded { delegate.containsValue(value) }

    override fun get(key: K): V? = guarded { delegate[key] }

    override fun put(key: K, value: V): V? = guarded { delegate.put(key, value) }

    override fun remove(key: K): V? = guarded { delegate.remove(key) }

    override fun putAll(from: Map<out K, V>): Unit = guarded { delegate.putAll(from) }

    override fun clear(): Unit = guarded { delegate.clear() }

    override val keys: MutableSet<K>
        get() = guarded { delegate.keys.toMutableSet() }

    override val values: MutableCollection<V>
        get() = guarded { delegate.values.toMutableList() }

    override val entries: MutableSet<MutableMap.MutableEntry<K, V>>
        get() = guarded { delegate.entries.mapTo(mutableSetOf()) { MutableEntryWrapper(it) } }

    actual fun putIfAbsent(key: K, value: V): V? = guarded {
        val existing = delegate[key]
        if (existing == null) delegate[key] = value
        existing
    }

    actual fun computeIfAbsent(key: K, mappingFunction: (K) -> V): V = guarded {
        val existing = delegate[key]
        if (existing != null) {
            existing
        } else {
            val created = mappingFunction(key)
            delegate[key] = created
            created
        }
    }

    actual fun merge(key: K, value: V, remappingFunction: (V, V) -> V): V = guarded {
        val existing = delegate[key]
        if (existing == null) {
            delegate[key] = value
            value
        } else {
            val merged = remappingFunction(existing, value)
            delegate[key] = merged
            merged
        }
    }

    private class MutableEntryWrapper<K, V>(private val inner: MutableMap.MutableEntry<K, V>) : MutableMap.MutableEntry<K, V> {
        override val key: K get() = inner.key
        override val value: V get() = inner.value
        override fun setValue(newValue: V): V = inner.setValue(newValue)
        override fun equals(other: Any?): Boolean = inner == other
        override fun hashCode(): Int = inner.hashCode()
        override fun toString(): String = inner.toString()
    }
}

actual fun <E> concurrentKeySet(): MutableSet<E> = LockedKeySet()

private class LockedKeySet<E> : MutableSet<E> {
    private val lock = NSLock()
    private val delegate = LinkedHashSet<E>()

    private inline fun <T> guarded(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }

    override val size: Int get() = guarded { delegate.size }
    override fun isEmpty(): Boolean = guarded { delegate.isEmpty() }
    override fun contains(element: E): Boolean = guarded { delegate.contains(element) }
    override fun containsAll(elements: Collection<E>): Boolean = guarded { delegate.containsAll(elements) }
    override fun add(element: E): Boolean = guarded { delegate.add(element) }
    override fun remove(element: E): Boolean = guarded { delegate.remove(element) }
    override fun addAll(elements: Collection<E>): Boolean = guarded { delegate.addAll(elements) }
    override fun removeAll(elements: Collection<E>): Boolean = guarded { delegate.removeAll(elements) }
    override fun retainAll(elements: Collection<E>): Boolean = guarded { delegate.retainAll(elements) }
    override fun clear(): Unit = guarded { delegate.clear() }
    override fun iterator(): MutableIterator<E> = delegate.iterator()
    override fun equals(other: Any?): Boolean = guarded { delegate == other }
    override fun hashCode(): Int = guarded { delegate.hashCode() }
    override fun toString(): String = guarded { delegate.toString() }
}

// ── HTTP ──────────────────────────────────────────────────────────────────────

actual fun platformHttpClient(block: HttpClientConfig<*>.() -> Unit): HttpClient =
    HttpClient(Darwin) { block() }

// ── Locale ────────────────────────────────────────────────────────────────────

actual object PlatformLocale {
    actual fun defaultTag(): String =
        NSLocale.currentLocale.localeIdentifier.replace('_', '-')

    actual fun displayName(languageTag: String, inLanguageTag: String): String {
        val locale = NSLocale(localeIdentifier = inLanguageTag)
        return locale.displayNameForKey(NSLocaleLanguageCode, languageTag) ?: languageTag
    }

    actual fun uppercaseDefault(text: String): String =
        (text as NSString).localizedUppercaseString

    actual fun formatSignedSeconds(seconds: Float): String {
        val sign = if (seconds < 0f) "-" else "+"
        val rounded = kotlin.math.round(kotlin.math.abs(seconds) * 10.0) / 10.0
        val separator = (NSLocale.currentLocale.objectForKey(NSLocaleDecimalSeparator) as? String) ?: "."
        val whole = kotlin.math.floor(rounded).toLong()
        val fraction = ((rounded - whole) * 10.0).toLong()
        return "$sign$whole$separator$fraction s"
    }

    actual fun titlecaseFirstChar(char: Char, inLanguageTag: String): String {
        val text = char.toString()
        val locale = NSLocale(localeIdentifier = inLanguageTag)
        return (text as NSString).capitalizedStringWithLocale(locale)
    }
}

// ── URL & dispatching ─────────────────────────────────────────────────────────

actual fun urlDecode(value: String): String {
    // '+' is a space before anything else — java.net.URLDecoder reads it so,
    // while Foundation's decoder would leave the plus standing.
    val unplus = value.replace('+', ' ')
    return (unplus as NSString).stringByRemovingPercentEncoding ?: unplus
}

actual fun ioDispatcher(): kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default
