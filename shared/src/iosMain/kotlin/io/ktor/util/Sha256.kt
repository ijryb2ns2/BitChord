package io.ktor.util

/**
 * The Darwin transport at this ktor version ships no `io.ktor.util.sha256`,
 * which the vendored InnerTubeX extractor asks through. The app's own
 * FIPS 180-4 implementation (verified against hashlib) stands in.
 */
fun sha256(bytes: ByteArray): ByteArray = com.music.bitchord.data.sha256(bytes)
