@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.bitchord.platform

import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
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
        val window = UIApplication.sharedApplication.keyWindow ?: return@dispatch_async
        val label = UILabel()
        label.numberOfLines = 0
        label.textAlignment = NSTextAlignmentCenter
        label.textColor = UIColor.whiteColor
        label.backgroundColor = UIColor.colorWithRed(0.11, green = 0.11, blue = 0.13, alpha = 0.95)
        label.text = text
        label.layer.cornerRadius = 16.0
        label.layer.masksToBounds = true
        window.addSubview(label)
        val screenW = window.bounds.useContents { size.width }
        val screenH = window.bounds.useContents { size.height }
        val maxW = screenW - 48.0
        val fit = label.sizeThatFits(CGSizeMake(maxW, 1000.0))
        val w = fit.useContents { width } + 32.0
        val h = fit.useContents { height } + 24.0
        label.frame = CGRectMake((screenW - w) / 2.0, screenH - h - 120.0, w, h)
        UIView.animateWithDuration(
            duration = 0.25,
            animations = { label.alpha = 0.7 },
            completion = {
                UIView.animateWithDuration(
                    duration = 0.3,
                    animations = { label.alpha = 0.0 },
                    completion = { label.removeFromSuperview() },
                )
            },
        )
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
            popover.sourceView = root.view
            popover.sourceRect = CGRectMake(
                root.view.bounds.useContents { size.width } / 2.0,
                root.view.bounds.useContents { size.height } / 2.0,
                1.0,
                1.0,
            )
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
