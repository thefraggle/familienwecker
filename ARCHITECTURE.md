# Architecture of FamWake

FamWake is a modern family alarm and morning routine scheduler designed for iOS and Android. This document details the architectural principles, component layout, data persistence, and synchronization mechanisms used across the project.

---

## 1. Architectural Philosophy: Client-First

FamWake is built with a **Client-First & Privacy-Focused** mindset:

- **Local-First Computation:** The scheduling algorithm (calculating wake times, bathroom slots, breakfast, and buffers) runs locally on the user's device. No cloud round-trips are required to compute schedules.
- **Offline Resilience:** The application functions fully offline. Both Android and iOS cache all family data locally. When offline, users can pause/resume alarms or change day profiles. Sync occurs automatically when connectivity is restored.
- **Minimalist Backend:** Firebase Cloud Functions serve purely as infrastructure helpers (transactional email, scheduled daily resets, play integrity verification). They never make scheduling decisions.
- **Privacy by Design:** Zero tracking of personal schedules or habits. Data is scoped strictly to the authenticated family. Optional anonymous, non-identifying telemetry via self-hosted Aptabase is only initialized in non-debug builds when both app key and host are explicitly configured.

---

## 2. System Overview

```mermaid
flowchart TB
    subgraph Clients["Native Mobile Clients"]
        subgraph Android["Android App (/app & /shared)"]
            AndroidUI["Jetpack Compose UI\n(Material 3 / FamWake Design System)"]
            AndroidVM["ViewModels & StateFlow"]
            AndroidScheduler["AlarmManager &\nRingingService"]
            SharedModule[":shared KMP Module\n(Scheduler, Room DB, Models)"]
            AndroidUI --> AndroidVM
            AndroidVM --> SharedModule
            AndroidScheduler --> SharedModule
        end

        subgraph iOS["iOS App (/ios)"]
            iOSUI["SwiftUI\n(FamWake Design System)"]
            iOSVM["Observable ViewModels"]
            iOSAlarm["AlarmKit &\nActivityKit (Live Activity)"]
            iOSCore["Swift Models &\nLocal Scheduler Engine"]
            iOSUI --> iOSVM
            iOSVM --> iOSCore
            iOSAlarm --> iOSCore
        end
    end

    subgraph Firebase["Firebase Backend (/functions)"]
        Firestore["Cloud Firestore\n(/families & /members)"]
        Auth["Firebase Authentication\n(Anonymous / Email / Google / Apple)"]
        Functions["Cloud Functions (Node.js 22)\n(Daily Reset, Cleanups, Mail)"]
        Rules["Security Rules\n(firestore.rules)"]
    end

    SharedModule <-->|Real-time Sync| Firestore
    iOSCore <-->|Real-time Sync| Firestore
    AndroidVM --> Auth
    iOSVM --> Auth
    Functions --> Firestore
    Rules -.-> Firestore
```

---

## 3. Project Structure

| Directory | Platform / Technology | Purpose |
|---|---|---|
| [`/app`](app) | Kotlin, Jetpack Compose | Native Android application, receivers (`BootReceiver`, `AlarmReceiver`), services (`FamWakeTileService`). |
| [`/shared`](shared) | Kotlin Multiplatform (KMP), Room DB | Shared scheduling & alarm planning (`Scheduler.kt`, `AlarmPlanner.kt`), schedule summary & tooltip helpers (`MemberScheduleSummary.kt`), web plan import (`PlanImportCodec.kt`), domain models (`FamilyModels.kt`), Room database cache, and settings. |
| [`/ios`](ios) | Swift, SwiftUI, AlarmKit | Native iOS application, Live Activities, lock screen interactions, and local persistence. |
| [`/functions`](functions) | Node.js 22, Firebase SDK v2 | Cloud Functions for background maintenance, family management (`deleteFamily`, `joinFamilyByCode`), and transactional emails. |
| [`/distribution`](distribution) | Python, Shell, Fastlane | Store listings across 29 locales, store assets, icons, feature graphics, and release automation scripts. |
| [`/docs`](docs) | Markdown | Comprehensive architecture, guidelines, and bilingual release changelogs (`CHANGELOG.md` & `CHANGELOG.en.md`). |

