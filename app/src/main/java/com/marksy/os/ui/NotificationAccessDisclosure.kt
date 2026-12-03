package com.marksy.os.ui

/** What notification access is used for, shown before the system access screen. Keep in step with CaptureGate and the privacy policy. */
internal object NotificationAccessDisclosure {
    val LINES = listOf(
        "Notification access lets Marksy see the notifications other apps post on this phone.",
        "Marksy uses it for one thing: finding stock tips. A notification that is not a tip is ignored and not stored.",
        "A tip is saved on this phone. Tips from public channels, groups and broker apps are also sent to the Marksy server so they can be tracked and scored. One-to-one chats, option tips, and your own orders and account alerts never leave the phone.",
        "Marksy does not keep OTPs, PINs or passwords.",
        "You can turn this off at any time in Android settings."
    )
}
