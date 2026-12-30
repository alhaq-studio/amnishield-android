# Changelog

All notable changes to AmniShield will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [0.5.1] - 2026-12-26 (versionCode 149)

### Changed
- **Free Anti-Uninstall on Google Play:** Unlocked Anti-Uninstall protection (`requiresPremium = false`) across both Play Store and F-Droid builds.
- **GDPR Art. 17 & Play Store Account Deletion:** Replaced the hard paid-subscription block in `AccountDeletionGuardDialog` with a clear billing warning, a direct subscription-management link, an explicit acknowledgement checkbox, and typed `DELETE` confirmation.
- **2-Tier Shared Al-Haq Account Deletion:** Made `supabase/functions/delete-account` app-scoped by default (preserving shared `auth.users` when sibling app sub-profiles such as AmniQuest exist), added dedicated global deletion endpoint `supabase/functions/delete-alhaq-account`, and restricted CORS on deletion and checkout Edge Functions to the explicit Al-Haq / AmniShield origin allowlist.
- **Stripe Checkout Hardening:** Removed retired Lifetime product/tier handling, switched live price resolution to environment variables with Stripe API lookup fallback, hardened `verify_session` product/payment/DB-error validation, and returned HTTP `400` on invalid price IDs.
- **Retired Lifetime & Dead Link Cleanup:** Removed unused retired Lifetime strings across all 10 `strings.xml` locales and F-Droid billing stub; replaced dead `alhaq-initiative.org` links with `alhaq.uk`.
- **Release & F-Droid Hygiene:** Hardened `.github/workflows/release.yml` to fail loudly if signing secrets are missing and validate `workflow_dispatch` release tag refs; aligned `com.alhaq.deenshield.yml` and `FDROID_PUBLISHING_GUIDE.md` to `GPL-3.0-or-later`, removed forbidden `AutoName` and retired `app/src/universal`, and updated `PRIVACY_POLICY.md`, `TERMS_AND_CONDITIONS.md`, and `data_safety_sample.csv`.
- **Code Polish & Brand/Spelling Sync:** Updated `UsageStatOverlayManager` display cutout handling for API 30+ and removed unreachable `TYPE_PHONE` branch; included compassionate-access state in `SettingsScreen` preview eligibility key; cleaned stale emoji entries from `app/lint-baseline.xml`; aligned brand naming (`AmniGaze`/`AmniHaze`) and `en-GB` prose spelling.

### Notes
- **Deprecated `androidx.security:security-crypto`:** Tracked for a dedicated future key-storage migration; no in-place crypto migration is performed in v0.5.1 to preserve existing encrypted sessions safely.
- **Git Tag Immutability:** Historical release tags (including `v0.5` for F-Droid MR `!47707`) are kept immutable for auditability and reproducible builds.

---

## [0.5] - 2026-12-26 (versionCode 148)

### Updated (F-Droid Compliance & Release Sync)
- **Free Core on F-Droid:** Unlocked `anti_uninstall` (`requiresPremium = BuildConfig.IS_PLAYSTORE`) and suppressed automatic Play upsell reminders on F-Droid builds.
- **Disclosures & Offline Mode:** Removed automatic network fetch on "Our Journey & Founders" (now manual Refresh with IP notice); added first-time Cloud Connected opt-in disclosure dialog; hid Pull/Push, username, and recovery email when offline or signed out.
- **Retired Lifetime Tier:** Removed Lifetime purchase chip from onboarding, disabled/hid Lifetime card in `PremiumFeaturesFragment` (while preserving restore support for existing owners), updated strings, and archived `AmnShield-Lifetime` in live Stripe.
- **Docs & Legal Sync:** Updated `PRIVACY_POLICY.md`, renamed `TERMS_OF_SERVICE.md` to `TERMS_AND_CONDITIONS.md` (both synced to v2.2 pointing to `amnishield.com/legal/`), added `CONTRIBUTING.md`, updated `README.md` with Sponsors links, and removed outdated `Signing Report-AmniShield.txt`.
- **Stripe Live Plans Endpoint:** Added read-only `list_plans` endpoint (`GET`/`POST`) and AmniShield product allowlist validation in `supabase/functions/stripe-checkout/index.ts`.

