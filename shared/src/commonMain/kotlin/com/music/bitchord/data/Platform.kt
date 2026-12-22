package com.music.bitchord.data

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig

// ── Clocks ────────────────────────────────────────────────────────────────────

/**
 * Monotonic clock in nanoseconds — `System.nanoTime()` on the JVM targets.
 * Never goes backwards; only differences are meaningful.
 */
expect fun nanoTime(): Long

/** Wall clock milliseconds since the epoch — `System.currentTimeMillis()` on the JVM targets. */
expect fun currentTimeMillis(): Long

// ── Crypto & text ─────────────────────────────────────────────────────────────

/** SHA-1 digest — `MessageDigest.getInstance("SHA-1")` on the JVM targets. */
expect fun sha1(bytes: ByteArray): ByteArray

/** SHA-256 digest — `MessageDigest.getInstance("SHA-256")` on the JVM targets. */
expect fun sha256(bytes: ByteArray): ByteArray

/** Unicode Normalization Form D (canonical decomposition). */
expect fun normalizeNfd(text: String): String

/** Unicode Normalization Form KC (canonical composition, compatibility). */
expect fun normalizeNfkc(text: String): String

// ── Concurrency ───────────────────────────────────────────────────────────────

/** An atomic counter — `java.util.concurrent.atomic.AtomicLong` on the JVM targets. */
expect class AtomicLong(initialValue: Long) {
    fun get(): Long
    fun incrementAndGet(): Long
}

/**
 * A mutual-exclusion lock around a block — `synchronized` on the JVM targets,
 * an `NSLock` on the iOS targets.
 */
expect class PlatformLock() {
    fun <T> withLock(block: () -> T): T
}

/**
 * A thread-safe hash map — `java.util.concurrent.ConcurrentHashMap` on the
 * JVM targets, a lock-guarded map on the iOS targets.
 */
expect class ConcurrentHashMap<K, V>() : MutableMap<K, V> {
    fun putIfAbsent(key: K, value: V): V?
    fun computeIfAbsent(key: K, mappingFunction: (K) -> V): V
    fun merge(key: K, value: V, remappingFunction: (V, V) -> V): V
}

/** A thread-safe set — `ConcurrentHashMap.newKeySet()` on the JVM targets. */
expect fun <E> concurrentKeySet(): MutableSet<E>

// ── HTTP ──────────────────────────────────────────────────────────────────────

/**
 * The shared [HttpClient] factory. On the JVM targets this rides the same
 * preconfigured OkHttp instance the player streams through (see `Http`); on
 * iOS it is the Darwin engine. [block] installs the common configuration.
 */
expect fun platformHttpClient(block: HttpClientConfig<*>.() -> Unit): HttpClient

// ── Locale ────────────────────────────────────────────────────────────────────

/** The platform's locale services, so callers never touch `java.util.Locale`. */
expect object PlatformLocale {
    /** BCP-47 tag of the default (device/app) locale — `Locale.getDefault().toLanguageTag()`. */
    fun defaultTag(): String

    /** [languageTag] spelled in the reader's language — `Locale.forLanguageTag(...).getDisplayName(...)`. */
    fun displayName(languageTag: String, inLanguageTag: String): String

    /** `text.uppercase(Locale.getDefault())`. */
    fun uppercaseDefault(text: String): String

    /** `String.format(Locale.getDefault(), "%+.1f s", seconds)` — signed, one decimal, local decimal mark. */
    fun formatSignedSeconds(seconds: Float): String

    /** `char.titlecase(Locale.forLanguageTag(inLanguageTag))`. */
    fun titlecaseFirstChar(char: Char, inLanguageTag: String): String
}

/** `text.uppercase(Locale.getDefault())` — spelled as a suffix so call sites keep their shape. */
fun String.uppercaseSystemDefault(): String = PlatformLocale.uppercaseDefault(this)

// ── Common helpers ────────────────────────────────────────────────────────────

/**
 * Put [value] under [key] only if the key is absent; returns the value that
 * was already there, or null once stored. The JVM's maps carry this as a
 * member (so the member wins there); the common maps get it from here.
 */
fun <K, V> MutableMap<K, V>.putIfAbsent(key: K, value: V): V? {
    val previous = get(key)
    if (previous == null) put(key, value)
    return previous
}

/**
 * `String.format(Locale.ROOT, "%.1f", value)` — the decimal mark is always
 * `.`, half-up rounding, never scientific notation. Only non-negative values
 * that fit a handful of digits (sample rates, kHz readouts) reach this.
 */
fun formatOneDecimal(value: Float): String {
    val sign = if (value < 0f) "-" else ""
    val rounded = kotlin.math.round(kotlin.math.abs(value) * 10.0) / 10.0
    // Whole doubles print as "48.0", which "%.1f" agrees with; the inputs here
    // (sample rates, kHz readouts) are far below the range where Kotlin would
    // switch to scientific notation.
    return sign + rounded.toString()
}

/**
 * `java.net.URLDecoder.decode(value, "UTF-8")` — percent escapes decoded as
 * UTF-8 bytes, `+` read as a space. Innertube's `params` travel this way.
 */
expect fun urlDecode(value: String): String

/**
 * The dispatcher blocking I/O is launched on — `Dispatchers.IO` on the JVM
 * targets. iOS has no bounded IO pool of its own, so its actual hands back
 * the default pool instead.
 */
expect fun ioDispatcher(): kotlinx.coroutines.CoroutineDispatcher
