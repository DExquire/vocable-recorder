# Vocable

An Android voice recorder with on-device transcription, built as a portfolio
piece. Kotlin, Jetpack Compose, Hilt, Google Play Billing 7, min SDK 26, target
SDK 35.

![Vocable — recordings, live capture and paywall](docs/screens.png)

It is a complete single-purpose utility app rather than a demo: recording
survives backgrounding and interruptions, the free tier is enforced from one
policy object, entitlement is derived from live Play purchase state, and the
paywall runs a deterministic A/B test with a real analytics funnel behind it.

---

## Running it

```bash
# Unit tests (JVM, no device needed)
./gradlew :app:testDebugUnitTest

# Lint
./gradlew :app:lintDebug

# Debug build
./gradlew :app:assembleDebug
```

Open the project root in Android Studio (Ladybug or newer) and let it sync; the
version catalog in `gradle/libs.versions.toml` pins every dependency.

The Gradle wrapper **jar and scripts are not checked in** here (binary
artifacts). `gradle/wrapper/gradle-wrapper.properties` pins the distribution, so
either let Android Studio generate the wrapper on first sync, or run
`gradle wrapper` once with a local Gradle 8.11+ install. Until then, use
`gradle` in place of `./gradlew` in the commands above.

Billing will report `BILLING_UNAVAILABLE` on a build that is not installed from
a Play track. Everything except purchasing works on any device or emulator with
a microphone; see [Play Billing setup](#play-billing-setup) for testing the
purchase flow for real.

---

## Architecture

Three layers, one module. The dependency rule is one-directional: `ui` depends
on `domain`, `data` depends on `domain`, and `domain` depends on nothing but
Kotlin, coroutines and `javax.inject`.

```
com.vocable.recorder
├── domain/                      no Android imports except where noted
│   ├── model/                   Recording, RecorderPhase, SubscriptionProduct,
│   │                            PurchaseRecord, Entitlement, TierLimits, ...
│   ├── recorder/                RecorderStateMachine - the pure transition table
│   ├── repository/              the interfaces the app is written against
│   ├── config/                  FlagKey / Flags / FeatureFlagProvider
│   ├── experiment/              Experiment, ExperimentAssigner, StableHash
│   ├── analytics/               Analytics + the closed AnalyticsEvent hierarchy
│   └── usecase/                 FreeTierPolicy, EntitlementCalculator,
│                                PaywallVariantResolver
│
├── data/                        every implementation, every SDK
│   ├── billing/                 BillingGateway (interface) -> PlayBillingGateway,
│   │                            BillingRepositoryImpl, BillingProducts
│   ├── entitlement/             EntitlementRepositoryImpl
│   ├── recorder/                MediaRecorderCaptureEngine, AudioFocusController,
│   │                            ServiceRecordingController
│   ├── recordings/              RecordingsRepositoryImpl, index store, file paths
│   ├── player/                  MediaPlayerAudioPlayer
│   ├── transcription/           PcmDecoder, OnDeviceSpeechTranscriber
│   ├── config/                  LocalFeatureFlagProvider
│   ├── experiment/              DeterministicExperimentAssigner
│   ├── analytics/               LogcatAnalytics, FanOutAnalytics
│   └── install/                 DataStoreInstallIdProvider
│
├── service/                     RecordingService + RecordingNotifications
├── di/                          Hilt modules; the only place bindings are chosen
└── ui/                          Compose. MVVM, StateFlow, no callbacks escaping.
    ├── theme/                   explicit light/dark schemes, type scale, spacing
    ├── components/              RecordButton, waveforms, pills, banners
    ├── home/                    HomeViewModel + screen
    ├── paywall/                 PaywallViewModel + screen (two variants)
    ├── permissions/             runtime permission state
    └── navigation/              NavHost
```

Two deliberate exceptions to "no Android in `domain`":

- `BillingRepository.launchPurchaseFlow` takes an `android.app.Activity`.
  Play's purchase sheet is genuinely activity-scoped and wrapping that in a
  marker interface plus a cast would be ceremony, not abstraction.
- `javax.inject` annotations appear on a few domain classes so they can be
  constructor-injected. That is an annotation library, not a framework.

### State and threading

- ViewModels expose a single `StateFlow<UiState>` and take actions as method
  calls. One-shot work (navigate to the paywall, show a snackbar, copy to the
  clipboard) leaves through a `Channel` so it cannot replay after a
  configuration change.
- Nothing stateful lives in a ViewModel. The capture engine, the player, the
  billing connection and the library are application-scoped singletons, which is
  what makes a recording survive rotation, backgrounding and the activity being
  destroyed.
- Dispatchers are injected (`@IoDispatcher`, `@DefaultDispatcher`,
  `@MainDispatcher`) rather than referenced as `Dispatchers.IO` inside classes,
  so suspend functions can be tested on a virtual clock.
- No callback types cross into `ui`. Audio focus changes, `MediaRecorder`
  errors and Play's listeners are all adapted to flows or suspend functions at
  the data boundary.

### Recording

The capture pipeline is split in two:

- **`RecorderStateMachine`** (domain, pure) owns every transition. It takes a
  `RecorderInput` - a user tap, an audio-focus callback, the duration cap, a
  hardware failure - and returns the next state plus a list of
  `RecorderAction`s. It has no Android dependencies and a full test suite.
- **`MediaRecorderCaptureEngine`** (data) executes those actions and does
  nothing else. It is the only class that touches `MediaRecorder`.

Every input is funnelled through one mutex-guarded `submit()`, so the UI thread,
the audio-focus callback, the notification buttons and the duration watchdog
cannot interleave encoder calls.

**Interruptions** are handled through audio focus, not `READ_PHONE_STATE`.
Vocable requests `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`; a transient loss (call,
alarm, assistant, another recorder) pauses the capture and marks it as
interrupted, and regaining focus auto-resumes it. A capture the *user* paused is
never auto-resumed - that distinction is a state-machine rule and is tested.
Telephony callbacks were rejected because they need a permission users are right
to refuse, do not fire for VoIP calls, and say nothing about alarms.

**Backgrounding.** `RecordingService` is a `microphone`-type foreground service.
It does not record; it holds the foreground type so the capture is legal while
the app is not visible (Android 14 requires the service to be running *before*
the mic is read) and keeps the ongoing notification in step with the engine.
Commands from the UI and from the notification buttons take the same path -
an intent to the service - and the service stops itself when the engine goes
idle. Notification updates are collapsed to whole seconds rather than following
the 60 ms waveform tick.

**Waveform.** `MediaRecorder.getMaxAmplitude()` is sampled every 60 ms, square-
rooted (a linear peak puts speech in the bottom tenth of the range and looks
like a flat line) and smoothed with a one-pole filter. Live bars come from a
bounded rolling window; the full sample history is downsampled to a 64-bucket
peak envelope and stored with the recording, so the player scrubber shows the
real shape of the audio rather than a decorative pattern. Recordings recovered
from disk have no envelope and render flat, which is honest.

### Transcription

`SpeechRecognizer` will not demux a container, so `PcmDecoder` runs the saved
m4a through `MediaCodec` into raw 16-bit PCM in the cache directory, and that
file's descriptor is handed to an on-device recogniser via
`RecognizerIntent.EXTRA_AUDIO_SOURCE` with `EXTRA_PREFER_OFFLINE`. A scratch
file rather than a pipe: a pipe's 64 KB kernel buffer deadlocks if the recogniser
stops reading early.

The honest limits, which are also why the free tier caps transcription at short
clips:

- `EXTRA_AUDIO_SOURCE` is API 31+. Below that there is no supported way to feed
  a file to `SpeechRecognizer`, so `isAvailable()` returns false and the UI hides
  the action instead of failing at tap time.
- A single non-segmented recognition session endpoints on silence, so it returns
  the first utterance rather than a full transcript of a long recording. A
  production build would drive a segmented session on API 33+, or send the audio
  to a server-side model.
- OEM recognisers vary in how well they honour file-descriptor input. A device
  that ignores it reports "no match" rather than crashing.

### Storage

Recordings are m4a files in app-private internal storage (no storage permission,
no MediaStore entry, uninstall removes them). Metadata lives in a single JSON
index written atomically through a temp file.

Why not Room: the library is one flat list of at most a few hundred rows, read
once at start and held in memory. There are no queries, no joins and no partial
reads to optimise, so a table plus a DAO plus a migration framework would be
more moving parts for the same result. `RecordingIndexStore` is the only class
that would change if that stopped being true.

On load the index is reconciled against the directory: entries whose file has
vanished are dropped, and files with no entry are adopted with their duration
probed from the container. A capture interrupted by a process death after the
file is written but before the index is flushed therefore still shows up.

---

## Monetization

### Why the billing SDK sits behind an interface

`ProductDetails` and `Purchase` are final Play classes with no public
constructors, and `BillingClient` needs a real Play connection. Anything that
handles them directly can only be tested on a device with a Play account and a
configured Console.

So `BillingGateway` is the seam. `PlayBillingGateway` does exactly two things -
adapt callbacks to suspend functions, and translate Play's types and integer
response codes into app types. It contains no retry logic, no caching of
decisions and no business rules.

Everything that *is* a rule lives in `BillingRepositoryImpl`, which depends only
on the interface, which means the behaviours that cost real money when they go
wrong are unit-testable: connection failures, acknowledgement failures, pending
purchases and `ITEM_ALREADY_OWNED` are each one line to set up in
`FakeBillingGateway`.

The same argument applies to `Analytics` and `FeatureFlagProvider`: no screen,
ViewModel or repository imports a vendor SDK, so swapping Firebase in or out is
a change to one Hilt binding. `FanOutAnalytics` exists for the case where
several sinks are wanted, and isolates a sink that throws.

### What `BillingRepositoryImpl` guarantees

1. **Reconnect with backoff.** The Play service is killed routinely. Transient
   failures (`SERVICE_DISCONNECTED`, `SERVICE_UNAVAILABLE`, `NETWORK_ERROR`) are
   retried at 1s, 2s, 4s, 8s, 16s, capped at 30s, five attempts. Permanent
   failures are not retried - a device with no Play Store settles into
   `Unavailable` rather than spinning. `backoffDelayMs` is public and pinned by a
   test.
2. **Acknowledge inside the 72-hour window.** Play auto-refunds any purchase not
   acknowledged within three days. Acknowledgement is attempted as soon as a
   purchase is seen, retried three times on transient failure, and - the part
   that actually matters - re-attempted on *every app start*, because the
   process can die between the purchase and the acknowledgement and the next
   launch is then the only remaining chance.
3. **Pending purchases are not entitlements.** A `PENDING` purchase (cash,
   carrier billing, parental approval) is surfaced as its own event so the UI can
   say "waiting for payment", and is never acknowledged.
4. **Restore on every start.** `start()` always calls `queryPurchasesAsync`, so a
   reinstall, a new device, or a subscription bought in the Play Store app shows
   up without the user pressing anything. `MainActivity` also re-queries on every
   foreground entry, because a refund or cancellation can happen while the app
   sits in the background.

### Entitlement

`EntitlementRepository` exposes one `StateFlow<Boolean> isPro`, derived on every
emission from the live purchase list by the pure `EntitlementCalculator`.

There is no persisted boolean anywhere in the project. A cached "isPro" flag
survives refunds, cancellations, account switches and clock changes, and that is
precisely how users end up with permanently free Pro. If Play stops reporting the
subscription, the next emission is `false` and every screen observing it updates.

The rules, all tested:

- Only `PURCHASED` grants Pro; `PENDING` does not.
- An unacknowledged purchase still grants Pro, reported with its own
  `EntitlementSource`. Acknowledgement is our obligation to Play, not a condition
  the user has to satisfy.
- `isAutoRenewing == false` still grants Pro. Play only returns subscriptions
  that have not expired, so cancelled-but-unexpired is paid for.
- Purchases for unknown product ids are ignored rather than trusted.

### Server-side validation: what this demo does, and what production should do

**This app validates locally.** It trusts what the Play Billing library reports
on the device, and grants entitlement from `queryPurchasesAsync`. That is the
honest state of this repo.

**That is not sufficient for a shipping product.** A rooted device, a patched
APK or one of the several widely available Play-billing-spoofing modules can make
`BillingClient` return a fabricated purchase, and an app whose only check is
"what did the local library say" will believe it.

The correct architecture adds a backend:

1. The client sends the `purchaseToken` to your server.
2. The server calls
   `androidpublisher.purchases.subscriptionsv2.get` with a service account,
   confirming the token against Google's records: product, state, expiry, and
   whether it is in a grace period or on hold.
3. The server acknowledges the purchase (so acknowledgement cannot be bypassed
   by a client that never calls it) and records the entitlement against a user
   account, not a device.
4. The server subscribes to **Real-time Developer Notifications** via Pub/Sub so
   renewals, cancellations, refunds, upgrades and expiries arrive as push events
   instead of being discovered the next time the app happens to open.
5. The client's `isPro` becomes "what the server says", with the local Play query
   as a fast optimistic path and a short cache for offline launches.

The cost is that entitlement becomes an account-bound concept, which means
accounts, sign-in and a privacy policy - a genuine product decision, not just an
engineering one. Where this repo would change: `EntitlementRepository` gains a
second source and `BillingRepositoryImpl` posts tokens to it. Nothing above the
data layer moves, which is the point of the seam.

The other thing a server buys you is **real A/B analysis**. The funnel events
below are emitted locally; turning them into a conversion rate per variant needs
them collected somewhere queryable.

---

## Paywall and A/B testing

### Deterministic assignment

`DeterministicExperimentAssigner` computes
`SHA-256("<experimentKey>:<installId>") mod 10000` and maps the bucket onto the
variants by cumulative weight.

- **Deterministic.** No `Random`, no timestamp, no device state, no server
  round-trip. The same install sees the same paywall forever - across process
  deaths, app updates and offline launches. This is the only way conversion
  numbers mean anything, and the only way the app does not look broken when a
  user reopens it.
- **Independent.** The experiment key is part of the hash input, so a second
  experiment does not correlate with the first. Tested by asserting that two
  experiments with identical arms agree on ~50% of installs rather than 100%.
- **Uniform.** 10,000 buckets keeps rounding error on an uneven split below
  0.01% of traffic. Tested against a 20,000-install sample.
- **SHA-256, not `hashCode()`.** `hashCode` is 32-bit, is only contractually
  stable within a JVM run for some types, and clusters on UUID-shaped input.

The unit of randomisation is an install id: one random UUID created on first
launch, stored in DataStore, excluded from cloud backup (a restore must not
silently re-bucket a user) and generated under a mutex so two concurrent
first-launch callers cannot race. It is not an advertising id and is not tied to
the hardware.

### The two variants

Both show the same two products at the same prices with the same feature list.
Only the framing differs, so a conversion delta is attributable:

| | `annual_savings` | `monthly_trial` |
|---|---|---|
| Preselected | Annual | Monthly |
| Headline | "Record without limits" | "Try Pro free for N days" |
| Badge | `SAVE 58%` on annual | `N DAYS FREE` on monthly |
| CTA | "Continue" | "Start free trial" |

`annual_savings` is also the control arm, so it is what everyone sees when the
experiment flag is off.

### Feature flags

`FeatureFlagProvider` reads typed keys that each carry a compiled-in default.
Reads are synchronous and resolve override → last fetched snapshot → default, so
**no screen ever waits on a config fetch to draw its first frame**. A fetch can
only change values later; it can never gate the UI, and the app is fully
functional with no network ever.

`LocalFeatureFlagProvider` stands in for the network by parsing
`app/src/main/assets/remote_config.json`, which proves the whole path (fetch,
parse, type coercion, change detection) without taking a Firebase dependency.
Replacing `refresh()` with `FirebaseRemoteConfig.fetchAndActivate()` is a change
to that one method.

Flags in `Flags.kt`:

| Key | Default | Purpose |
|---|---|---|
| `paywall_experiment_enabled` | `true` | Master switch; off = control for everyone |
| `paywall_forced_variant` | `""` | QA/support can pin a variant without a build |
| `free_max_recording_seconds` | `180` | Free capture length cap |
| `free_max_saved_recordings` | `5` | Free library size |
| `free_max_transcription_seconds` | `60` | Free transcription length cap |
| `free_transcript_export_enabled` | `false` | Transcript copy/share is Pro-only |
| `upsell_after_limit_enabled` | `true` | Show the paywall after a capture is cut short |

### Funnel

Behind the `Analytics` interface, logged by `LogcatAnalytics`
(`adb logcat -s VocableAnalytics`). Every paywall event carries the variant,
because a funnel without it cannot answer the question the experiment was run to
answer. `paywall_shown` is guarded so a configuration change is not counted as a
second impression.

```
paywall_shown          variant, source
paywall_plan_selected  variant, plan
purchase_started       variant, plan, product_id
purchase_completed     variant, plan, product_id, order_id
purchase_cancelled     variant, plan
purchase_failed        variant, plan, reason
purchase_pending       variant, plan
```

`source` attributes the impression to what triggered it: `top_bar`,
`library_full`, `duration_limit`, `transcription_limit`, `transcript_export`.
Product-side events (`recording_started`, `limit_reached`,
`transcription_completed`, `entitlement_changed`, ...) are in the same sealed
hierarchy.

### Free tier

All ceilings come from flags and all decisions come from `FreeTierPolicy`, a
pure function of (entitlement, current state, flags). ViewModels ask; they never
decide.

| | Free | Pro |
|---|---|---|
| Recording length | 3 minutes, auto-stopped and saved | unlimited |
| Saved recordings | 5 | unlimited |
| Transcription | clips up to 60s | any length |
| Transcript export | no | yes |

Hitting a limit is a product moment, not an error: the capture is saved, the
limit is logged, and the paywall opens with the triggering source attached.

---

## Play Billing setup

The identifiers are `buildConfigField`s in `app/build.gradle.kts`, so there is
one list to keep in step with the Console:

```kotlin
buildConfigField("String", "SUBSCRIPTION_PRODUCT_ID", "\"vocable_pro\"")
buildConfigField("String", "BASE_PLAN_MONTHLY", "\"pro-monthly\"")
buildConfigField("String", "BASE_PLAN_ANNUAL", "\"pro-annual\"")
```

`BillingProducts` maps base plan ids to `SubscriptionPlan`; an unknown base plan
is ignored rather than crashing the paywall.

In the Play Console:

1. **Monetize → Subscriptions → Create subscription**
   - Product ID: `vocable_pro`
2. Add two **base plans** on that subscription:
   - `pro-monthly`, auto-renewing, billing period **P1M**
   - `pro-annual`, auto-renewing, billing period **P1Y**
3. Optionally add a **free trial offer** on `pro-monthly`. The paywall reads the
   trial from the leading zero-price pricing phase; the `monthly_trial` variant's
   headline and CTA adapt to whether one exists.
4. Set prices and activate both base plans. One subscription product with two
   base plans (rather than two products) is what lets Play handle the
   monthly ↔ annual switch as an upgrade.
5. Upload a signed build to **internal testing** and add **license testers**
   (Setup → License testing). Test purchases do not charge and renew on an
   accelerated schedule.

Notes:

- `queryProductDetails` returning an empty list almost always means the product
  is not active, the base plan ids do not match `BillingProducts`, or the build
  is not installed from a Play track. `BillingRepositoryImpl` logs that case
  explicitly.
- `DEVELOPER_ERROR` is logged at error level: it is nearly always a Console or
  offer-token mistake, not a runtime condition.
- The release build is wired to the debug signing config. Replace it before
  publishing; `.gitignore` already excludes keystores and service-account JSON.

---

## Tests

```bash
./gradlew :app:testDebugUnitTest
```

JUnit 4, `kotlinx-coroutines-test` and Turbine. No Robolectric and no mocking
framework - every collaborator is a hand-written fake in
`app/src/test/java/com/vocable/recorder/fakes`, which keeps the test failures
readable and means the fakes can be scripted (queued connection outcomes,
failing acknowledgements, pending purchases).

| Test | Covers |
|---|---|
| `ExperimentAssignmentTest` | Assignment determinism across calls and instances, non-negative and stable hashing, 50/50 and 90/10 distribution over 20k installs, independence between experiments, bucket bounds |
| `PaywallVariantResolverTest` | Forced-variant override, experiment-off control arm, unknown forced variant falling back to hashing |
| `RecorderStateMachineTest` | All transitions: pause/resume, interruption auto-resume vs user pause, permanent focus loss saving the audio, duration cap, double-stop idempotence, failure discarding, full-session round trip |
| `EntitlementCalculatorTest` | Purchased vs pending vs unspecified, unacknowledged still entitled, cancelled-but-active, unknown product ids ignored |
| `FreeTierPolicyTest` | Length and library caps, remote limit changes, transcription cap with its rounding grace window, export gating, remaining-slot arithmetic |
| `BillingRepositoryTest` | Connect/retry/backoff, permanent-failure give-up, acknowledgement on restore and its retry behaviour, pending purchases never acknowledged, cancelled/failed events, `ITEM_ALREADY_OWNED` re-query, reconnect after disconnect, restore not firing conversion events |
| `HomeViewModelTest` | Free-tier enforcement end to end: capped start, blocked start with paywall attribution, duration-limit upsell behind its flag, transcription and export gating, playback/recording interaction |
| `PaywallViewModelTest` | One `paywall_shown` per screen with variant and source, variant stability, plan preselection per variant, the full purchase funnel including the no-host failure path, restore messaging |
| `CoreUtilsTest` | ISO-8601 period parsing, savings arithmetic, waveform downsampling (peak not mean), duration and file-size formatting |

`app/src/androidTest` holds one Compose UI test over the paywall, which needs a
device or emulator:

```bash
./gradlew :app:connectedDebugAndroidTest
```

---

## Design

The visual language is deliberate rather than default: no `dynamicColor`, no
Material template palette.

- **Colour.** Warm neutrals - a touch of red in the light surfaces, a touch of
  violet in the dark ones - so the saturated indigo primary reads as a chosen
  accent. Recording has its own red, separate from `error`, because recording is
  not a failure. Both schemes are written out role by role in `theme/Color.kt`
  and `theme/Theme.kt`, including the M3 surface-container tiers used for card
  layering. Colours Material has no slot for (record, waveform gradient, Pro
  accent) are in `VocableColors`, exposed as `MaterialTheme.vocableColors` so
  components read them the same way they read any role.
- **Type.** A tuned scale, not the defaults: negative tracking and semibold on
  display and headline sizes, extra line height on body text because transcripts
  are the longest text in the app, and a separate light, tight `TimerTextStyle`
  for the live timer. `FontFamily.Default` keeps font binaries out of the APK;
  dropping a variable font into `res/font` and changing one `FontFamily` is the
  whole rebrand.
- **Spacing and shape.** One spacing scale via `MaterialTheme.spacing`, and
  corners rounder than Material's defaults and consistent across the recorder
  panel, the list rows and the plan cards.
- **Record button.** The glyph morphs between a filled circle and a rounded
  square by animating one radius and one corner value, so the shape stays a
  single continuous object instead of two cross-faded icons. A slow breathing
  halo behind it while recording is the only indefinite animation in the app,
  and it is there because a forgotten recording eats a battery.
- **Layout.** The recorder panel keeps a fixed height whether or not a capture
  is running, and the transport controls reserve their side slots, so starting a
  recording never shifts anything. Library rows expand in place into a player
  rather than pushing a detail screen.

Previews exist for the waveforms, the record button and both paywall variants.

---

## Known limitations

- Local-only purchase validation, as described above.
- Transcription returns the first utterance of a recording rather than a full
  transcript, and needs API 31+. Both are platform constraints of
  `SpeechRecognizer`, and both are why the free tier is capped to short clips.
- Audio source is `MediaRecorder.AudioSource.MIC` for general-purpose quality.
  `VOICE_RECOGNITION` would transcribe better and record ambient audio worse; it
  is a one-line change in `MediaRecorderCaptureEngine`.
- No export to shared storage. Recordings live in app-private storage and leave
  only as copied transcript text; a share sheet backed by a `FileProvider` is the
  obvious next feature.
- `SERVICE_TIMEOUT` is not mapped as a transient billing error (it is deprecated
  in Billing 7) and therefore is not retried.
- No instrumented coverage of the capture pipeline itself; `MediaRecorder`
  behaviour needs a device, and the logic worth testing was moved into the pure
  state machine instead.