### Added
- **On-Device Focus Advisor (`FocusHabitAdvisor`)**:
  - Added pure local heuristic engine (`FocusHabitAdvisor.kt`) evaluating daily app minutes (`>= 45m`), daily open counts (`>= 15`), short-form consumption (`>= 20` videos or `>= 15m`), and top web domains (`>= 20m`) to offer 1-tap `UnifiedBlockRule` cards under `FOCUS ADVISOR` in `Insights` (`StatsAdaptiveScreen.kt`, `StatsScreen.kt`).
  - Persists dismissals in `focus_advisor_prefs`, skips targets covered by active rules, and respects `isSmartRecommendationsEnabled()`.
- **Real Weekly Usage Calculator (`WeeklyUsageReportCalculator`)**:
  - Added `WeeklyUsageReportCalculator.kt` powered by real `ScreenTimeCalculator`, `UsageStatsHelper` sessions, and `BlockingStatsManager` interceptions (replacing synthetic `mins / 5` metrics and hardcoded fallback curves).
- **Accessibility Service Watchdog (`AccessibilityWatchdogWorker`)**:
  - Added 15-minute `PeriodicWorkRequest` (`amni_accessibility_watchdog`) checking `AppPreferences`/`isFirstLaunchComplete` and Accessibility status with a 6-hour alert cooldown on `CHANNEL_ID_SECURITY_ALERTS`.
- **Brand & Fork Policy (`BRANDING.md`)**:
  - Added GPLv3-compatible `BRANDING.md` notice at repository root.
- **Permanent Engineering Invariants**:
  - Codified the **Universal Phase-0 Audit Rule** and **No-Workarounds & Context-First Escalation Rule** in `ARCHITECTURE.md` and `amni-ecosystem/rules/AGENTS.md`.
- **Expanded Verification Suite**:
  - Added `AppDestinationsTest`, `WeeklyUsageReportCalculatorTest`, `AccessibilityWatchdogWorkerTest`, and `FocusHabitAdvisorTest` (verified `331` F-Droid / `337` Play Store unit tests passing at pre-bump check; `fdroidDebug` APK should be rebuilt for v0.5).

### Changed
- **Single 4-Tab Pure-Compose Shell**:
  - Enabled `adaptive_compose_shell_enabled` by default in `SavedPreferencesLoader.kt`, removed global top app bar and navigation drawer in `AmniShieldAdaptiveApp.kt`, and consolidated tabs to `Insights`, `Shield`, `Focus`, and `Settings` with `PinPromptDialog` bypass gating.
  - Moved `WeeklyUsageReportScreen` under `Insights` (`AppRoutes.WEEKLY_REPORT`) and retired `AdvancedScreen` inline into `SettingsScreen` (`SECURITY & ANTI-BYPASS`).
  - Relocated live unique controls from retired micro-config screens into `AlwaysOnShieldsComponents.kt` and `SettingsScreen.kt`.
- **2-Flavor Build Simplification**:
  - Dropped the redundant `universal` build flavor (`app/src/universal/` removed); retained `playstore` and `fdroid` flavors only (`release.yml` publishes `AmniShield-${TAG}-foss.apk`).
- **Typography, Honest State & Onboarding Hardening**:
  - Added `inter_bold.ttf`, updated `res/font/inter.xml` (`400`/`500`/`600`/`700`), and mapped `SemiBold`/`Bold` in `Type.kt` to `R.font.inter_bold`.
  - Zeroed placeholder demo counters/lists and empty profile defaults in `AmniShieldState.kt`.
  - Flattened redundant `BorderStroke` outlines on standard non-selected cards across `StatsScreen.kt`, `UnifiedBlocksDashboardScreen.kt`, and `ProfileScreen.kt`.
  - Removed `"Skip for now (Protection Off)"` on Step 5 of `OnboardingScreen.kt`, strictly requiring `isAccessibilityGranted == true` to advance.
