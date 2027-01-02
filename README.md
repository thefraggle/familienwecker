# ⏰ **FamWake** – Smart Family Alarm & Morning Scheduler

[![Website: familienwecker.de](https://img.shields.io/badge/Website-familienwecker.de-blue)](https://familienwecker.de)
[![License: GPL-3.0 with Exceptions](https://img.shields.io/badge/License-GPL%203.0%20w%2F%20exceptions-purple.svg)](LICENSE)

Stop the morning chaos! **FamWake** is the smart family alarm & bathroom scheduler that organizes your morning routine as a synchronized team.

👉 **Available now on the App Store and Google Play Store:**  
🌐 [familienwecker.de](https://familienwecker.de)

---

## ✨ Highlights

* **Smart Morning Schedule:** Intelligent scheduling coordinates bathroom slots, breakfast, and wake-up times for the whole family.
* **In Sync & Real-Time:** Live status updates for everyone – no more bathroom queues and zero morning stress.
* **No Account Required:** Start immediately without registration, use one-tap clipboard join, or import a plan in one click from the [familienwecker.de](https://familienwecker.de/planer-en.html) web calculator, with instant weekday defaults (Mon–Fri) and one-tap schedule presets. Optional account (Google, Apple, or Email) syncs seamlessly across multiple devices and includes direct in-app account deletion.
* **Maximum Flexibility:** Weekday routines with 7-day lookahead, silent background alarm re-sync on overnight schedule or vacation updates, vacation/holiday mode, "Already awake" feature, 30s crescendo gentle alarm, evening routine check (20:30), Direct Boot / Lock Screen resilience, and 25 supported languages (22 languages + 3 regional dialects).
* **Accessible Native Design System:** Unified spacing, typography, and modal patterns across Android (Material 3) and iOS (SwiftUI) with WCAG AA contrast and full Reduced Motion support.
* **Privacy-First & Ad-Free:** All core features are free without ads or subscriptions, strictly privacy-focused, with optional anonymous analytics (self-hosted Aptabase, no third-party or cross-app tracking).

---

## 🛠️ Developer Setup

FamWake uses a shared Kotlin Multiplatform (`:shared`) module for algorithms and models on Android, paired with a 100% native SwiftUI implementation on iOS and a Firebase backend.

### Prerequisites
* **OS**: macOS (required for iOS builds)
* **JDK**: Java 17+ (Java 21+ required for Firebase Local Emulators)
* **Android**: Android Studio & Android SDK (Target SDK 36)
* **iOS**: Xcode 26+ & Swift 5.10+ / 6 (for `AlarmKit`)
* **Backend**: Node.js 22 & Firebase CLI (`npx firebase-tools`)

### Configuration & Secrets
For local builds, template files are provided and must be populated:
* **Android**: 
  * Place your Firebase configuration in `app/google-services.json`.
  * Copy `local.properties.example` to `local.properties` in root and populate your local values:
    ```properties
    DEFAULT_WEB_CLIENT_ID=your_google_web_client_id
    REVENUECAT_PUBLIC_API_KEY=your_revenuecat_key
    # Optional (only initialized in non-debug builds when both key and host are set):
    APTABASE_APP_KEY=your_aptabase_key
    APTABASE_HOST=https://your-aptabase-host
    ```
* **iOS**: 
  * Copy `ios/FamWake/Config/Secrets.xcconfig.template` to `ios/FamWake/Config/Secrets.xcconfig` and insert your API keys (`APTABASE_APP_KEY` and `APTABASE_HOST` remain empty by default so local builds and forks do not emit telemetry).
  * Place your iOS Firebase configuration in `ios/FamWake/GoogleService-Info.plist`.
* **Cloud Functions**:
  * Copy `functions/.env.example` to `functions/.env` and configure `OPERATOR_NAME`, `OPERATOR_ADDRESS`, and `NOTIFY_EMAIL` for notification emails and feedback forwarding.
  * For deployments, configure Firebase Secret Manager keys: `RESEND_API_KEY` (Resend transactional email API key) and `PRIMARY_ADMIN_UID` (Firebase UID of the primary admin).
  * Start local Firebase Emulators for Auth/Firestore/Functions testing:
    ```bash
    npx --package firebase-tools firebase emulators:start
    ```

### Project Structure
* `/app`: Android Application (Jetpack Compose, Room, Kotlin)
* `/ios`: iOS Application (SwiftUI, AlarmKit, Live Activities, native Scheduler & 7-day lookahead engine)
* `/shared`: Kotlin Multiplatform shared module (`Scheduler`, `AlarmPlanner`, `MemberScheduleSummary`, `PlanImportCodec`, `test-vectors/scheduler_cases.json`, `test-vectors/plan_import_cases.json`, shared models, settings, Room DB)
* `/functions`: Firebase Cloud Functions (Node.js 22 backend)
* `/distribution`: App store assets, listings across 29 locales, and release automation scripts
* `/docs`: Documentation and changelogs (German & English)

### Core Build Commands

#### Android
```bash
# Run unit tests
./gradlew testDebugUnitTest

# Assemble debug build
./gradlew assembleDebug
```

#### iOS
Open `ios/FamWake.xcodeproj` in Xcode or build via terminal:
```bash
# Build for iOS Simulator
xcodebuild -project ios/FamWake.xcodeproj -scheme FamWake -destination "generic/platform=iOS Simulator" build CODE_SIGNING_ALLOWED=NO

# Run iOS unit tests
xcodebuild -project ios/FamWake.xcodeproj -scheme FamWake -destination "platform=iOS Simulator,name=iPhone 16" test CODE_SIGNING_ALLOWED=NO
```

#### Firebase Backend
```bash
# Run Cloud Functions & live Firestore Rules expression-budget tests
npm --prefix functions test

# Deploy Firestore rules, indexes, and Cloud Functions
npx --package firebase-tools firebase deploy
```

---

## ⚖️ License

This project is licensed under the **GNU General Public License v3.0 (GPL-3.0)** with **GPLv3 Section 7 Additional Permissions** for digital application store distribution (Apple App Store, Google Play Store) and proprietary SDK linking (Firebase, RevenueCat, Aptabase, Apple AlarmKit, Play Integrity). See the [LICENSE](LICENSE) file for the full text.

* [Website](https://familienwecker.de)
* [Architecture](ARCHITECTURE.md)
* [Contributing](CONTRIBUTING.md)
* [Changelog](docs/CHANGELOG.en.md)
* [Security Policy](SECURITY.md)
* [Privacy Policy](https://familienwecker.de/privacy-policy.html)
* [Imprint](https://familienwecker.de/imprint.html)
* [Account Deletion](https://familienwecker.de/account-deletion.html)
* [Contact / Support](mailto:hey@goork.de)

