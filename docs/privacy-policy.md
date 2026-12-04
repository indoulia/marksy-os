# Marksy privacy policy (draft)

Status: DRAFT for owner review. Not published. Written from the app's code as of 2026-12-04 (app 0.1.0, `com.marksy.os`).
Items marked **TO CONFIRM** could not be verified in the app's code and need an answer before this is published.
The in-app Settings › Privacy sheet (`ui/AboutPrivacy.kt`) is the short form of this page; keep the two in step, with `NotificationAccessDisclosure.kt`.

Who runs Marksy and how to reach us: **TO CONFIRM** (legal name, address, contact email).

## 1. What Marksy reads on your phone

- **Notifications**, only after you turn on notification access (Android asks you first; Marksy shows what it is for before that screen).
  Marksy reads the title and text of notifications other apps post, to find stock tips. A notification counts as a tip only if it names a buy or sell
  and at least two price levels. Anything else is ignored and not stored.
- **Screenshots**, only ones you share with Marksy or capture with its screen-capture button (Android asks your permission each time).
  The text is read on the phone with Google ML Kit's built-in text recognition. The picture never leaves the phone and is not kept.
- **Camera**, only to scan a QR code you use to set up Upstox or your Marksy connection.
- Marksy does **not** ask for SMS, contacts, calendar, location or microphone access. Text messages are seen only as notifications.

## 2. What stays on your phone

- Tips Marksy captures are saved on the phone and deleted after 30 days; other captured items after 7 days.
- These **never leave the phone**:
  - option tips (and anything that might be an option);
  - one-to-one chats;
  - your own orders and account alerts from your broker;
  - tips from a source you picked yourself, such as a screenshot of a source Marksy cannot verify;
  - the text recognised from a screenshot (only the tip you reviewed and chose to send goes, as one line such as "BUY ABC @ 500 Target 650 SL 470").
- **OTPs, PINs and passwords** are never captured as tips and never sent. **TO CONFIRM**: whether a "tip waiting, open the app to see it" teaser
  notification that happens to contain a one-time code can be kept on the phone for 7 days (the teaser path in `CaptureGateway.needsSourceView`).
- Your **Upstox holdings** come from Upstox straight to the phone and stay there, encrypted.
- **Secrets** are encrypted with Android Keystore: your Marksy session, your Marksy password (only if you choose "remember me"), and your Upstox keys and tokens.
- Watchlists and price alerts you set are kept on the phone.
- Ask Marksy answers on the phone from data the app already has; your question is not sent anywhere.
- Phone backups of Marksy's data are turned off (`allowBackup="false"`).
- On-device AI (Gemini Nano through Android, or a Gemma model file you import) runs on the phone only. **TO CONFIRM**: whether any of it runs in the shipped trading build.

## 3. What is sent to the Marksy server

All traffic uses HTTPS (plain HTTP is turned off) and carries your signed-in session.

- **Sign-in**: your Marksy user id and password.
- **Tips** from broker apps, public channels and groups that Marksy tracks, so they can be tracked and scored. Each tip sends six things:
  the tip text (with your own name masked out), the app it came from, the channel or group name, the time, the kind of source,
  and a one-way code made from the notification so it is not counted twice. No sender phone number, no other notification text.
- **What you do in Marksy**: practice orders (stock, buy or sell, quantity, the price you saw), strategies you follow in practice and the amount,
  sources and IPOs you follow, alerts you have read, and the stocks and rules you run "Test this" on.
- Marksy's own market data, tips, records and scores are read from the server.
- **TO CONFIRM**: how long the server keeps each of these, where it is hosted, and whether it logs IP addresses or device details.

## 4. Other companies

- **Upstox**: if you connect Upstox, your phone talks to Upstox directly with your own Upstox app key and token (nothing goes through Marksy):
  live prices, the price feed, instrument lists and your holdings. The Upstox sign-in page is Upstox's own.
  Marksy is read-only with Upstox and places no real orders. Practice orders go to the Marksy server, never to Upstox.
- **Google ML Kit** reads screenshot text on the phone. **TO CONFIRM**: Google's ML Kit may send usage and diagnostics data to Google
  (noted in `docs/CAPTURE-ARCHITECTURE.md`); check and name it here.
- No advertising, analytics or crash-reporting tools are in the app.

## 5. Deleting your data

- **On the phone**: Settings › Local data › Clear All Data removes captured notifications. Uninstalling Marksy removes everything it kept on the phone.
  **TO CONFIRM**: Clear All Data does not yet remove captured screenshots' tips, watchlists, the Upstox connection or the Marksy sign-in;
  either widen it or describe it exactly.
- **Practice account**: resetting it in the app clears it on the server.
- **Your Marksy account and the tips it sent**: there is no in-app deletion yet. **TO CONFIRM**: how to ask (contact) and what is deleted
  (account deletion is a separate planned task).

## 6. Other

- Children: **TO CONFIRM** (minimum age).
- Changes to this policy: **TO CONFIRM** (how users are told).

## Evidence (for review; remove before publishing)

Paths under `app/src/main/java/com/marksy/os/` unless noted.

- Permissions and components: `app/src/main/AndroidManifest.xml` (INTERNET, CAMERA, POST_NOTIFICATIONS, FOREGROUND_SERVICE(_MEDIA_PROJECTION);
  location, microphone, calendar and contacts parked; `allowBackup="false"`, `usesCleartextTraffic="false"`).
- Tip-only storage: `data/MarksyContainer.kt` (`tipFilter`), `gateway/CaptureGate.kt` (`looksLikeTip`, `isCall`).
- What a tip sends: `gateway/CaptureGate.kt` (`CapturedMessage`, `decide`); screenshots: `capture/CandidateDeliveryPolicy.kt` (`canonicalLine`, `reviewKeep`).
- Kept on the phone: option tips `capture/OptionGate`, `gateway/MarksyTipsApiClient.kt`; one-to-one chats, own orders and account alerts `gateway/CaptureGate.kt`;
  unverified sources `capture/CandidateDeliveryPolicy.kt`; one-time codes `notification/NotificationClassifier.kt` (`carriesOneTimeCode`).
- OCR on the phone: `capture/TextRecognition.kt`. Retention: `data/RetentionPolicy.kt`.
- Keystore: `gateway/AuthSessionStore.kt`, `upstox/UpstoxOAuthStore.kt`, `upstox/UpstoxTokenStore.kt`; holdings cache `portfolio/PortfolioRepository.kt`.
- Server calls: `gateway/AuthApiClient.kt`, `gateway/MarksyTipsApiClient.kt`, `market/MarketApiClient.kt`. Ask: `ask/TradingAsk.kt` (no network).
- Upstox, read-only: `upstox/UpstoxApiClient.kt`, `upstox/UpstoxFeed.kt`, `upstox/UpstoxOAuth.kt`, `upstox/UpstoxInstruments.kt`.
- Clear All Data: `MainActivity.kt` (`clearAll`) → `data/NotificationRepository.kt` → `NotificationEventDao` (`notification_events` only).
- Dependencies (no analytics or ads): `app/build.gradle.kts`.