### KMP Strategy & Module Role (`:shared`)
- **Architectural Decision:** The `:shared` module hosts platform-independent domain models, the core scheduling algorithm (`Scheduler.kt`, `AlarmPlanner.kt`), multiplatform settings, and the Room database.
- **Android:** `:shared` is linked directly by the Android client (`:app`) as its core library.
- **iOS:** The iOS application is built with 100% native Swift/SwiftUI and deep system integrations (`AlarmKit`, `ActivityKit`). The scheduling logic is mirrored in pure Swift (`Scheduler.swift`) to guarantee maximum performance and minimal binary size without Kotlin/Native overhead, while `:shared` remains ready if shared logic is later exported via XCFramework.

---

## 4. Scheduling Engine

The morning scheduling algorithm coordinates family members sharing limited bathroom facilities and optionally common breakfast times:

```mermaid
flowchart LR
    A["Member Day Profiles\n(Wake Window, Bath Duration, Leave Time)"] --> B["Sorting & Priority\n(Leave Home Time ASC, Sequence Order)"]
    B --> C["Reverse Slot Allocation\n(From Leave Time backwards)"]
    C --> D["Conflict Resolution\n(Buffer Adjustments & Slot Shifting)"]
    D --> E["Final Family Schedule\n(Wake-Up, Bathroom Slot, Breakfast)"]
```

1. **Input:** Each member has an active `DayProfile` specifying:
   - Earliest and latest wake-up time (wake window).
   - Bathroom duration (e.g., 20 minutes).
   - Leave home time.
   - Whether they participate in common breakfast.
2. **Reverse Allocation & Midnight Wraparound:** Schedules are calculated backwards from the departure deadline on a continuous linear minute axis (`0..2880`), supporting night-shift schedules crossing midnight without bathroom collisions. Deterministic tie-breakers `(sequenceOrder, createdAt, id)` and shared cross-platform JSON test vectors (`test-vectors/scheduler_cases.json`) guarantee 1:1 parity between `Scheduler.kt` and `Scheduler.swift`.
3. **Buffering, 7-Day Lookahead & Fallbacks:** Dynamic buffer reduction prevents deadlocks if family slots exceed available morning time. For claimed devices (`myMemberId != null`), `AlarmPlanner` resolves the 7-day lookahead independently of pending alarms for other family members today (`latestAlarm` fallback applies only to unclaimed devices). Both `:shared` (`NextAlarmCalculator`, `AlarmPlanner.decideAlarmAction`) and iOS (`FamilyMember.isDayProfileActive`, `Scheduler.resolveAlarmTargetDate`, `AlarmService.rescheduleFromLocalCache`) consistently distinguish legacy profiles without `dayProfiles` (`dayProfiles == null` → all days active) from configured `dayProfiles` maps missing a weekday key (→ day treated as paused/inactive). Both Android (`decideAlarmAction`) and iOS (`applyAlarms`) guard the snooze branch with `!isAwakeToday`, and `decideRebootAlarm()` prioritizes active snoozes ahead of missed main alarms.

---

## 5. Cross-Platform UI & Design System

Both native clients share a 1:1 visual and interaction contract without sacrificing platform-native ergonomics:

