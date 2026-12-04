# Marksy privacy policy (draft)

Status: DRAFT for owner review. Not published. Written from the app's code as of 2026-12-04 (app 0.1.0, `com.marksy.os`)
and from marksy-api's code and deploy config (`deploy/k8s/`). Facts checked against code are marked with their evidence below.
Items marked **TO CONFIRM** cannot be answered from either repo and need an owner answer before this is published.
The in-app Settings › Privacy sheet (`ui/AboutPrivacy.kt`) is the short form of this page; keep the two in step, with `NotificationAccessDisclosure.kt`.

Who runs Marksy and how to reach us: **TO CONFIRM** (legal name, address, contact email).

## 1. What Marksy reads on your phone

- **Notifications**, only after you turn on notification access (Android asks you first; Marksy shows what it is for before that screen).
  Marksy reads the title and text of notifications other apps post, to find stock tips. A notification counts as a tip only if it names a buy or sell
  and at least two price levels. Anything else is ignored and not stored.
- **Screenshots**, only ones you share with Marksy or capture with its screen-capture button (Android asks your permission each time).
  The text is read on the phone with Google ML Kit's text recognition, whose model is built into the app (no download).
  The picture never leaves the phone and is not kept.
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
- **OTPs, PINs and passwords** are never captured as tips, never kept and never sent. A message with a one-time code is not stored;
  a "tip waiting, open the app to see it" teaser is kept for 7 days only without a code, and a later update that adds one is ignored.
- Your **Upstox holdings** come from Upstox straight to the phone and stay there, encrypted.
- **Secrets** are encrypted with Android Keystore: your Marksy session, your Marksy password (only if you choose "remember me"), and your Upstox keys and tokens.
- Watchlists and price alerts you set are kept on the phone.
- Ask Marksy answers on the phone from data the app already has; your question is not sent anywhere.
- Phone backups of Marksy's data are turned off (`allowBackup="false"`).
- No on-device AI model runs in this version. Ask Marksy answers fixed trading questions without one. The model code
  (Gemini Nano through Android, or a Gemma file you import) is parked with the notification Inbox and stays switched off.

## 3. What is sent to the Marksy server

All traffic uses HTTPS (plain HTTP is turned off) and carries your signed-in session.

- **Sign-in**: your Marksy user id and password.
- **Tips** from broker apps, public channels and groups that Marksy tracks, so they can be tracked and scored. Each tip sends six things:
  the tip text (with your own name masked out), the app it came from, the channel or group name, the time, the kind of source,
  and a one-way code made from the notification so it is not counted twice. No sender phone number, no other notification text.
- **What you do in Marksy**: practice orders (stock, buy or sell, quantity, the price you saw), strategies you follow in practice and the amount,
  sources and IPOs you follow, alerts you have read, and the stocks and rules you run "Test this" on.
- **When you sign in**, the server also records the internet (IP) address the sign-in came from and your phone's standard web
  identifier (user agent), which names the phone model and Android version. Marksy's team sees them in the account's sign-in list.
- Marksy's own market data, tips, records and scores are read from the server.
- **Where**: one rented server (VPS) running Marksy's own database. **TO CONFIRM**: the hosting company and country.
- **How long**: the server keeps your account data until you delete your account (§5); no job deletes it earlier.
  Encrypted copies (backups) are made every night and kept for up to about six months (7 daily, 4 weekly, 6 monthly), then deleted.
  Backups are stored off the server. **TO CONFIRM**: the backup storage company (the code supports Google Drive only).
- The API's own request log (time, page asked for, result) sees the server's gateway, not your address.
  **TO CONFIRM**: that the gateway's access log (Traefik) is off on the server, and how long server logs are kept (set on the server, not in the code).

## 4. Other companies

- **Upstox**: if you connect Upstox, your phone talks to Upstox directly with your own Upstox app key and token (nothing goes through Marksy):
  live prices, the price feed, instrument lists and your holdings. The Upstox sign-in page is Upstox's own.
  Marksy is read-only with Upstox and places no real orders. Practice orders go to the Marksy server, never to Upstox.
- **Google ML Kit** reads screenshot text on the phone. ML Kit sends Google usage and diagnostics data: the phone and app details
  (model, Android and app version), how long recognition took and its error codes, and a per-install identifier. It does not send
  the picture or its text. Google says it uses this for diagnostics and usage analytics, encrypts it in transit and does not share it
  with third parties ([ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure)). Apps cannot turn this off.