- **Tracker Disk I/O Throttling**:
  - Buffered writes in memory inside `BrowserSessionTracker.kt` (`15_000L` ms threshold) and `ReelsSessionTracker.kt` (`10L` s threshold, keeping 1s in-memory overlay updates).
- **F-Droid Reproducible Build Hygiene & Release Trigger**:
  - Removed the Foojay toolchain resolver plugin from `settings.gradle.kts` and `api.foojay.io` URLs from `gradle/gradle-daemon-jvm.properties` (set `toolchainVersion=21`).
  - Added `dependenciesInfo { includeInApk = false; includeInBundle = false }` to `app/build.gradle.kts`.
  - Broadened `.github/workflows/release.yml` tag trigger to accept both `v*.*.*` and `v*.*` (so `v0.5` triggers automated builds), and added `fastlane/metadata/android/en-US/changelogs/148.txt`.
- **Codebase Cleanup, Utility Rewrites & IPC Hardening**:
  - Deleted unused verbatim files (`RemoteUsageStore.kt`, `SyncEntitlement.kt`, `FcmPush.kt`, `SyncProviderFactory.kt`), rewrote `UnsupportedBrowserGuard.kt` (replacing `BrowserBlocker.kt`), `CloudSyncPushService.kt` (replacing `AmniMessagingService.kt` / fixing `AmnMessagingService` typo), `DisplayTimeFormatter.kt` (replacing `TimeTools.kt`), and `FocusTimerNotificationController.kt` (replacing `NotificationTimerManager.kt`), and rewrote `ReelDetectionEngine.isSubstantialTextChange()` with token Jaccard similarity.
  - Fixed `HorizontalNumberPicker` nested `decrementButton.apply` copy-paste bug, hardened `ApiPermissionActivity` against tapjacking/overlay occlusion, added `@Synchronized` and SHA-256 signing-cert pinning in `ApiAuthStore`, and removed legacy `TELEGRAM_URL` / `apps/testing` links.
  - Fixed `BrowserSessionTracker`, `ReelsSessionTracker`, and `AccessibilityWatchdogWorker` edge cases flagged by verification swarm, and added `DisplayTimeFormatterTest` plus expanded `FocusHabitAdvisorTest` and `AccessibilityWatchdogWorkerTest`.
- **Documentation Sync Across All 14 Repo Docs**:
  - Updated `ARCHITECTURE.md`, `README.md`, `CHANGELOG.md`, `ROADMAP.md`, `BRANDING.md`, `FDROID_PUBLISHING_GUIDE.md`, `PRIVACY_POLICY.md`, `TERMS_OF_SERVICE.md`, `FOUNDERS.md`, `FEATURE_GATES.md`, `.github/copilot-instructions.md`, `docs/ADMIN_CONSOLE_PLAN.md`, `.github/ISSUE_DRAFTS/help-wanted-3-axis-governance-android.md`, and `.github/ISSUE_TEMPLATE/{bug_report.md,config.yml}` to match `v0.5` (`versionCode 148`).
- **Cloudflare Asset Links Verification Fix**:
  - Added path-scoped Cloudflare Zero Trust Access Bypass rule for `app.amnishield.com/.well-known/assetlinks.json` (`HTTP/2 200`, `application/json; charset=utf-8`) while keeping `app.amnishield.com/` protected (`HTTP/2 302`).

### Removed
- Deleted `CrashRecoveryActivity.kt`, `CrashRecoveryComposeScreen.kt`, `LauncherActivity.kt`, `ManageKeywordsActivity.kt`, `NotificationsActivity.kt`, `RemindersActivity.kt`, `AdvancedScreen.kt`, `AdvancedFragment.kt`, 5 `*ConfigScreen.kt` files, `FeatureConfigFragments.kt`, `WebsiteBlockerConfigFragment.kt`, `TweakUsageTracker.kt`, `NavigationDrawerDrafts.kt`, `activity_main.xml`, `main_menu.xml`, `bottom_nav_menu.xml`, `drawer_menu.xml`, `menu_notifications.xml`, `attrs.xml`, `dialog_config_tracker.xml`, and orphaned legacy XML layouts/fragments/adapters.