- **Shared Design Tokens & Core Components:** Android (`ui/theme/Shape.kt`, `Theme.kt`, `ui/components/CommonUI.kt`) and iOS (`Theme/FamWakeColors.swift`, `Components/UIComponents.swift`) enforce an identical `8 / 12 / 16 / 24` spacing grid, a `24 / 20 / 16 / 12 / 8` corner-radius hierarchy, and dark-mode `NightBlue` surface container levels (`surfaceContainerLowest` through `surfaceContainerHighest`).
- **Consistent Control & Modal Hierarchy:** Shared primitives (`FamWakeSectionCard` / `FamWakeCard`, `FamWakeSectionHeader`, `FamWakeTextField`, `FamWakeSelectField`, `FamWakeToggleRow`, `FamWakeNavRow`, `FamWakeStepper`, `FamWakeBanner`) standardize inputs, inline loading states, and modal choices (dropdowns for short profile selection, searchable/single-column sheets for 25 supported languages and schedule reordering, native M3 `TimePicker` dial + keyboard toggle / `DatePickerDialog` on Android, and native wheel/date sheets on iOS).
- **Accessibility & Onboarding Ergonomics:** All interactive elements meet WCAG AA contrast and touch-target minimums and respect system Reduced Motion preferences. New member profiles default to active weekdays (`Mon–Fri`) with one-tap weekday presets, single-tooltip gating (`selectActiveTooltipKey`), compact active-day summaries on member cards (`MemberScheduleSummary`), 1-click plan import from the web calculator (`PlanImportCodec` verified via `test-vectors/plan_import_cases.json`), and direct in-app account deletion on both platforms.

---

## 6. Data Persistence & Security

### Local Storage
- **Android:**
  - **Room Database (Protected Schema v4):** Caches family and member documents for instant, non-blocking Local-First UI updates with optimistic rollback (no destructive migration fallback). On Direct Boot (`LOCKED_BOOT_COMPLETED`), Room initialization is deferred until `ACTION_USER_UNLOCKED` (`ensureUnlockedInitialized()`).
  - **Memory & R8 Optimization (`FamWakeApplication.kt`, `proguard-rules.pro`):** `onTrimMemory(TRIM_MEMORY_UI_HIDDEN)` flushes `LottieCompositionFactory` caches in the background; `panda.json` (shared with iOS) and `onboarding_bg.webp` are scaled for low `ARGB_8888` bitmap RAM (`< 8 MB` combined), and Lottie uses consumer ProGuard rules without a blanket keep wildcard.
  - **Device-Protected Storage (`AlarmBackupPrefs`):** Plain device-encrypted storage readable in Direct Boot mode persisting wall-clock `localTime` + `targetDate` (DST-safe), `awakeTodayDate`, `soundUri`, `globalBufferMinutes`, and `snoozeUntilMillis` / `snoozeCount`. On reboot, `BootReceiver` prioritizes active snoozes without scheduling an immediate `now + 10s` missed main alarm and preserves `localTime` for Direct Boot follow-up scheduling after snooze dismissal.
  - **DataStore:** Non-blocking asynchronous preferences via `DataStoreObservableSettings` (`Settings` + `FlushableSettings` without unused listener overhead).
- **iOS:**
  - **LocalMemberStore (JSON Cache, Backup-Excluded):** Persists family member models locally (`isExcludedFromBackup = true`) so schedules, widget/intent reschedules (`rescheduleFromLocalCache()`), and offline edits survive cold starts without stale iCloud restore ghosts.
  - **UserDefaults & Deterministic AlarmKit IDs:** Local UI settings, date-guarded awake states (`awake_today` + `awake_today_date`), and deterministic BFU-safe SHA256 AlarmKit UUIDs (`AlarmService.deterministicUUID(for:)`) independent of unlocked Keychain access. `OpenFamWakeIntent` clears active alarms including `snooze_fallback_<memberId>` and reschedules the next wake-up day even when stopped during an active snooze countdown; `restoreUserContextIfNeeded()` mirrors Android's `getUserFamily()` with a `userIds` collection-query fallback when `/users/{uid}.familyId` is absent.
  - **AlarmKit Framework:** Apple's official system-level framework for secure and reliable wake-up triggers.

