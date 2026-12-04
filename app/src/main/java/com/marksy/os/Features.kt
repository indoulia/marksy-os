package com.marksy.os

/** Parked features: the code stays, but nothing of it runs or shows while its switch is off. */
object Features {
    /** Inbox and every general-notification feature. Off: only tip messages are captured (owner 2026-12-03). */
    val INBOX: Boolean = false

    /** Trading-only Ask: fixed questions answered from tips, sources, portfolio and market data; no notifications, model or voice. */
    val ASK_TRADING: Boolean = true

    /** Stock-page Probability gauge: an unmeasured BASELINE-001 number (owner 2026-12-03). */
    val PROBABILITY_GAUGE: Boolean = false
}