### Fixed
- Closed the external account-deletion bypass in `SettingsScreen.kt` by routing `settings_account_deletion_row` to `ProfileScreen.kt` where `runWithGlobalAntiBypass` and paid-subscription checks apply.
- Fixed `MainActivity.kt` Activity-leaking `adaptiveViewModel` binding and ensured `!isFirstLaunchComplete()` runs before mounting the Compose shell.
- Fixed `ScreentimeWidgetProvider` and `QuickFocusWidgetProvider` broadcast action alignment.

---

## [0.4.1] - 2026-12-06 (versionCode 147)

### Added
- **Profile Redesign & Encrypted Backup Restore**:
  - Redesigned `ProfileScreen` with local JSON profile export/import (`ProfileBackupManager`), photo restoration, and `RestoreBypassProtection` challenge verification before importing backups.
  - Added verified recovery-email updates and DEK-encrypted identity/configuration sync payloads.
- **Onboarding & IPC Hardening**:
  - Refactored onboarding flow (`OnboardingScreen`, `OnboardingPermissionsAndAccessSteps`), hardened `GuardianContentProvider` / `AmniShieldApiService` IPC verification, and added Robolectric UI (`OnboardingFlowUiTest`) and security test suites.

### Changed
- **F-Droid FOSS Build Isolation**:
  - Attempted Foojay toolchain resolver removal *(actually completed in v0.5 across `settings.gradle.kts` and `gradle/gradle-daemon-jvm.properties`)*.
  - Isolated Play Store, Google Auth, Play Billing, and Firebase Messaging dependencies into `app/playstore-dependencies.gradle.kts` (conditionally excluded from F-Droid builds).

---

## [0.4.0] - 2026-11-25 (versionCode 146)

### Added
- **Unified Blocks Manager & Always-On Shields Redesign**:
  - Added the redesigned `UnifiedBlocksDashboardScreen`, `CreateOrEditBlockScreen`, `SelectTargetsScreen`, and `WeeklyUsageReportScreen` flow inside `BlocksManagerAdaptiveScreen`.
  - Introduced `UnifiedBlockRule` supporting combined weekly schedules, launch/open limits, and per-rule authentication.
  - Added `AlwaysOnShieldsConfig` (Short Video & Reels Guard, Permanent Website Guard, Keyword & Search Filter) with asymmetric lock friction (`ShieldLockConfig`) and Pro expiry unlock safety.
- **High-Speed Domain Blocklist Engine (`DomainBlocklistEngine`)**:
  - Primitive sorted 64-bit FNV-1a hash matcher backed by gzipped `adult_domains.gz` and `gambling_domains.gz` assets loaded off the Main Binder Thread.
- **Synchronized Hybrid Storage & Pure Compose Navigation**:
  - Relational SQLite persistence (`AmniShieldRuleDatabase`, V1 -> V2 migrations) and reactive Preferences DataStore (`AmniShieldDataStore`) synchronized with `SavedPreferencesLoader` mutex locks.
  - Pure Compose adaptive navigation shell (`AmniShieldAdaptiveApp`) alongside `FragmentDestination` type-safe routing.
- **Expanded Verification Suite**:
  - Added unit test suites covering `UnifiedBlockRule`, `AlwaysOnShieldsConfig`, `AlwaysOnShieldAuthTest`, `DomainBlocklistEngine`, `AmniShieldRuleDatabase`, `FragmentDestination`, and `OnboardingStateHelpers` (169 unit tests per flavor).

### Changed
- **GitHub Release Pipeline**:
  - Fixed `release.yml` keystore conditional check so push events no longer trigger workflow validation failures.
  - Configured GitHub Releases to publish exclusively the signed FOSS (`fdroid`) APK (`AmniShield-<tag>-foss.apk`).
- **Accessibility Engine Hardening & Store Compliance**:
  - Enforced Main Binder Thread safety, non-cancelable prominent disclosure (`AccessibilityDisclosureDialog`), mandatory accessibility onboarding gate (`PermissionsScreen`), and rotation state preservation.