### Cloud Firestore Schema
```
/families/{familyId}
    ├── name: string (1-100 chars)
    ├── joinCode: string (6 chars, unique)
    ├── createdByUserId: string
    ├── userIds: string[]
    ├── globalBufferMinutes: number (optional, 0-60)
    ├── vacationUntil: string (optional, YYYY-MM-DD)
    ├── timeZone: string (optional, IANA timezone)
    └── members/{memberId}
            ├── name: string (1-50 chars)
            ├── isAwakeToday: boolean
            ├── isPaused: boolean
            ├── isSimpleMode: boolean
            ├── sequenceOrder: number (0-100)
            ├── bathroomDurationMinutes: number (0-180)
            ├── breakfastDurationMinutes: number (0-180)
            ├── wantsBreakfast: boolean
            ├── earliestWakeUp / latestWakeUp / leaveHomeTime: string (HH:mm)
            ├── lastResetDate: string (YYYY-MM-DD)
            ├── dayProfiles: map<dayNumber, DayProfile>
            ├── claimedByUserId: string (optional)
            ├── claimedByUserName: string (optional)
            ├── claimedByDeviceId: string (optional)
            ├── deviceAlarmEnabled: boolean (optional)
            ├── snoozeUntil: timestamp (optional)
            ├── snoozeCount: number (optional, 0-10)
            ├── soundUri: string (optional)
            ├── wakeWindowMinutes: number (optional legacy, 0-1440)
            ├── bathroomMinutes: number (optional legacy, 0-180)
            └── createdAt / lastUpdatedAt: timestamp | number (epoch ms; createdAt immutable for non-owners)

/users/{uid}
    ├── familyId: string (optional)
    ├── fcmTokens/{token}: device push registration
    └── pushMeta/{doc}: bounded client action metadata (validated against request.time)

/feedback/{feedbackId}
    ├── uid: string
    ├── category: string
    ├── message: string
    ├── appVersion: string
    ├── device: string
    └── createdAt: serverTimestamp

/_admins/{userId}
    └── email: string, promotedAt: timestamp

/_rate_limits / _pushLocks / _integrity_nonces (Internal Cloud Functions locks & single-use Play Integrity nonces)
```

### Security Rules (`firestore.rules`)
- **Membership Verification & Collection Queries (`isFamilyMember()`, `match /families/{familyId}`):** `isFamilyMember()` checks `/users/{uid}.familyId` (fast path) or `/families/{familyId}.userIds` (without legacy `createdByUserId` fallback). `match /families/{familyId}` splits `allow get` (`resource != null`-guarded `userIds` fast path or `isFamilyMember`) and `allow list` (`signedIn() && request.auth.uid in resource.data.userIds`) so `where("userIds", "array-contains", uid)` fallback queries on Android (`getUserFamily`) and iOS (`restoreUserContextIfNeeded`) are statically permitted by the Firestore query planner.
- **Strict Member Schema & `dayProfiles` Validation (`isValidMemberData()`, `isValidDayProfiles()`):** Enforces string length, 26-key whitelisting via `hasOnly()`, `snoozeUntil is timestamp`, `createdAt`/`lastUpdatedAt` (`timestamp` or `number`), numeric bounds (`0..180` min durations, `0..1440` `wakeWindowMinutes`, `0..10` snooze count), and compact `dayProfiles` validation (`1..7` keys, 12-key per-day whitelist via `hasOnly()`, plus type/length checks for `isActive`, `wantsBreakfast`, `bathroomDurationMinutes`, and `shiftName <= 100`) verified under Firestore's 1,000-expression limit via `functions/test/firestore-rules.test.js` (checked unconditionally on `create` and on `update` when `dayProfiles` is in `affectedKeys()`).
- **Field-Level & Family-Scoped Claim Protection (`isValidFamilyUpdate()`, `match /members/{memberId}`):** Clients cannot modify immutable family fields (`createdByUserId`, `joinCode`, `userIds`, `createdAt`) directly, and `name`, `vacationUntil`, `timeZone`, and `globalBufferMinutes` are strictly validated. On member documents, non-admin family members cannot overwrite identity, `createdAt` (protecting the sorting tie-breaker), `claimedBy*`, `deviceAlarmEnabled`, `soundUri`, `wakeWindowMinutes`, `bathroomMinutes`, `systemResetAt`, or `name` fields of another user's claimed member (clients send coordinative partial updates via `toCoordinativeUpdateMap` / `toCoordinativeUpdateData`), while authenticated members within the same family can claim/take over a profile onto their own `uid` and delete unclaimed child profiles.
- **Feedback Collection & `pushMeta` Guard:** Direct client writes to `/feedback` are disallowed (`allow create: if false`); feedback is submitted exclusively through the rate-limited `sendFeedbackEmail` Cloud Function (Admin SDK) with strict payload validation. Client writes to `/users/{uid}/pushMeta/{doc}` enforce `request.time` on `timestamp` to prevent future-timestamp spoofing.
- **Safe Deletion:** Direct client deletion of families is disallowed. Deletion is routed through the `deleteFamily` Cloud Function to guarantee recursive cleanup of member subcollections and user profiles.

