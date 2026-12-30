# Contributing to AmniShield

Thank you for your interest in contributing to **AmniShield** (developed by Al-Haq Studio). All core blocking and focus features are free, open-source (GPL-3.0), and privacy-first.

> **Required Ecosystem Alignment:** Before making changes, clone or connect the [Amni Ecosystem Agent Plugin](https://github.com/alhaq-studio/amni-agent-plugin) so shared rules (`AGENTS.md`), design tokens (`DESIGN.md`), verification checklists (`VERIFICATION.md`), and cross-repo roadmaps stay aligned across AmniShield, AmniGaze, and AmniQuest.

---

## Project Layout & Build Flavors

AmniShield maintains two product flavors under `app/src/`:

- **`app/src/main/`** — Shared code, Compose UI, ViewModels, resources, and tests. **Place all shared changes and ViewModels here.** Never duplicate ViewModels inside flavor source sets.
- **`app/src/playstore/`** — Google Play-specific dependencies (Play Billing, Google Sign-In, FCM). Loaded only when building the `playstore` flavor.
- **`app/src/fdroid/`** — Pure FOSS clean-room stubs with zero proprietary SDKs. Uses Supabase for optional Cloud Sync and offline ECDSA P-256 license verification.

*Note: Do not combine `fdroid` and `playstore` tasks in a single `./gradlew` command because `isFdroidBuild` skips `playstore-dependencies.gradle.kts`.*

---

## Development & Verification Commands

```bash
# F-Droid (FOSS) unit tests and release lint
./gradlew :app:testFdroidDebugUnitTest :app:lintVitalFdroidRelease --no-daemon

# Play Store unit tests and release lint (run separately)
./gradlew :app:testPlaystoreDebugUnitTest :app:lintVitalPlaystoreRelease --no-daemon
```

---

## Guidelines & Invariants

1. **Zero-Knowledge & On-Device First:** All blocking, keyword filtering, usage tracking, and focus logic execute locally on-device. Never add telemetry, analytics SDKs, or unprompted network calls.
2. **Zero Emoji Policy:** Do not use UTF-8 emojis in code, UI, strings, comments, logs, or commit messages. Use Vector Drawables (`ic_*.xml`), Material Symbols, or plain-text tags (`[OK]`, `[INFO]`, `[ERROR]`).
3. **Accessibility Node Safety:** `AmniShieldAccessibilityService` owns `rootNode` recycling. Sub-detectors must never call `rootNode.recycle()` and must wrap child traversals in `try ... finally`.
4. **Main Binder Thread Safety:** Never run reflection-based `Gson().fromJson()` on the Main Binder Thread during `onAccessibilityEvent`. Offload disk writes to `Dispatchers.IO`.
5. **Keep Tests in Sync:** Update or add unit tests for behavior changes and run the relevant flavor test suite before opening a PR.
6. **Clean-Room & FOSS Hygiene:** Never introduce proprietary dependencies into `app/src/main/` or `app/src/fdroid/`. Never commit `keystore.properties`, `.jks`, or private keys.

---

## Key Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — System architecture and invariants
- [docs/BRANDING.md](docs/BRANDING.md) — Trademark and fork policy (GPL-3.0)
- [docs/FEATURE_GATES.md](docs/FEATURE_GATES.md) — Active feature gates and testing notes
- [ROADMAP.md](ROADMAP.md) — Current milestones and Help Wanted items
- [PRIVACY_POLICY.md](PRIVACY_POLICY.md) — Pointer to canonical Privacy Policy at `amnishield.com/legal/privacy/`
- [TERMS_AND_CONDITIONS.md](TERMS_AND_CONDITIONS.md) — Pointer to canonical Terms and Conditions at `amnishield.com/legal/terms/`
- [FDROID_PUBLISHING_GUIDE.md](FDROID_PUBLISHING_GUIDE.md) — F-Droid release and metadata checklist
- [docs/ADMIN_CONSOLE_PLAN.md](docs/ADMIN_CONSOLE_PLAN.md) — 3-Axis Governance & Admin Console plan

---

## Release Stages & Feature Flagging

New features follow a **Preview (Pre-Beta) -> Beta -> Stable** progression governed by `app/src/main/java/com/alhaq/amnishield/utils/FeatureGates.kt`:

- **Preview (`ReleaseStage.PREVIEW`)**: Unstable experiments gated behind the **local** `preview_features_enabled` toggle (`Settings -> Advanced`) and `PremiumManager.isPremium()`. Never treat this toggle as online enrollment, telemetry opt-in, or an auto-update channel.
- **Beta (`ReleaseStage.BETA`)**: User-accessible features labeled with `BetaBadge()` (Compose) or `@drawable/bg_beta_badge` (legacy XML). Currently applies to **Advanced** (Smart Focus Insights & Diagnostics), **Cloud Connected / Sync & Pass**, **Anti-Uninstall**, and **Anti-Bypass**.
- **Stable (`ReleaseStage.STABLE`)**: Verified production features with zero known regressions across both `playstore` and `fdroid` flavors.

---

## Reporting Issues & Submitting PRs

- **Bugs:** Open an issue using `.github/ISSUE_TEMPLATE/bug_report.md` (include Feature Stage & local Preview state)
- **Beta / Preview Feedback:** Open an issue using `.github/ISSUE_TEMPLATE/beta_feedback.md`
- **Features:** Open an issue using `.github/ISSUE_TEMPLATE/feature_request.md`
- **Security / Support:** Email `support@alhaq.uk`