### Fixed
- Fixed `DomainBlocklistEngine` failing to match the leading domain in UTF-8 BOM-encoded gzipped blocklists (`pornhub.com` and `stake.com`) by stripping `\uFEFF` during normalization.
- Fixed web filter toggle broadcast action to dispatch `INTENT_ACTION_REFRESH_WEBSITE_BLOCKER`.
- Removed remaining UTF-8 emojis from helper scripts, docs, and webhook templates to enforce zero-emoji compliance.

---

## [0.3.1] - 2026-10-05 (versionCode 145)

### Added
- **Continuous Cross-App & Cross-Session Shortform Tracking**:
  - Daily cumulative accumulation for Reels and Shorts counts (todayScrolled) and watch duration (todayWatchSeconds) preserved across app launches, foreground swaps, and device reboots.
  - Multi-app daily tracking supporting YouTube Shorts, Instagram Reels, TikTok, Facebook Reels, and popular community clients (ReVanced, Morphe, MyInsta, Instagram Lite, Facebook Lite).
  - Midnight date-rollover automation resetting active comparator caches at 00:00 without losing persistence.
- **Deep Fallback Node Comparator & ViewPager2 Recognition**:
  - Dynamic fallback scanning in ReelDetectionEngine traversing child view trees up to depth 8 to capture video titles, creators, and audio tags when platform container resource IDs change dynamically.
  - Interception of AccessibilityEvent.TYPE_VIEW_SELECTED for immediate capture of vertical page-swiping across ViewPager2 implementations.
  - Fallback window node inspection (event.source fallback on rapid gestures).
- **Floating Counter Pill Overlay Enhancements**:
  - Synchronous main-thread UI binding via runOnMain eliminating race conditions during window attachment.
  - Real-time display of accumulated daily count and total watch time immediately upon opening any candidate platform.
  - Automatic time format adaptation to hh:mm:ss once watch duration exceeds 60 minutes.
- **Website Domain Usage Tracking (BrowserSessionTracker)**:
  - Low-overhead 2-second active window polling when browsers are in the foreground.
  - Per-domain duration tracking and aggregation with broadcast receiver lifecycle managing screen on/off power saving.

### Fixed
- **Aggressive Session Reset Loop**:
  - Replaced immediate 1-second session teardown with 3-consecutive-poll debounced confirmation, eliminating false resets during loading spinners, swipe gestures, and comment drawers.
  - Retained seen reels cache on session switch via clearActiveDynamicText() so switching apps does not reset today's unique video tally.
- **Scroll Rate Throttle**:
  - Enforced 500ms time gate on rapid swipe increments to prevent double-counting inertial bounces.

---

## [0.3.0] - 2026-09-29 (versionCode 144)

### Added
- **Pre-Registration Founder Pass & Entitlements**:
  - Integrated Google Play Billing pre-registration entitlement check for `amnishield_founder_pass`.
  - Gated Founder Pass claim and public directory opt-in exclusively to verified pre-registered supporters.
  - Automatic 90-day Full Security Suite grant (triple-PIN barrier, anti-uninstall defense, anti-tamper).
  - Hardware monotonic clock protection (`verifyFounderPassMonotonicExpiry`) preventing system clock manipulation.
  - Permanent Founder Obsidian Gold theme and lifetime verified founder badge unlock.
- **Our Journey & Founding Supporters Wall**:
  - Dedicated "Our Journey & Founders" screen accessible to all users via Settings and Navigation.
  - Public Founding Supporters Wall displaying all early pioneers, pioneer IDs, joined dates, and verified gold badges.
  - Informational "Pre-Registration Milestone" card displayed for regular users explaining the founding milestone.
  - Contextual "Verified Pre-Registration Founder" badge chip displayed in user Profile.
- **Privacy & Legal Infrastructure**:
  - Zero-knowledge opt-in architecture supporting pseudonyms and anonymous handles with 0 personal telemetry.
  - Published comprehensive Founder Pass Terms & Conditions at `/legal/founder-pass/` with zero auto-billing guarantees.