- No advertising, analytics or crash-reporting tools are in the app (ML Kit's own diagnostics above aside).

## 5. Deleting your data

- **On the phone**: Settings › Local data › Clear All Data removes captured notifications and screenshot tips, watchlists and
  price and IPO alerts, the Upstox connection (keys, token, holdings), the Marksy sign-in (session and saved password) and the
  Practice mode setting. It does not touch your data on the server. Uninstalling Marksy also removes everything it kept on the phone.
- **Practice account**: resetting it in the app clears it on the server.
- **Your Marksy account**: Settings › Privacy › Delete my account (type DELETE to confirm). The server then deletes:
  - your account and login, and every sign-in session with its address and phone model;
  - your practice account: money, holdings, orders, daily value history and strategy follows;
  - sources you follow, your alerts and what you marked read;
  - your preferences, journal, tracked IPOs and other settings;
  - your Upstox link and app keys held by the server.
  Kept **without your name**: tips your phone sent and feedback you gave, because other people's source scores are built on them;
  the link to you is replaced by a random code and your feedback comments are removed.
  Then the app clears this phone as Clear All Data does and returns to the signed-out start.
  Deleted data stays in the encrypted backups until they roll off, within about six months. Deletion cannot be undone.
- **Without the app**: **TO CONFIRM** the web page and contact for deletion requests (Google Play requires a link).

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
- No code in a teaser: `connector/ConnectorFramework.kt` (`IngestionPipeline.ingestNow`, tips-only drop of `carriesOneTimeCode`);
  test `IngestionPipelineTest.tipsOnlyTeaserNeverStoresACode`.
- ML Kit: `app/build.gradle.kts` uses `com.google.mlkit:text-recognition` (the bundled model, not `play-services-mlkit-text-recognition`);
  its `common` library brings Google's `datatransport` diagnostics transport (`transport-backend-cct`); the manifest has no opt-out
  flag and ML Kit offers none (Google's data-disclosure page, read 2026-12-04).
- On-device AI off: `Features.INBOX = false`; Ask is `ui/TradingAskScreen` (`Features.ASK_TRADING`, no model); the model paths
  (`AskMarksyScreen`, the Gemma warm-up and the Learning screen in `MainActivity.kt`) run only `if (inbox)`;
  `ai/GeminiNanoModel.kt` creates its ML Kit client lazily, on first use.
- Server (marksy-api): one VPS running k3s with in-cluster PostgreSQL (`deploy/k8s/README.md`); sign-in IP and user agent stored
  per session (`app/models.py` `AuthSession.ip_address`/`user_agent`, `api/routers/auth.py`; real client IP behind
  `TRUSTED_PROXY_HOPS`, `deploy/k8s/overlays/production/trusted-proxy-patch.yaml`); no retention job for user data;
  nightly encrypted backups with 7/4/6 retention (`deploy/k8s/base/backup-cronjob.yaml`, `practice-backup-cronjob.yaml`,
  `app/backup_retention.py`); the only off-site provider in code is Google Drive (`app/backup_provider_google_drive.py`);
  the API runs plain `uvicorn` (`Dockerfile`), whose access log does not trust forwarded addresses.
- Keystore: `gateway/AuthSessionStore.kt`, `upstox/UpstoxOAuthStore.kt`, `upstox/UpstoxTokenStore.kt`; holdings cache `portfolio/PortfolioRepository.kt`.
- Server calls: `gateway/AuthApiClient.kt`, `gateway/MarksyTipsApiClient.kt`, `market/MarketApiClient.kt`. Ask: `ask/TradingAsk.kt` (no network).
- Upstox, read-only: `upstox/UpstoxApiClient.kt`, `upstox/UpstoxFeed.kt`, `upstox/UpstoxOAuth.kt`, `upstox/UpstoxInstruments.kt`.
- Clear All Data: `MainActivity.kt` (`wipeThisPhone`) → `data/LocalDataWipe.kt` (every database table, the listed preference files,
  and in-memory copies); dialog `ui/DataControls.kt`; test `LocalDataWipeTest`.
- Dependencies (no analytics or ads): `app/build.gradle.kts`.
- Delete my account: `ui/DataControls.kt` (sheet), `gateway/AuthRepository.kt` (`deleteAccount`, `DELETE /me/account`);
  what the server deletes, unlinks and keeps: marksy-api `docs/account-deletion.md`.
