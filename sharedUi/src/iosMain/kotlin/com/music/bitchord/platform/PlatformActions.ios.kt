@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.bitchord.platform

import kotlinx.cinterop.useContents
import platform.Foundation.NSURL
import platform.Foundation.*
import platform.QuartzCore.*
import platform.UIKit.*
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private fun rootViewController(): UIViewController? {
    val app = UIApplication.sharedApplication
    val window = app.keyWindow ?: app.windows.firstOrNull() as? UIWindow
    return window?.rootViewController
}

private fun presentFromRoot(controller: UIViewController) {
    val root = rootViewController() ?: return
    var presented = root
    while (true) {
        val next = presented.presentedViewController ?: break
        presented = next
    }
    presented.presentViewController(controller, animated = true, completion = null)
}

actual fun showToast(text: String) {
    dispatch_async(dispatch_get_main_queue()) {
        val alert = UIAlertController.createWithTitle(
            title = null,
            message = text,
            preferredStyle = UIAlertControllerStyleAlert,
        )
        presentFromRoot(alert)
        NSTimer.scheduledTimerWithTimeInterval(
            interval = 1.5,
            repeats = false,
        ) { _ ->
            alert.dismissViewControllerAnimated(true, completion = null)
        }
    }
}

actual fun openUrl(url: String) {
    dispatch_async(dispatch_get_main_queue()) {
        val ns = NSURL.URLWithString(url) ?: return@dispatch_async
        UIApplication.sharedApplication.openURL(
            ns,
            options = emptyMap<Any?, Any>(),
            completionHandler = null,
        )
    }
}

actual fun shareText(text: String) {
    dispatch_async(dispatch_get_main_queue()) {
        val controller = UIActivityViewController(
            activityItems = listOf(text),
            applicationActivities = null,
        )
        val popover = controller.popoverPresentationController
        val root = rootViewController()
        if (popover != null && root != null) {
            // sourceView alone: the popover's default rect is the view's bounds,
            // which anchors the sheet without writing a CGRect from Kotlin.
            popover.sourceView = root.view
        }
        presentFromRoot(controller)
    }
}

actual fun takePersistableTreePermission(uri: String) {
    // iOS grants document access through the URL itself: starting the
    // security-scoped read here is the counterpart of Android's persisted
    // grant, and the caller keeps the URL in settings as Android keeps the
    // persisted permission.
    val ns = NSURL.URLWithString(uri) ?: return
    ns.startAccessingSecurityScopedResource()
}