### Security & Build Verification
- Verified release packaging across all distribution channels:
  - Production Play Store App Bundle (`.aab`) signed with production keystore.
  - Direct Universal Release APK (`.apk`) verified on live device.
  - Pure F-Droid FOSS Release APK (`.apk`) strictly free of proprietary dependencies.
- Full R8 minification, native debug symbols, and `lintVital` pass with zero warnings or errors.
- Strict Universal Zero Emoji compliance across UI, strings, and code.

---

## [0.2.1] - 2026-09-03 (versionCode 143)

### Added
- **Focus Session Workspace Overlay**:
  - Live real-time session countdown timer displaying remaining minutes and seconds.
  - Dedicated focus overlay mode with quick access to essential whitelisted tools.
  - Automatic workspace launch upon starting a focus session when selected.
- **Dynamic Mindful Breathing Pause**:
  - Automatically resolves package names to app names and icons via `PackageManager`.
  - Contextual blocker badges: `[APP BLOCKER]`, `[WEBSITE BLOCKER]`, `[REELS BLOCKER]`, `[KEYWORD BLOCKER]`, and `[FOCUS MODE PAUSE]`.
  - Context-aware cognitive friction messages tailored to each interception type.
- **Focus Warning Dialog**:
  - Added dedicated focus warning screen mode (`WARNING_SCREEN_MODE_FOCUS_MODE`) preventing silent home exits.
  - Strict enforcement with bypass controls hidden during active focus sessions.
  - In-app customization dialog for focus reminder messages.
- **Focus Settings Categorization**:
  - Organized focus configuration into two clear sections: `QUICK FOCUS DEFAULTS` and `GLOBAL FOCUS & SECURITY ENGINE` with status pill badges.
  - 3-way interception selector: Focus Space Workspace Overlay (Recommended), Focus Warning Dialog (Default), and Silent Instant Exit (Opt-in).
- **Tooling & Build System**:
  - Added automatic Android Studio JBR runtime detection in `gradlew.bat`.
  - Configured `org.gradle.java.home` in `gradle.properties` for seamless Gradle builds across IDE and CLI environments.

### Changed
- **Header Optimization**: Removed bulky "Daily Wellbeing & Mindfulness" header from the Quick Focus screen to maximize screen real estate above the fold.
- **Integrated Focus Settings**: Embedded the settings cog icon directly into the top-right corner of the Hero Focus Card.
- **Rebranding**: Rebranded blocker reaction option from "AmniSpace Mindful Focus Space" to "Mindful Breathing Pause" across App Blocker and Website Blocker configuration screens.
- **Accessibility Enhancements**: Gated DOM tree walks and ensured complete node recycling in `ReelActionHandler` and `AmniShieldAccessibilityService`.

### Security & Compliance
- Full 16 KB page memory alignment verification for Android 15+.
- Zero telemetry and 100% on-device local blocking enforcement.
- Strict Universal Zero Emoji policy enforced across UI and code.

---

## [0.2.0] - 2026-09-03 (versionCode 142)

### Added
- F-Droid publishing recipe (`com.alhaq.deenshield.yml`) and complete packaging guide.
- GitHub Actions CI/CD automated release pipeline with test gating.
- Material 3 adaptive tokens across all feature configuration screens.

### Fixed
- Fixed Play Store and F-Droid build flavor separation.
- Fixed 16 KB page memory alignment in JNI packaging.

---

## [0.1.11] - 2026-08-30 (versionCode 141)

### Added
- Quick Focus session launcher dialogue with duration presets.
- Dynamic Whitelisted apps selector for focus sessions.
- Room database migration for scheduled focus rules.

---

## [0.1.10] - 2026-08-27 (versionCode 140)

### Added
- Short-form video (Reels & Shorts) interceptor for YouTube, Instagram, and TikTok.
- Offline ECDSA NIST P-256 license verification engine.
- Biometric lock support for Settings and Blocker configurations.
