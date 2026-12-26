@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.bitchord.data

import platform.Foundation.NSLog
import platform.Foundation.NSString

/**
 * The iOS standing of the track log: the same lines the JVM keeps, written to
 * the device log instead of a ring buffer. The resolver reads its refusals
 * back out of these lines when diagnosing a track that would not play, so the
 * calls keep the JVM's shapes — tag, message, and the track they are about.
 *
 * Every %@ argument is wrapped in NSString: a Kotlin String is not an ObjC
 * object, and Foundation traps inside -description on it — that was a launch
 * crash, seconds in, on the resolver's first warmed-up line.
 */
object TrackLog {

    fun d(tag: String, message: String, about: String? = null) {
        NSLog("%@ d: %@ %@", tag as NSString, message as NSString, (about ?: "") as NSString)
    }

    fun i(tag: String, message: String, about: String? = null) {
        NSLog("%@ i: %@ %@", tag as NSString, message as NSString, (about ?: "") as NSString)
    }

    fun w(tag: String, message: String, about: String? = null) {
        NSLog("%@ w: %@ %@", tag as NSString, message as NSString, (about ?: "") as NSString)
    }

    fun w(tag: String, message: String, error: Throwable, about: String? = null) {
        NSLog("%@ w: %@ (%@) %@", tag as NSString, message as NSString, (error.message ?: error.toString()) as NSString, (about ?: "") as NSString)
    }

    fun e(tag: String, message: String, about: String? = null) {
        NSLog("%@ e: %@ %@", tag as NSString, message as NSString, (about ?: "") as NSString)
    }

    fun e(tag: String, message: String, error: Throwable, about: String? = null) {
        NSLog("%@ e: %@ (%@) %@", tag as NSString, message as NSString, (error.message ?: error.toString()) as NSString, (about ?: "") as NSString)
    }
}