### Cloud Functions & Integrity Verification (`/functions`)
- **Timezone-Aware `scheduledMemberReset` & Activity-Aware `cleanupInactiveFamilies`:** `createFamily` persists the creator's validated IANA `timeZone`, allowing `scheduledMemberReset` to evaluate the current date, morning reset window, and weekday per family (cached per run, fallback `Europe/Berlin`). `cleanupInactiveFamilies` checks both `lastUpdatedAt` and `systemResetAt` so families with active automated wake-up resets are never pruned prematurely.
- **Hardened `onMemberScheduleChanged`, `onFamilyScheduleSettingsChanged` & Silent Background Re-Sync:** `onMemberScheduleChanged` (covering member create/delete and all schedule/duration/mode fields) and `onFamilyScheduleSettingsChanged` (watching `vacationUntil`, `globalBufferMinutes`, and `timeZone` on `/families/{familyId}`) resolve `changedBy` within a bounded action window (`-5s` to `+15s`) before acquiring `_pushLocks/{familyId}` (`lastMemberPush` / `lastSettingsPush`). `sendPushToUser` chunks FCM tokens in batches of 500 and splits tokens by `alertsEnabled` (`false` receives silent-only background `schedule_change` pushes via `apns-push-type: background`), triggering `BackgroundAlarmResyncer` on Android and `syncFamilySnapshotToLocalCache` + `AlarmService.rescheduleFromLocalCache` on iOS. `checkEmailRateLimit` atomically enforces hourly and daily limits in a single Firestore transaction, `joinFamilyByCode`/`createFamily` add IP-bucket rate limiting alongside client-side Firebase App Check (`PlayIntegrity` / `DeviceCheck` + `Debug`), and `cleanupUserFirestoreData` (`onUserDeleted`) prunes `/users/{uid}`, `fcmTokens`, and family membership references upon account or inactive-user deletion.
- **Retention & TTL Cleanup (`cleanupExpiredInternalData`):** Weekly scheduled job (`europe-west3`) pruning `/feedback` entries older than 365 days as well as expired `/_integrity_nonces` and `/_rate_limits` (> 48h) in 450-operation batches.
- **Hardened `verifyIntegrityToken`:** Requires Firebase Authentication, enforces a 15/hour per-user rate limit (`_rate_limits`), validates 5-minute token timestamp freshness, requires a valid client `nonce` (16–128 chars) with strict equality check and atomic single-use replay protection (`_integrity_nonces`, 15-minute TTL), requires `PLAY_RECOGNIZED` app licensing/recognition verdict, and checks the exact Android package name (`de.familienwecker.famwake`).
- **Batch Chunking & Externalized Email Config:** `deleteFamily` and member reset batches chunk Firestore writes at 450 operations per commit. Transactional email footers and feedback routing use `resend@^6.50.0` (with transitive CVE overrides) and read `OPERATOR_NAME`, `OPERATOR_ADDRESS`, and `NOTIFY_EMAIL` from `functions/.env` (`functions/.env.example` template) with neutral fallbacks for self-hosting/forks.
