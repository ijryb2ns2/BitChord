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

actual fun sha256(bytes: ByteArray): ByteArray {
    // FIPS 180-4, written out the way this file writes SHA-1: no binding to
    // CommonCrypto, nothing that can drift with an SDK. All Int arithmetic —
    // overflow is the mod-2^32 the standard asks for.
    val k = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(), 0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(), 0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(), 0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(), 0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
    )
    var h0 = 0x6a09e667
    var h1 = 0xbb67ae85.toInt()
    var h2 = 0x3c6ef372
    var h3 = 0xa54ff53a.toInt()
    var h4 = 0x510e527f
    var h5 = 0x9b05688c.toInt()
    var h6 = 0x1f83d9ab
    var h7 = 0x5be0cd19.toInt()

    val messageLength = bytes.size
    val paddedLength = ((messageLength + 8) / 64 + 1) * 64
    val padded = ByteArray(paddedLength)
    bytes.copyInto(padded)
    padded[messageLength] = 0x80.toByte()
    val bitCount = messageLength.toLong() shl 3
    for (i in 0 until 8) {
        padded[paddedLength - 8 + i] = ((bitCount shr (8 * (7 - i))) and 0xFF).toByte()
    }

    val w = IntArray(64)
    for (chunk in padded.indices step 64) {
        for (i in 0 until 16) {
            val j = chunk + i * 4
            w[i] = ((padded[j].toInt() and 0xFF) shl 24) or
                ((padded[j + 1].toInt() and 0xFF) shl 16) or
                ((padded[j + 2].toInt() and 0xFF) shl 8) or
                (padded[j + 3].toInt() and 0xFF)
        }
        for (i in 16 until 64) {
            val x = w[i - 15]
            val s0 = (x rotr 7) xor (x rotr 18) xor (x ushr 3)
            val y = w[i - 2]
            val s1 = (y rotr 17) xor (y rotr 19) xor (y ushr 10)
            w[i] = w[i - 16] + s0 + w[i - 7] + s1
        }
        var a = h0; var b = h1; var c = h2; var d = h3
        var e = h4; var f = h5; var g = h6; var h = h7
        for (i in 0 until 64) {
            val s1 = (e rotr 6) xor (e rotr 11) xor (e rotr 25)
            val ch = (e and f) xor (e.inv() and g)
            val temp1 = h + s1 + ch + k[i] + w[i]
            val s0 = (a rotr 2) xor (a rotr 13) xor (a rotr 22)
            val maj = (a and b) xor (a and c) xor (b and c)
            val temp2 = s0 + maj
            h = g; g = f; f = e; e = d + temp1
            d = c; c = b; b = a; a = temp1 + temp2
        }
        h0 += a; h1 += b; h2 += c; h3 += d
        h4 += e; h5 += f; h6 += g; h7 += h
    }

    val out = ByteArray(32)
    val words = intArrayOf(h0, h1, h2, h3, h4, h5, h6, h7)
    for (i in 0 until 8) {
        for (j in 0 until 4) {
            out[i * 4 + j] = ((words[i] ushr (24 - 8 * j)) and 0xFF).toByte()
        }
    }
    return out
}

private infix fun Int.rotr(bits: Int): Int = (this ushr bits) or (this shl (32 - bits))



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
