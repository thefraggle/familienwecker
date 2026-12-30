# Contributing to FamWake

Thank you for your interest in contributing to FamWake! We welcome bug reports, feature suggestions, and pull requests.

## Code of Conduct

This project adheres to the [Contributor Covenant Code of Conduct](CODE_OF_CONDUCT.md). By participating, you are expected to uphold this code.

## Development Setup

All prerequisites, secret templates (`local.properties`, `Secrets.xcconfig`, `functions/.env`), Firebase configuration files, and local emulator instructions are maintained in [README.md](README.md#️-developer-setup).

### Cross-Platform Parity
FamWake maintains 1:1 behavioral parity between Android and iOS:
* Changes to scheduling, lookahead, or domain logic in `/shared` (Kotlin Multiplatform) must be mirrored in `/ios` (Swift) and verified against the shared JSON test vectors in `test-vectors/scheduler_cases.json`.
* Localization keys in `app/src/main/res/values/strings.xml` and `ios/FamWake/Resources/Localizable.xcstrings` must stay synchronized across all supported locales.

### Verification Commands

```bash
# Android unit tests & debug build
./gradlew testDebugUnitTest assembleDebug

# iOS Simulator build & unit tests (macOS)
xcodebuild -project ios/FamWake.xcodeproj -scheme FamWake -destination "generic/platform=iOS Simulator" build CODE_SIGNING_ALLOWED=NO
xcodebuild -project ios/FamWake.xcodeproj -scheme FamWake -destination "platform=iOS Simulator,name=iPhone 16" test CODE_SIGNING_ALLOWED=NO

# Cloud Functions & Firestore Rules expression-budget tests
npm --prefix functions test
```

## Pull Request Guidelines

1. **Keep it focused**: One bugfix or feature per PR.
2. **Test your code**: Ensure all relevant unit tests pass before submitting.
3. **No secrets**: Never commit private keys, keystores, or configuration files (`local.properties`, `google-services.json`, `GoogleService-Info.plist`, `Secrets.xcconfig`, `functions/.env`).
4. **Commit messages**: Use [Conventional Commits](https://www.conventionalcommits.org/) (e.g., `fix: ...`, `feat: ...`, `docs: ...`).

## Questions & Contact

For questions, support, or feedback, please reach out to **hey@goork.de** or open an issue on GitHub.
