package com.marksy.os.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationClassifierTest {
    // Seen on device: 18 Outlook emails were REMINDERS/WORK because they said "reminder" or "meeting".
    @Test fun mailAppWordsLikeReminderOrMeetingStayEmailButDuesAndPromosDoNot() {
        fun cat(t: String, b: String) = NotificationClassifier.classify("com.microsoft.office.outlook", t, b).category
        assertEquals(NotificationClassifier.Category.EMAIL, cat("MySpace", "Timesheet update reminder for September 23,2026"))
        assertEquals(NotificationClassifier.Category.EMAIL, cat("Josh Mau", "Meeting moved to 3pm, join on Teams"))
        assertEquals(NotificationClassifier.Category.REMINDERS, cat("HDFC Bank", "Your card bill of Rs 4,210 is due on 5 Oct"))
        assertEquals(NotificationClassifier.Category.PROMOTIONS, cat("Myntra", "Flat 50% off, sale ends tonight"))
    }

    // Phone test 2026-12-05: a broker's service notice read as "Trading order detected" and a chat app's unread roll-up was captured.
    @Test fun aBrokerNoticeAndAChatRollUpAreNeitherTradesNorCalls() {
        fun cat(pkg: String, t: String, b: String) = NotificationClassifier.classify(pkg, t, b).category
        val notice = "Effective 1st Jan, bracket and cover orders with stop loss will no longer be available on the old app"
        assertEquals(NotificationClassifier.Category.OTHER, cat("com.fivepaisa.trade", "Important update", notice))
        assertEquals(NotificationClassifier.Category.OTHER, cat("com.example.news", "Update", "Effective 1st Jan, buy orders with stop loss will no longer be available"))
        assertEquals(NotificationClassifier.Category.TRADING, cat("com.fivepaisa.trade", "Order executed", "Your buy order for 10 ABC is executed at 100"))
        assertEquals(NotificationClassifier.Category.TRADING, cat("com.example.sms", "AD-TIPS", "BUY ABC entry 100 target 110 sl 95, effective from 10 am"))

        assertEquals(NotificationClassifier.Category.MESSAGES, cat("com.whatsapp", "Stock group", "529 new messages from 206 chats"))
        assertTrue(NotificationClassifier.isChatSummary("Stock group", "Hi\n3 messages from 2 chats"))
        assertTrue(NotificationClassifier.isChatSummary("WhatsApp", "12 new messages"))
        assertEquals(false, NotificationClassifier.isChatSummary("Stock group", "BUY ABC at 100 target 110 sl 95"))
        // One chat's own notification can carry a bare count as summary text; its messages are still real.
        assertEquals(false, NotificationClassifier.isChatSummary("Stock group", "BUY ABC at 100 target 110 sl 95\n5 new messages"))
        assertEquals(false, NotificationClassifier.isChatSummary("12 new messages", "BUY ABC at 100 target 110 sl 95"))
    }

    @Test fun tradingNotificationIsTrading() {
        val result = NotificationClassifier.classify("com.upstox.pro", "Order Executed", "BUY 10 RELIANCE")
        assertEquals(NotificationClassifier.Category.TRADING, result.category)
        assertTrue(result.confidence >= .9f)
    }

    @Test fun tradingLanguageFromUnknownPackageIsNotRoutedAsTrading() {
        val result = NotificationClassifier.classify("com.example.broker", "Trade Executed", "SELL 5 TCS")
        assertEquals(NotificationClassifier.Category.OTHER, result.category)
    }

    // Phase 4b kept text-based call-spotting off the phone for broker packages (still true: they stay MARKET below).
    // fix/trading-call-any-source adds a structured-call detector ahead of category rules, so a clear call from any
    // other source (SMS, WhatsApp, Telegram, ...) is now TRADING too, superseding the old CaptureGateTest split.
    @Test fun callsLandInCategoriesTheCaptureGateSends() {
        fun cat(pkg: String, t: String, b: String) = NotificationClassifier.classify(pkg, t, b).category
        assertEquals(NotificationClassifier.Category.MARKET, cat("com.fivepaisa.trade", "Short term Call", "BUY RENUKA CMP : 23.62 SL : 22.25 TGT : 26"))
        assertEquals(NotificationClassifier.Category.MARKET, cat("in.upstox.app", "📈BUY LCCPROJECT with 20.0% upside potential", "🛠️ Entry : Rs 144.24 🎯 Target : Rs 173.08 🛑 Stoploss : Rs 129.81"))
        assertEquals(NotificationClassifier.Category.MARKET, cat("com.icicidirect.idirectsuper", "ICICI Direct", "Buy INDGN around Rs 609 for 12 Month with target price of Rs 750, potential upside of 23.15%."))
        assertEquals(NotificationClassifier.Category.TRADING, cat("com.google.android.apps.messaging", "KISHAN ENTERPRISE", "KISHAN ENTERPRISE: Dear Client \nBUY | CROPSTER AGRO | \nEntry ₹2.82 | Target ₹10 | SL ₹2 | \nTime: 1-2 Months"))
        assertEquals(NotificationClassifier.Category.TRADING, cat("com.whatsapp", "Tips Group", "BUY TATASTEEL CMP 152 SL 147 TGT 162"))
        assertEquals(NotificationClassifier.Category.TRADING, cat("org.telegram.messenger", "Stock Calls", "SELL INFY @ 1500 target 1450 stoploss 1525"))
    }

    // fix/trading-call-any-source: a structured call (direction + level/stop) is now TRADING from any source.
    @Test fun structuredTipCallFromANonBrokerAppIsNowTrading() {
        val result = NotificationClassifier.classify("com.android.shell", "Short term Call", "BUY RENUKA CMP : 23.62 SL : 22.25 TGT : 26")
        assertEquals(NotificationClassifier.Category.TRADING, result.category)
    }

    // Regression: broker/market updates (holdings alerts, research, IPO notices, market moves) landed in OTHER.
    @Test fun brokerAndMarketUpdatesWithoutACallAreMarket() {
        fun cat(pkg: String, t: String, b: String) = NotificationClassifier.classify(pkg, t, b).category
        assertEquals(NotificationClassifier.Category.MARKET, cat("com.icicidirect.idirectsuper", "ICICI Direct", "Your stock NATSEC has touched 52 week low of 780.0"))
        assertEquals(NotificationClassifier.Category.MARKET, cat("com.icicidirect.idirectsuper", "MCX Silver December", "Expected to slip towards ₹232,000-₹233,000 levels"))
        assertEquals(NotificationClassifier.Category.MARKET, cat("com.assetgro.stockgro.prod", "🔴 Markets open in RED", "🔻 Nifty50: 23,035.00 (-0.12%)"))
        assertEquals(NotificationClassifier.Category.MARKET, cat("com.fivepaisa.trade", "4 IPOs Just Went Live 🚀", "Acevector & Orient Cables IPOs are now open for subscription"))
        assertEquals(NotificationClassifier.Category.MARKET, cat("com.divum.MoneyControl", "Closing Bell Live:", "Nifty off day's low, reclaims 23,100"))
    }

    @Test fun brokerCallToActionIsPromotions() {
        assertEquals(NotificationClassifier.Category.PROMOTIONS, NotificationClassifier.classify("com.fivepaisa.trade", "New on 5paisa: Most Bought MTF Stocks", "Discover Most Bought MTF stocks right inside the 5paisa app.").category)
        assertEquals(NotificationClassifier.Category.PROMOTIONS, NotificationClassifier.classify("com.icicidirect.idirectsuper", "IPOs of Moneyview Ltd. & A-One Steels", "Click to apply now!").category)
    }

    // Regression: Moneycontrol course and portfolio-checker ads landed in MARKET.
    @Test fun marketAppCourseAndUpsellAdsArePromotions() {
        fun cat(t: String, b: String) = NotificationClassifier.classify("com.divum.MoneyControl", t, b).category
        assertEquals(NotificationClassifier.Category.PROMOTIONS, cat("Popular Demand Brings Vishal Malkan Back", "Join FREE. Master swing trading in two hours."))
        assertEquals(NotificationClassifier.Category.PROMOTIONS, cat("Is your portfolio beating NIFTY 50?", "Check your portfolio's performance in under a minute"))
        assertEquals(NotificationClassifier.Category.PROMOTIONS, cat("Are you actually beating the NIFTY50?", "See where yours stands in seconds."))
        assertEquals(NotificationClassifier.Category.PROMOTIONS, cat("Ask The Expert is live!", "SEBI Reg. expert is here to answer your stock questions!"))
        assertEquals(NotificationClassifier.Category.MARKET, cat("Live Trades", "New Options Recommendation with Profit Potential Rs.6522.75 by Dhaval Vyas has been posted. Know Details!"))
        assertEquals(NotificationClassifier.Category.MARKET, cat("Chart Patterns", "New Horizontal Resistance formed! Check out the stock and pattern details and get real-time updates."))
    }

    // Bills, EMIs, card dues and birthdays are reminders, ahead of generic bills/banking.
    @Test fun duesAndBirthdaysAreReminders() {
        fun cat(pkg: String, t: String, b: String) = NotificationClassifier.classify(pkg, t, b).category
        assertEquals(NotificationClassifier.Category.REMINDERS, cat("com.truecaller", "₹14,917", "•  ICICI Bank  •  Bill due on 6th Oct SMS from ICICI Bank"))
        assertEquals(NotificationClassifier.Category.REMINDERS, cat("com.google.android.apps.messaging", "HDFC Bank", "Your EMI of Rs.5,432 is due on 05/10/2026. Ensure funds are credited."))
        assertEquals(NotificationClassifier.Category.REMINDERS, cat("com.google.android.apps.messaging", "ICICI Bank", "Total amount due Rs 14,917, minimum amount due Rs 750"))
        assertEquals(NotificationClassifier.Category.REMINDERS, cat("com.facebook.katana", "Birthdays", "It's Aisha's birthday today"))
        assertTrue(NotificationClassifier.classify("com.truecaller", "₹14,917", "Bill due on 6th Oct").priority >= 85)
        assertEquals(NotificationClassifier.Category.BANKING, cat("com.google.android.apps.messaging", "HDFC Bank", "Your EMI of Rs 5,432 has been debited"))
    }

    @Test fun ordinaryChatMentioningBuyIsNotTrading() {
        assertTrue(NotificationClassifier.classify("com.whatsapp", "Mom", "Buy milk and bread on the way home").category != NotificationClassifier.Category.TRADING)
    }

    @Test fun nonTradingBrokerPromotionIsNotTrading() {
        val result = NotificationClassifier.classify("com.upstox.pro", "Special offer", "Get 50% discount on brokerage")
        assertEquals(NotificationClassifier.Category.PROMOTIONS, result.category)
    }

    @Test fun whatsappMessageIsMessages() {
        val result = NotificationClassifier.classify("com.whatsapp", "New message", "Hello")
        assertEquals(NotificationClassifier.Category.MESSAGES, result.category)
    }

    @Test fun whatsappBusinessMessageIsMessages() {
        val result = NotificationClassifier.classify("com.whatsapp.w4b", "New message", "Hello from a business")
        assertEquals(NotificationClassifier.Category.MESSAGES, result.category)
    }

    @Test fun otpTakesPriorityOverGenericPayment() {
        val result = NotificationClassifier.classify("com.bank", "OTP", "Your verification code is 123456")
        assertEquals(NotificationClassifier.Category.OTP, result.category)
    }

    @Test fun otpTakesPriorityOverBrokerTradingLanguage() {
        val result = NotificationClassifier.classify(
            "com.upstox.pro",
            "Order verification OTP",
            "Your OTP is 123456 to authorize the order"
        )
        assertEquals(NotificationClassifier.Category.OTP, result.category)
    }

    @Test fun shortOtpTermDoesNotMatchInsideAnotherWord() {
        val result = NotificationClassifier.classify("com.example", "Status", "The operation stopped successfully")
        assertEquals(NotificationClassifier.Category.OTHER, result.category)
    }

    @Test fun shortUpiTermDoesNotMatchInsideAnotherWord() {
        val result = NotificationClassifier.classify("com.example", "Status", "The pupil account is ready")
        assertEquals(NotificationClassifier.Category.OTHER, result.category)
    }

    @Test fun shortPromotionTermDoesNotMatchInsideAnotherWord() {
        val result = NotificationClassifier.classify("com.example", "Status", "Wholesale pricing updated")
        assertEquals(NotificationClassifier.Category.OTHER, result.category)
    }

    @Test fun tradingTakesPriorityOverBankingLanguage() {
        val result = NotificationClassifier.classify("com.upstox.pro", "Order Executed", "Amount credited to trading account")
        assertEquals(NotificationClassifier.Category.TRADING, result.category)
    }

    @Test fun deliveryLanguageDoesNotBecomeTradingForBrokerPromotion() {
        val result = NotificationClassifier.classify("com.upstox.pro", "Delivery", "Your welcome kit shipment is out for delivery")
        assertEquals(NotificationClassifier.Category.DELIVERY, result.category)
    }

    @Test fun packageWhitespaceDoesNotPreventTradingRecognition() {
        val result = NotificationClassifier.classify("  COM.UPSTOX.PRO  ", "Order Executed", "BUY 10 RELIANCE")
        assertEquals(NotificationClassifier.Category.TRADING, result.category)
    }

    @Test fun unknownNotificationFallsBackToOther() {
        val result = NotificationClassifier.classify("com.example", "Hello", "Something happened")
        assertEquals(NotificationClassifier.Category.OTHER, result.category)
    }

    @Test fun gmailWithoutKeywordsIsEmail() {
        val result = NotificationClassifier.classify("com.google.android.gm", "Aisha", "Lunch tomorrow?")
        assertEquals(NotificationClassifier.Category.EMAIL, result.category)
    }

    @Test fun outlookWithoutKeywordsIsEmail() {
        val result = NotificationClassifier.classify("com.microsoft.office.outlook", "Q3 Report", "Please review the deck")
        assertEquals(NotificationClassifier.Category.EMAIL, result.category)
    }

    @Test fun shoppingAppMarketingWithoutKeywordsIsPromotions() {
        val result = NotificationClassifier.classify("com.myntra.android", "The mall's closed", "We're not")
        assertEquals(NotificationClassifier.Category.PROMOTIONS, result.category)
    }

    // Regression: PhonePe marketing (SIP, insurance, loans) ranked as PAYMENTS on Home; only transfers are payments.
    @Test fun paymentAppMarketingIsPromotionsButTransfersStayPayments() {
        fun cat(t: String, b: String) = NotificationClassifier.classify("com.phonepe.app", t, b).category
        assertEquals(NotificationClassifier.Category.PROMOTIONS, cat("Daily Mutual Fund SIP from ₹10", "Start now"))
        assertEquals(NotificationClassifier.Category.PROMOTIONS, cat("Pay faster every time ⚡", "Save VISA card details on PhonePe & enjoy seamless checkouts"))
        assertEquals(NotificationClassifier.Category.PROMOTIONS, cat("PhonePe", "Your friend just joined"))
        assertEquals(NotificationClassifier.Category.PAYMENTS, cat("Received ₹500", "Received ₹500 from Rahul"))
        assertEquals(NotificationClassifier.Category.PAYMENTS, cat("Asha requested ₹250", "Tap to pay or decline"))
        assertEquals(NotificationClassifier.Category.PAYMENTS, cat("Payment successful", "₹120 paid to Swiggy"))
    }

    @Test fun packageHintNeverOverridesAnExplicitTermSignal() {
        // A promo term must still win over the shopping-app package hint.
        val result = NotificationClassifier.classify("com.myntra.android", "OTP", "Your verification code is 4321")
        assertEquals(NotificationClassifier.Category.OTP, result.category)
    }

    // Regression: a broker's P&L statement was routed to Marksy as a trade.
    @Test fun brokerPnlStatementIsNotTrading() {
        val result = NotificationClassifier.classify("com.zerodha.kite3", "Kite", "Your P&L statement for September is ready")
        assertTrue(result.category != NotificationClassifier.Category.TRADING)
    }

    // User rule 2026-10-02: a message that surely carries a code is dropped at capture; anything uncertain is kept.
    @Test fun onlyAMessageThatSurelyCarriesACodeIsAOneTimeCode() {
        val codes = listOf(
            "SBI" to "482913 is your OTP for login. Valid for 30 minutes. Do not share.",
            "JD-ZERODH-S" to "Use 482913 to log in. Never share your OTP with anyone.",
            "JD-ZERODH-S" to "482913 is your TPIN code to authorise SELL of INFY at LTP 1450 SL 1400. Never share your OTP.",
            "Delhivery" to "Share PIN 4821 with the delivery agent to receive your order.",
            "HDFC Bank" to "OTP for txn of INR 1,500.00 at AMAZON on card XX1234 is 482913. Valid 10 mins.",
            "OTP" to "Your verification code is 4321",
            "Airtel" to "Your one-time password is 90817265"
        )
        val kept = listOf(
            "HDFC Bank" to "Rs 500 debited from a/c XX1234 on 02-10-26. Not you? Call 18002586161. Never share your OTP.",
            "SBI" to "Your A/c XXXXX1234 credited by Rs.1,500.00 on 02Oct26 by UPI Ref No 612345678901. Avl Bal Rs 12345.67. Never share OTP/PIN with anyone -SBI",
            "KISHAN" to "BUY RELIANCE CMP 1450 SL 1400 TGT 1500. Never share your OTP with anyone.",
            "HDFC Bank" to "Your credit card statement for Oct 2026 is ready. Never share your OTP.",
            "Amazon" to "Your order #40312345 has shipped. Never share OTP with anyone.",
            "PhonePe" to "Transaction of Rs 1500 failed due to incorrect OTP.",
            "Google" to "Your password was changed on 02/10/2026 at 10:45.",
            // Review C2: tips, comma dates, spaced phones and masks, postal PIN codes and policy numbers are no codes.
            "KISHAN" to "BUY RELIANCE 1450 SL 1400 TGT 1500. Never share your OTP with anyone.",
            "KISHAN" to "BUY NIFTY 24500 CE ABOVE 120 TGT 150 SL 100. Never share your OTP",
            "Google" to "Your password was changed on Oct 2, 2026 at 10:45 AM.",
            "Google" to "Your password was changed on October 2, 2026.",
            "SBI" to "Your SBI Debit Card PIN has been changed. Not you? Call 1800 425 3800",
            "HDFC Bank" to "PIN for Debit Card XXXX 1234 was changed",
            "Amazon" to "Deliver to PIN code 560034",
            "Amazon" to "Arriving today at Indiranagar, Bengaluru. PIN: 560034",
            "LIC" to "Premium of Rs 5000 for policy 12345678 due on 5 Oct. Never share OTP."
        )
        codes.forEach { (t, b) -> assertTrue("code: $b", NotificationClassifier.isOneTimeCode(t, b)) }
        kept.forEach { (t, b) -> assertTrue("kept: $b", !NotificationClassifier.isOneTimeCode(t, b)) }
        // A kept alert is filed by what it is, not as an OTP because of its footer.
        kept.forEach { (t, b) -> assertTrue("not OTP: $b", NotificationClassifier.classify("com.google.android.apps.messaging", t, b).category != NotificationClassifier.Category.OTP) }
    }

    // Regression: a tip SMS with a "never share your OTP" footer was filed as an OTP; a real OTP with it still is one.
    @Test fun tradeSmsWithOtpWarningIsNotAnOtp() {
        val tip = NotificationClassifier.classify("com.google.android.apps.messaging", "KISHAN", "BUY RENUKA CMP 23.62 SL 22.25 TGT 26. Never share your OTP with anyone.")
        val otp = NotificationClassifier.classify("com.google.android.apps.messaging", "JD-ZERODH-S", "Use 482913 to log in. Never share your OTP with anyone.")
        assertTrue(tip.category != NotificationClassifier.Category.OTP)
        assertEquals(NotificationClassifier.Category.OTP, otp.category)
        // 4b review M3: a standalone code keeps the footer, so a TPIN with call levels is an OTP; a price after a level is no code.
        val tpin = NotificationClassifier.classify("com.google.android.apps.messaging", "JD-ZERODH-S", "482913 is your TPIN code to authorise SELL of INFY at LTP 1450 SL 1400. Never share your OTP.")
        val pricedTip = NotificationClassifier.classify("com.google.android.apps.messaging", "KISHAN", "BUY RELIANCE CMP 1450 SL 1400 TGT 1500. Never share your OTP with anyone.")
        assertEquals(NotificationClassifier.Category.OTP, tpin.category)
        assertTrue(pricedTip.category != NotificationClassifier.Category.OTP)
    }

    // Evidence: the user's trading-agent posts via ChatGPT; these were classified OTHER before the any-source fix.
    @Test fun tradingAgentCallsFromChatGptAppAreTrading() {
        fun cat(t: String, b: String) = NotificationClassifier.classify("com.openai.chatgpt", t, b).category
        assertEquals(NotificationClassifier.Category.TRADING, cat("PowerMech hits target two market update", "Material update — 30 Sep 2026 13:05 IST - POWERMECH — TARGET 2 HIT. Power..."))
        assertEquals(NotificationClassifier.Category.TRADING, cat("Trade update", "DRREDDY LONG — TARGET 1 HIT"))
        // A direction word alone, with no level or stop keyword, is too weak -- stays non-trading.
        assertEquals(NotificationClassifier.Category.OTHER, cat("Trade update", "RCF LONG — WEAKENING"))
    }

    @Test fun structuredCallFromAnyNonBrokerPackageIsTradingIncludingStoplossSpellings() {
        fun cat(pkg: String, t: String, b: String) = NotificationClassifier.classify(pkg, t, b).category
        // Posted from shell (a test artifact), but the structured call text must still classify as TRADING.
        assertEquals(NotificationClassifier.Category.TRADING, cat("com.android.shell", "Zerodha", "BUY TATAMOTORS above 700 target 740 stoploss 680"))
        assertEquals(NotificationClassifier.Category.TRADING, cat("com.android.shell", "Zerodha", "BUY TATAMOTORS above 700 target 740 stop-loss 680"))
        // "stoploss"/"stop-loss" alone (no "target"/"tgt") must still be recognised as the stop keyword.
        assertEquals(NotificationClassifier.Category.TRADING, cat("com.example.tipster", "Call", "SELL RELIANCE stoploss 2900"))
        assertEquals(NotificationClassifier.Category.TRADING, cat("com.example.tipster", "Call", "BUY INFY stop-loss 1400"))
    }

    @Test fun savingsTargetPhraseIsNotTradingForANonBrokerPackage() {
        val result = NotificationClassifier.classify("com.myntra.android", "Keep going!", "Hit your savings target this month!")
        assertTrue(result.category != NotificationClassifier.Category.TRADING)
    }

    // Android 15+ sensitive-notification protection, not the lock-screen setting (device check confirmed
    // lock_screen_allow_private_notifications=1 is already on; the phone lacks RECEIVE_SENSITIVE_NOTIFICATIONS).
    @Test fun redactedSensitiveContentIsNotAConfidentMarketOrTradingHit() {
        val result = NotificationClassifier.classify("com.icicidirect.idirectsuper", "ICICI Direct", "Sensitive notification content hidden")
        assertTrue(result.category != NotificationClassifier.Category.MARKET && result.category != NotificationClassifier.Category.TRADING)
        assertTrue(result.confidence < .5f)
        assertEquals(NotificationClassifier.REDACTION_REASON, result.reason)
        // The shorter OS variant (no trailing "hidden") must be recognised too.
        val shortVariant = NotificationClassifier.classify("com.icicidirect.idirectsuper", "ICICI Direct", "Sensitive notification content")
        assertEquals(NotificationClassifier.REDACTION_REASON, shortVariant.reason)
    }
}
