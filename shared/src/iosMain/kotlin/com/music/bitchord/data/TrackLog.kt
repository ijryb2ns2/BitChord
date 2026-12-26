@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.bitchord.data

import platform.Foundation.NSLog

/**
 * The iOS standing of the track log: the same lines the JVM keeps, written to
 * the device log instead of a ring buffer. The resolver reads its refusals
 * back out of these lines when diagnosing a track that would not play, so the
 * calls keep the JVM's shapes — tag, message, and the track they are about.
 */
object TrackLog {

    fun d(tag: String, message: String, about: String? = null) {
        NSLog("%@ d: %@ %@", tag, message, about ?: "")
    }

    fun i(tag: String, message: String, about: String? = null) {
        NSLog("%@ i: %@ %@", tag, message, about ?: "")
    }

    fun w(tag: String, message: String, about: String? = null) {
        NSLog("%@ w: %@ %@", tag, message, about ?: "")
    }

    fun w(tag: String, message: String, error: Throwable, about: String? = null) {
        NSLog("%@ w: %@ (%@) %@", tag, message, (error.message ?: error.toString()), about ?: "")
    }

    fun e(tag: String, message: String, about: String? = null) {
        NSLog("%@ e: %@ %@", tag, message, about ?: "")
    }

    fun e(tag: String, message: String, error: Throwable, about: String? = null) {
        NSLog("%@ e: %@ (%@) %@", tag, message, (error.message ?: error.toString()), about ?: "")
    }
}
