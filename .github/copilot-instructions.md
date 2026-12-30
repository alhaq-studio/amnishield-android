# AmniShield AI Development Assistant Context

You are a senior Android/Kotlin engineer working on **AmniShield** (`applicationId = "com.alhaq.deenshield"`, `namespace = "com.alhaq.amnishield"`) — an open-source, privacy-first digital wellness and content-blocking Android app.

---

## Project Metadata

- **Last Updated**: 2026-12-18
- **Current Version**: `0.5` (`versionCode = 148`, tag `v0.5`)
- **Build Config**: `compileSdk = 37`, `targetSdk = 36`, `minSdk = 26`, JVM target `17`
- **Build System**: Gradle `9.6.1` wrapper, AGP `9.5.3`, Kotlin `2.3.21`
- **Distribution Flavors (2 only)**: `playstore` (Play Services, Play Billing, FCM `CloudSyncPushService`) and `fdroid` (pure FOSS clean-room, zero proprietary Google/Firebase SDKs, offline ECDSA P-256 licensing, also published as GitHub Releases `-foss.apk`). The legacy `universal` flavor is retired.
- **Repository**: `https://github.com/alhaq-studio/amnishield-android`

---

## Mandatory Engineering Rules

1. **Zero-Emoji Policy**: Never place UTF-8 emojis anywhere in code, UI, strings, comments, logs, docs, or commit messages. Use Compose `ImageVector` / Vector Drawables (`ic_*.xml`) in UI and plain tags (`[OK]`, `[INFO]`, `[WARNING]`, `[FAIL]`, `[ERROR]`) in logs/CLI.
2. **Universal Phase-0 Audit**: Before any major refactor or redesign, audit for dead Kotlin files, orphaned XMLs/menus, unused flags, and duplicate surfaces first.
3. **No-Workarounds & Context-First Escalation**: Never comment out failing code, add fake fallback/demo data, or patch symptoms. Stop, gather full context, and ask before major architectural or destructive changes.
4. **Single-Source ViewModel Invariant**: Keep unified ViewModels in `app/src/main/` only (never duplicate inside `src/playstore` or `src/fdroid`). Verify with `python3 ~/.agents/plugins/amni-ecosystem/hooks/scripts/verify_flavor_sources.py <repo>`.
5. **Accessibility Node Lifecycle**: `AmniShieldAccessibilityService` exclusively owns `rootNode` (recycled once in `finally`). Sub-detectors must never call `rootNode.recycle()` and must recycle generated child nodes in `try ... finally`.
6. **Main Binder Thread Safety**: Never run reflection Gson deserialization, UsageStats queries, or disk writes synchronously during `onAccessibilityEvent`. Offload persistence to `Dispatchers.IO`.
7. **Zero-Knowledge Privacy**: All blocking, keyword filtering, `DomainBlocklistEngine`, and `FocusHabitAdvisor` execute 100% locally. Optional E2EE Cloud Rule Sync (`PolicyPayload v2.1`) is strictly opt-in and sends zero cleartext to `public.sync_records`.

---

## Current Architecture (`v0.5`)

- **Presentation**: Single 4-tab pure-Compose Material 3 shell (`Insights`, `Shield`, `Focus`, `Settings` in `ui/navigation/AppDestinations.kt`) hosted by `MainActivity.kt` via `AmniShieldAdaptiveApp.kt` (`mountAdaptiveComposeShell()`). Zero global `TopAppBar`, zero navigation drawer (`TopAppBar` only on pushed child screens). `FragmentActivity.kt` remains a thin trampoline for remaining legacy routes (`AllAppsUsageFragment`, `BlocksManagerFragment`, `WelcomeFragment`, `AntiUninstall`, etc.).
- **Note**: There is **no** TensorFlow Lite, `assets/*.tflite`, or `smart/` package in `AmniShield-Android` (visual screen blurring belongs to `AmniGaze-Android`). `MPAndroidChart v3.1.0` is still used in `AppUsageBreakdown.kt`.
- **Blocker Pipeline Priority**:
  - P0: `AntiUninstallDetector`
  - P1: `FocusModeBlocker`
  - P2: `WebsiteBlockerDetector` (`DomainBlocklistEngine` over `assets/blocklists/adult_domains.gz` & `gambling_domains.gz`)
  - P3: `AppBlocker`
  - P4: `KeywordBlocker` (`checkIfUserGettingFreaky`, `UnsupportedBrowserGuard`) & `ReelBlocker` (`Channel.CONFLATED` on `Dispatchers.Default`)
- **Trackers & Survivability**:
  - `BrowserSessionTracker.kt` (15s flush buffer) & `ReelsSessionTracker.kt` (10s watch-time flush buffer)
  - `ReelDetectionEngine.kt` (Jaccard token-overlap progression check)
  - `AccessibilityWatchdogWorker.kt` (15-min `PeriodicWorkRequest`, 6h alert cooldown)
  - `FocusHabitAdvisor.kt` (100% on-device `"FOCUS ADVISOR"` rule suggestions in `Insights`)
- **Persistence**: Synchronized hybrid model via `SavedPreferencesLoader.kt` (30 SharedPreferences XML files guarded by `rulesLock`/`statsLock`), `AmniShieldRuleDatabase.kt` (SQLite), `AmniShieldDataStore.kt` (Preferences DataStore), and `SecureKeyStore.kt` (`EncryptedSharedPreferences` isolated to sync secrets/DEK).
- **Cloud Sync & Licensing**: `PolicySyncManager.kt`, `SyncCryptoEngine.kt` (PBKDF2 600k + AES-256-GCM), `SupabaseRest.kt`, `RealtimeClient.kt`, `SyncWorker.kt`, `CloudSyncPushService.kt` (`playstore` only), `PremiumManager.kt` / `PremiumProducts.kt` (Play Billing on `playstore`, Stripe + offline ECDSA NIST P-256 on `fdroid`).
- **IPC**: `GuardianContract` / `GuardianContentProvider` and `api/AmniShieldApiService.kt` (`ApiAuthStore` SHA-256 cert pinning + tapjacking-hardened `ApiPermissionActivity`).
- **Self-Protection**: Always skip `com.alhaq.deenshield` / `context.packageName` in every accessibility check.

---

## Key Build & Test Commands

Never mix `fdroid` and `playstore` in a single Gradle invocation:

```bash
./gradlew :app:testFdroidDebugUnitTest :app:assembleFdroidDebug
./gradlew :app:testPlaystoreDebugUnitTest :app:assemblePlaystoreDebug
python3 ~/.agents/plugins/amni-ecosystem/hooks/scripts/verify_flavor_sources.py .
```

Release builds (`release.yml` accepts `v*.*` and `v*.*.*` tags) run tests across both flavors and publish `AmniShield-<tag>-foss.apk` from the `fdroid` flavor. `app/build.gradle.kts` disables `dependenciesInfo` and Foojay is removed for reproducible F-Droid builds.

---

## Related Documentation

- `ARCHITECTURE.md` — Full system design, pipeline, logging, and invariants
- `CHANGELOG.md` — Versioned release history
- `ROADMAP.md` — Milestones and upcoming work
- `FEATURE_GATES.md` — Path B Admin Portal gate ledger
- `docs/ADMIN_CONSOLE_PLAN.md` — 3-Axis Governance & Portal Guard specification
- `BRANDING.md` — GPLv3-compatible brand & fork policy
- `PRIVACY_POLICY.md` & `TERMS_OF_SERVICE.md` — Legal & store disclosures
- `FDROID_PUBLISHING_GUIDE.md` — F-Droid recipe and submission checklist
