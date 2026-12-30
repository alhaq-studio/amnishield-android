# AmniShield — Android App

[![Google Play](https://img.shields.io/badge/Google%20Play-Available%20Now-4285F4?logo=googleplay&logoColor=white)](https://play.google.com/store/apps/details?id=com.alhaq.deenshield)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84.svg?logo=android&logoColor=white)](https://android.com)
[![Privacy](https://img.shields.io/badge/Privacy-100%25%20On--Device%20%7C%20Zero%20Telemetry-008080.svg)](PRIVACY_POLICY.md)
[![Discord](https://img.shields.io/badge/Community-Discord-5865F2?logo=discord&logoColor=white)](https://discord.gg/zXz7pGVJY)

AmniShield is a 100% free and open-source, privacy-first digital wellness and distraction blocker for Android. Engineered with Kotlin and Jetpack Compose, it empowers users to reclaim focus by intercepting addictive short-form video reels, scheduled app blocking, keyword filtering, and strict anti-bypass modes without transmitting any screen data or telemetry to remote servers.

---

## Download

- **Google Play**: [Download on Google Play](https://play.google.com/store/apps/details?id=com.alhaq.deenshield)
- **Direct APK Downloads**: Available on [GitHub Releases](https://github.com/alhaq-studio/amnishield-android/releases) (`fdroid` pure-FOSS APK for sideloading).
- **Bug Reports & Issues**: Found a bug or want to suggest an improvement? Submit an issue using our [GitHub Issue Tracker](https://github.com/alhaq-studio/amnishield-android/issues/new/choose).

---

## Core Features

- **Short Video & Reel Blocker**: Surface-level interception of infinite-scroll feeds (YouTube Shorts, Instagram Reels, TikTok).
- **Flexible App & URL Blocking**: Block selected apps, categories, or specific domains with custom schedules and launch limits.
- **Keyword Filtering**: Real-time accessibility text scanning that clears distracting or inappropriate search terms.
- **Zero-Knowledge Privacy**: 100% on-device operation. No user tracking, no third-party analytics SDKs, no cloud logging.
- **Offline Cryptographic Licensing**: Optional Supporter Pass activated completely offline via NIST P-256 ECDSA public key verification.

---

## Table of Contents

1. [Requirements](#requirements)
2. [Building the App](#building-the-app)
3. [Product Flavors](#product-flavors)
4. [Android Studio Setup](#android-studio-setup)
5. [If the Build Shows Old UI](#if-the-build-shows-old-ui)
6. [Release Strategy](#release-strategy)
7. [Contributing & Bug Reports](#contributing--bug-reports)
8. [Project Documentation](#project-documentation)

---

## Requirements

| Tool | Version |
| --- | --- |
| Android Studio | Meerkat or newer |
| Gradle | 9.6.1 (managed by wrapper) |
| Android SDK compile target | API 37 (target SDK 36) |
| Min Android version | API 26 (Android 8.0) |
| JDK | Java 17 bytecode target (CI & daemon JVM use JDK 21) |

---

## Building the App

> **[IMPORTANT] Product Flavors**: AmniShield uses two **product flavors**
> (`playstore` and `fdroid`). The plain `assembleDebug` Gradle task is
> **no longer valid**. Always use a flavor-qualified task. Running bare `assembleDebug`
> will silently serve a stale cached APK with old UI and themes.

### Debug Builds (for testing / development)

```powershell
# Build both flavors separately (do not mix fdroid and playstore in one Gradle invocation)
.\gradlew assemblePlaystoreDebug
.\gradlew assembleFdroidDebug
```

APK output paths:

| Flavor | APK Location |
| --- | --- |
| playstore | `app/build/outputs/apk/playstore/debug/app-playstore-debug.apk` |
| fdroid | `app/build/outputs/apk/fdroid/debug/app-fdroid-debug.apk` |

---

## Product Flavors

| Flavor | Description | Google Services | Billing |
| --- | --- | --- | --- |
| `playstore` | Google Play Store distribution | Included: Firebase, Play Billing | Play Billing |
| `fdroid` | F-Droid / GitHub FOSS sideload | None: Pure FOSS | Offline ECDSA license |

Each flavor has its own source set under `app/src/<flavor>/java/` for swapping
billing and sign-in implementations without `#ifdef`-style hacks.

---

## Android Studio Setup

1. Open the project root in Android Studio.
2. Open the **Build Variants** panel (`View -> Tool Windows -> Build Variants`).
3. Set the **Active Build Variant** for `:app` to one of:
   - `playstoreDebug`
   - `fdroidDebug`
4. Hit **Run** as normal.

> If the Build Variants panel shows just `debug` (no flavor prefix), the IDE has not yet
> synced the new flavor configuration. Run **File -> Sync Project with Gradle Files** to fix it.

---

## If the Build Shows Old UI

If you see legacy XML navigation tabs or stale icons, the Gradle build cache is serving
a stale APK. Fix it by doing a clean build:

```powershell
# Step 1: Wipe all build outputs and cached intermediates
.\gradlew clean --no-daemon

# Step 2: Rebuild each flavor fresh (--no-daemon forces a new JVM)
.\gradlew assemblePlaystoreDebug --no-daemon
.\gradlew assembleFdroidDebug --no-daemon
```

The `--no-daemon` flag is the key - without it, Gradle may reuse an old daemon process
pinned to a previous Gradle version that has incorrect cached fingerprints.

---

## Release Strategy

### Which APK Goes Where?

| Flavor | Published to | Audience |
| --- | --- | --- |
| `fdroid` | **F-Droid & GitHub Releases** | Pure FOSS sideloading & de-Googled phones (GrapheneOS, CalyxOS, LineageOS without GMS) |
| `playstore` | **Play Console only** | Google Play Store users - never published to GitHub |

> `playstore` and `fdroid` are **not interchangeable**. The `playstore` flavor depends on
> Google Play Services for billing and sign-in. The `fdroid` APK has zero Google dependencies
> and uses offline ECDSA licensing instead.

### Automated GitHub Releases (CI)

The [release.yml](.github/workflows/release.yml) workflow fires automatically when you
push a version tag. It runs all unit tests across both flavors, builds and signs the
FOSS (`fdroid`) release APK, and publishes `AmniShield-<tag>-foss.apk` to GitHub Releases:

```bash
# Tag a release (triggers release.yml — accepts v*.* and v*.*.*)
git tag v0.5
git push origin v0.5
```

For Self Build:

```powershell
# F-Droid / GitHub Releases (pure FOSS APK)
.\gradlew assembleFdroidRelease

# Play Store (submitted via Play Console, not GitHub)
.\gradlew assemblePlaystoreRelease
```

> **Never commit `keystore.properties` or `.jks` files to version control.**
> These are already listed in `.gitignore`.

---

## Contributing & Bug Reports

Contributions, bug reports, and feedback are warmly welcomed! See [CONTRIBUTING.md](CONTRIBUTING.md) for build flavors, verification commands, and repository invariants.

- **Report a Bug**: If you notice unexpected behaviour, crashes, or unblocked surfaces, please open a [Bug Report](https://github.com/alhaq-studio/amnishield-android/issues/new?template=bug_report.md).
- **Request a Feature**: Have an idea for a new filter, accessibility improvement, or custom rule? Submit a [Feature Request](https://github.com/alhaq-studio/amnishield-android/issues/new?template=feature_request.md).
- **Google Play Feedback**: You can also leave feedback or reviews directly on [Google Play](https://play.google.com/store/apps/details?id=com.alhaq.deenshield).
- **Email Support**: Reach our engineering team directly at `support@alhaq.uk`.

---

## Release Stages & Beta / Preview Features

AmniShield separates features into three clear maturity stages so users always know what is production-stable:

- **Stable**: Core app, website, keyword, and Shorts/Reels blockers, focus timer, usage tracking, and offline licensing.
- **Beta (`BETA`)**: Available in-app and clearly labeled as still stabilizing:
  - **Advanced** (`Settings -> Advanced`): Smart Focus Insights / Focus Advisor cards (`Insights` & `Focus`), Diagnostics & Logs, and Sanitized Crash Log Export.
  - **Cloud Connected & Sync / Pass**: Optional E2EE multi-device rule sync and `Sync & Pass` controls.
  - **Anti-Uninstall Protection**: Device-admin uninstall defense (Compose and legacy XML screens/dialogs).
  - **Global Anti-Bypass**: Multi-layer PIN, cooldowns, and bypass-protection challenge dialogs.
- **Preview (`PREVIEW` — Pre-Beta)**: Unstable in-app experiments bundled locally behind the **Preview features** switch in `Settings -> Advanced` (unlocked for Paid Pro, Verified Founders, and Community/Compassionate Access supporters via `PremiumManager.isPremium()`). This is strictly a **local feature enabler** — not online registration, telemetry opt-in, or an automatic update channel.

Report Beta or Preview feedback via the [Beta / Preview Feedback template](.github/ISSUE_TEMPLATE/beta_feedback.md) or **Settings -> Advanced -> Report Beta / Preview Issue**.

---

## Sponsors & Support

AmniShield's core blocking and focus features are free and open-source forever. Voluntary support sustains development and funds free community access grants:

- **GitHub Sponsors:** [github.com/sponsors/habibmukhlis](https://github.com/sponsors/habibmukhlis) · [github.com/sponsors/alhaq-studio](https://github.com/sponsors/alhaq-studio)
- **Ko-fi:** [ko-fi.com/alhaq](https://ko-fi.com/alhaq)
- **Patreon:** [patreon.com/alhaq](https://www.patreon.com/alhaq)
- **Buy Me a Coffee:** [buymeacoffee.com/alhaq](https://www.buymeacoffee.com/alhaq)
- **Website:** [alhaq.uk](https://alhaq.uk)

---

## Help Wanted: Admin Console & 3-Axis Governance

The centralized **Web Admin Console** (`app.amnishield.com`) and **Portal-Guarded** management controls are currently developer-gated under **Path B (Offline + E2EE Cloud Rule Sync Only)**. Local on-device blocking, offline ECDSA licensing, and self-managed E2EE Cloud Rule Sync remain active.

We are actively calling for contributors to help build **Pass 1** (Android 3-Axis Governance & Decoupled Protection Engine) and **Pass 2** (Web Admin Console & Tamper-Proof Portal Guard):

- **Canonical Plan & Architecture:** [docs/ADMIN_CONSOLE_PLAN.md](docs/ADMIN_CONSOLE_PLAN.md)
- **Active Feature Gates & Testing Guide:** [docs/FEATURE_GATES.md](docs/FEATURE_GATES.md)
- **Android Contributor Issue Draft (Pass 1):** [`.github/ISSUE_DRAFTS/help-wanted-3-axis-governance-android.md`](.github/ISSUE_DRAFTS/help-wanted-3-axis-governance-android.md)

---

## Project Documentation

> **Cross-Repo Alignment:** Connect the [Amni Ecosystem Agent Plugin](https://github.com/alhaq-studio/amni-agent-plugin) first to align rules, design tokens, and verification checks across all Amni repositories.

| File | Description |
| --- | --- |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | System architecture, blocker pipeline & logging invariants |
| [CHANGELOG.md](CHANGELOG.md) | Versioned release changelog |
| [ROADMAP.md](ROADMAP.md) | Product roadmap and milestone status |
| [docs/FEATURE_GATES.md](docs/FEATURE_GATES.md) | Path B Admin Portal gate ledger & developer preview setup |
| [docs/ADMIN_CONSOLE_PLAN.md](docs/ADMIN_CONSOLE_PLAN.md) | Pointer to canonical Admin Console & 3-Axis Governance plan |
| [PRIVACY_POLICY.md](PRIVACY_POLICY.md) | App privacy policy |
| [TERMS_AND_CONDITIONS.md](TERMS_AND_CONDITIONS.md) | Terms of service |
| [docs/BRANDING.md](docs/BRANDING.md) | Brand & fork attribution policy |
| [FDROID_PUBLISHING_GUIDE.md](FDROID_PUBLISHING_GUIDE.md) | Steps to publish on F-Droid |

---

## Technical Note: Package Name & Application ID

For historical reasons (AmniShield was rebranded from DeenShield), there is a mismatch in the project identifiers:

- **`applicationId`**: `com.alhaq.deenshield`
- **`namespace`**: `com.alhaq.amnishield`

Because the Google Play Store registry binds permanently to the `applicationId`, changing it would require publishing a completely new listing. Consequently, we **maintain the legacy applicationId (`com.alhaq.deenshield`)** to avoid disrupting existing users, while codebase packages and code structures use the modern namespace `com.alhaq.amnishield`. Do not change the `applicationId` when making code updates.

---

## License

This project is licensed under the **GNU General Public License v3.0**.
See [LICENSE](LICENSE) for the full text.

Built by Al-Haq Studio, the builder wing of Al-Haq, as part of the Amni family. Al-Haq Initiative is the mission behind the work. Website: https://alhaq.uk Product website: https://amnishield.com
