# AmniShield System Architecture & Engineering Guide

> **Cross-Repo Alignment:** Connect the [Amni Ecosystem Agent Plugin](https://github.com/alhaq-studio/amni-agent-plugin) first to align shared rules, design tokens, and verification checks across all Amni repositories.

## Overview

AmniShield is an open-source, privacy-first digital wellness and content-blocking application for Android. It operates via a dedicated Android Accessibility Service pipeline, local SharedPreferences persistence (30 specialized XML files orchestrated by `SavedPreferencesLoader.kt`), a relational SQLite persistence layer (`AmniShieldRuleDatabase` for structured blocking rules, screen-time limits, and `UnifiedBlockRule` projections), a reactive Preferences DataStore layer (`AmniShieldDataStore`), hardware-backed EncryptedSharedPreferences strictly isolated to Supabase authentication tokens (`SecureKeyStore`), IPC via `GuardianContract` / `GuardianContentProvider`, and on-device diagnostic logging.

---

## Core Architectural Layers

```
+------------------------------------------------------------------------+
|                 Single-Shell Compose Architecture (v0.5)               |
|  +------------------------------+    +------------------------------+  |
|  | MainActivity.kt              |    | FragmentActivity.kt          |  |
|  | Compose Host (4 bottom tabs) |    | Thin Trampoline (widgets &   |  |
|  | via mountAdaptiveComposeShell|    | remaining Fragment routes)   |  |
|  +--------------+---------------+    +------------------------------+  |
|                 |                                                      |
|  +--------------v---------------------------------------------------+  |
|  | AmniShieldAdaptiveApp.kt & Unified Blocks Manager                |  |
|  | NavigationSuiteScaffold (Insights, Shield, Focus, Settings),     |  |
|  | no global TopAppBar/Drawer, StatsAdaptiveScreen + FocusHabit     |  |
|  | Advisor, WeeklyUsageReportScreen, BlocksManagerAdaptiveScreen,   |  |
|  | UnifiedBlocksDashboardScreen, CreateOrEditBlockScreen,           |  |
|  | SelectTargetsScreen, AlwaysOnShieldsComponents, FocusModeConfigScreen|  |
|  +------------------------------------------------------------------+  |
+-----------------------------------+------------------------------------+
                                    |
+-----------------------------------v------------------------------------+
|                  ViewModel & Reactive State Management                 |
|                 (AmniShieldViewModel, AmniShieldState)                 |
+-----------------------------------+------------------------------------+
                                    |
+-----------------------------------v------------------------------------+
|                      Hybrid Local Persistence Layer                    |
|  +------------------------------+ +----------------------------------+ |
|  | AmniShieldRuleDatabase.kt    | | AmniShieldDataStore.kt           | |
|  | Relational SQLite Database   | | Jetpack Preferences DataStore    | |
|  | (AppBlockRule, ScreenTime,   | | (Flags, Onboarding Consent,      | |
|  |  UnifiedBlockRule projection)| |  Theme, PIN Settings)            | |
|  +--------------+---------------+ +-----------------+----------------+ |
|                 |                                   |                  |
|  +--------------v-----------------------------------v----------------+ |
|  | SavedPreferencesLoader.kt (30 Specialized SharedPreferences XML)  | |
|  | Mutex synchronization (rulesLock, statsLock), @Volatile caching,  | |
|  | UnifiedBlockRule + AlwaysOnShieldsConfig -> legacy engine sync    | |
|  +--------------+----------------------------------------------------+ |
|  +--------------v----------------------------------------------------+ |
|  | SecureKeyStore.kt (EncryptedSharedPreferences / AES256_GCM)       | |
|  | Isolated to Supabase sync secrets with fallback plain XML         | |
|  +-------------------------------------------------------------------+ |
+-----------------------------------+------------------------------------+
                                    |
+-----------------------------------v------------------------------------+
|                    AmniShieldAccessibilityService                      |
|         (Central Node Stream Orchestrator & Pipeline Host)             |
+-------+--------------+--------------+--------------+-------------------+
        |              |              |              |
+-------v------+ +-----v--------+ +---v----------+ +-v---------+ +---------v------------+
|AntiUninstall | | FocusMode    | |WebsiteBlock  | |AppBlocker | |Keyword & Reel Blocker|
|Detector      | | Blocker      | |  Detector    | | (P3)      | |Deferred Channel (P4) |
| (Priority 0) | | (Priority 1) | | (Priority 2) | |           | |(Off-thread Worker)   |
+--------------+ +--------------+ +--------------+ +-----------+ +----------------------+
```

---

## Cloud Policy Synchronization & PolicyPayload v2.1 Architecture

AmniShield provides optional multi-platform policy synchronization across Android, Web Admin Console, and Browser Extensions via Supabase REST and Realtime channels.

1. **PolicyPayload v2.1 Specification (`schema_version = 2`, `schema_minor = 1`, `payload_version = "2.1"`):**
   - Unified data model isolating `blocked_domains` from `blocked_keywords`, alongside `blocked_apps`, `named_block_lists`, `blocked_categories`, `schedules` (multi-blocker weekly/daily rules), `launch_limits`, `reel_blocker`, `focus_mode`, and v0.4.0 models (`unified_rules`, `always_on_shields`, `screen_time_limits`) with custom per-rule PIN hashes stripped on export.
   - Backwards-compatible parser and bidirectional conversion between legacy v1 flat schedules, v2.0 payloads, and v2.1 unified rules.
2. **Synchronization Strategies & Offline Fail-Closed Guarantees:**
   - **`MERGE`:** Unions local and remote domains, keywords, schedules, and unified rules without destructive overwrites; permits cached payload fallback offline.
   - **`FORCE_REPLACE`:** Authoritative remote replacement with mandatory user warning modal and automatic pre-sync recovery snapshot (`PreSyncRuleSnapshot` covering Master PIN, `UnifiedBlockRule`, `AlwaysOnShieldsConfig`, schedules, and limits). Fails closed offline without overwriting local rules from stale cache.
3. **Zero-Knowledge E2EE (`SyncCryptoEngine.kt`) & Transport Layer (`SupabaseRest.kt`):**
   - Client-side PBKDF2-HMAC-SHA256 (600,000 iterations) KEK derivation and AES-256-GCM DEK wrapping (`public.vault`) + record encryption (`public.sync_records`, wire format `v1:<iv_b64>:<ct_b64>` with AAD `<userId>:<recordKey>`). Cleartext uploads to `sync_records` are strictly forbidden.
   - Lightweight, zero-proprietary-SDK HTTP REST implementation with BuildConfig-driven Supabase/FCM endpoints, mutex-serialized JWT token refresh (`PolicySyncManager.resolveActiveSession`), atomic authenticated pairing RPCs (`create_pairing_session`, `claim_pairing_token`), and full server-side account erasure (`POST /functions/v1/delete-account`).
4. **Adaptive UI Integration, Modular Safeguards & Onboarding (`feat/cloud-sync-v2-rules`):**
   - Modular tonal Cloud Sync UI isolated in `CloudSyncProfileComponents.kt` and integrated into `ProfileScreen.kt` (inheriting `main`'s redesigned M3 tonal profile & backup safeguards) and `SettingsScreen.kt` (direct `Profile Mode & Cloud Sync` navigation row under Profile).
   - **Local / Private Mode UI Lockdown:** Explicit `Local / Private` (100% offline default) vs `Cloud Connected` mode switch in `ProfileScreen.kt` and clean minimalist Onboarding Step 4 (`OnboardingCloudAccountStep.kt` inside the 6-step `OnboardingScreen.kt` flow, summarized on Step 6). Whenever `isStandaloneMode()` is true, `Sync Hub` is collapsed/grayed out, `Personal cloud sync` switch is OFF/disabled, and `SettingsScreen` Pull/Push controls are disabled.
   - **Security & Account Safeguards (`AccountEmailLinkPolicy.kt`, `PremiumManager.kt`):**
     - Global Anti-Bypass Protection (`AccountEmailLinkPolicy.resolveGlobalSyncChallenges` + `RestoreBypassChallengeDialog`) guards remote Pull/Force-Apply, Merge, Push, Pre-Sync Snapshot Restore, Unlink, Cloud-to-Local downgrade, and Account Deletion.
     - Google Account linking enforces email-consistency against any existing signed-in/verified account email (`MainActivity.kt`, `ProfileScreen.kt`), rejecting mismatches with sign-out & recovery guidance.
     - Account Deletion warns users of permanent data loss and blocks deletion while `PremiumManager.hasActivePaidSubscription()` is true until the recurring subscription is cancelled first.
   - Live pairing flows via 6-digit PIN, local SVG QR codes, direct `https://app.amnishield.com` Sync Hub link (developer-gated under `FeatureGates.kt` + `profiles.is_developer_admin` per `FEATURE_GATES.md`), unified sign-out teardown (`PolicySyncManager.clearSessionOnSignOut`), and real-time cloud sync status badges in `AmniShieldAdaptiveApp.kt`.
   - **Target 3-Axis Governance & Decoupled Protection Plan:** See [`docs/ADMIN_CONSOLE_PLAN.md`](docs/ADMIN_CONSOLE_PLAN.md) for the approved Pass 1 & Pass 2 architecture (`GlobalBypassConfig`, `AppLockConfig`, `AntiUninstallConfig`, foreground-only Realtime + PlayStore FCM `SYNC_POLICY_PING`, and tamper-proof Portal Guard).

---

## Offline-First Architecture & 3-Mode Ecosystem (Milestone 0.4.0)

AmniShield implements an offline-first, privacy-by-default architecture offering complete functionality without any user account or cloud infrastructure.

1. **Operation Modes (`MODE_STANDALONE`, `MODE_PERSONAL_SYNC`, `MODE_CONSOLE_ENFORCED`):**
   - **`MODE_STANDALONE` (Default / Recommended):** 100% local operation. All website, keyword, app, schedule, and reel blocking runs on-device. Zero network requests, zero telemetry, and background sync workers are deactivated (`SyncWorker.cancel(context)`). Offline ECDSA NIST P-256 license validation operates fully air-gapped.
   - **`MODE_PERSONAL_SYNC`:** Optional multi-device synchronization via Supabase REST/Realtime for user accounts and paired devices.
   - **`MODE_CONSOLE_ENFORCED`:** Managed organizational or parental supervision with policy enforcement locks.

2. **Complete Network Gate in Standalone Mode:**
   - **`PolicySyncManager.syncNow()`:** Aborts immediately with zero network requests if `savedPrefs.isStandaloneMode()`.
   - **`PlaystoreSyncProvider`:** Short-circuits `refresh()` and `pushNow()` when standalone mode is active.
   - **`SyncWorker`:** Evaluates standalone status on each invocation, immediately unregisters itself via `WorkManager.cancelUniqueWork("amnishield_sync")`, and prevents rescheduling.
   - **`RealtimeClient`:** Thread-safe registry tracking all active WebSocket connections with `RealtimeClient.disconnectAll()` immediately terminating any active sessions when transitioning to standalone mode.

3. **Air-Gapped Policy Transfer & Schema Parity (Upcoming):**
   - Offline export and import of `PolicyPayload v2` JSON files for secure, cross-platform rule migration across Android, Browser Extension, and Windows without cloud dependencies.

---

## Blocker Pipeline & Chain of Responsibility

The `AmniShieldAccessibilityService` orchestrates accessibility window inspection through explicit priority-ordered interceptors:

| Priority | Component | Target Surface / Vectors | Action Dispatched | Execution Model |
| :--- | :--- | :--- | :--- | :--- |
| **0 (Highest)** | `AntiUninstallDetector` | Play Store, OEM Security Centers, Device Admin, App Info | `GLOBAL_ACTION_HOME`, `AntiUninstallPasswordActivity` | Synchronous (Main Binder) |
| **1** | `FocusModeBlocker` | Active Focus Sessions & Whitelist Enforcements | Full-screen Focus Space (`AmniSpaceActivity`), `pressHome()`, or `WarningActivity` | Synchronous (Main Binder) |
| **2** | `WebsiteBlockerDetector` | Chrome, Samsung Internet, Firefox, Brave (15+ browsers) & Social Apps | Mindful Breathing (`AmniSpaceActivity`), `pressHome()`, or `WarningActivity` redirect | Synchronous (Cached blocklists + `DomainBlocklistEngine` 64-bit FNV-1a sorted hash matcher over gzipped `assets/blocklists/adult_domains.gz` / `assets/blocklists/gambling_domains.gz` assets, no disk I/O) |
| **3** | `AppBlocker` | Blocked Applications, Launch Limits, Daily Usage Limits | Mindful Breathing (`AmniSpaceActivity`), `pressHome()`, or `WarningActivity` overlay | Synchronous (O(1) cached schedule checks, async UsageStats refresh on `Dispatchers.IO`) |
| **4** | `KeywordBlocker` & `ReelBlocker` | Search bars, query inputs, and Short-form Video feeds (YouTube, IG, FB, TikTok) | Text erasure, scroll limit counter (`LIMIT_BY_COUNT` or 24/7 block), feed suppression | Deferred Coroutine Worker (`Channel.CONFLATED` on `Dispatchers.Default`) |

---

## Unified Blocks Manager & Always-On Shields Architecture

1. **Always-On Shields (`AlwaysOnShieldsConfig.kt`)**:
   - Unified configuration for **Short Video & Reels Guard** (`ReelsGuardConfig`), **Permanent Website Guard** (`WebsiteGuardConfig`), and **Keyword & Search Filter** (`KeywordGuardConfig`).
   - Supports asymmetric lock-mode friction (`ShieldLockConfig`): weakening an active lock (reducing `strengthRank`, switching to `NONE`, disabling a shield, or shortening `PAUSE_DELAY` duration) requires completing the current lock challenge first. Pro expiry never blocks unlocking or downgrading an active Pro lock.
   - `onRefreshAlwaysOnShields()` reloads configuration on `Dispatchers.IO` before updating `@Volatile` accessibility snapshots.
2. **Unified Block Cards (`UnifiedBlockRule.kt`)**:
   - Combines App Blocking, Daily/Hourly Launch Limits (`LimitPeriod`), Weekly Schedules (`WeeklyScheduleTrigger`), and Focus Mode presets into a single rule model.
   - Domain normalization (`WebsiteGuardConfig.normalizeDomainInput`) and keyword filtering remain strictly isolated across storage, UI validation, and runtime enforcement.
   - Saved `UnifiedBlockRule` lists are synchronized into legacy engine prefs, `@Volatile` accessibility caches, and `AmniShieldRuleDatabase` (`syncUnifiedBlockRules`).
3. **Unified UI & Compose Sub-Screen Flows (v0.5):**
   - `BlocksManagerAdaptiveScreen.kt` (within `NavigationSuiteScaffold`) and `BlocksManagerFragment.kt` (via `FragmentDestination.BlocksManager`) host `UnifiedBlocksDashboardScreen`, `CreateOrEditBlockScreen`, and `SelectTargetsScreen`.
   - `WeeklyUsageReportScreen` lives under `Insights` (`AppRoutes.WEEKLY_REPORT` via `StatsAdaptiveScreen.kt`) backed by real session/interception data in `WeeklyUsageReportCalculator.kt`.
   - `FocusHabitAdvisor.kt` runs 100% on-device inside `StatsAdaptiveScreen.kt` (respecting `isSmartRecommendationsEnabled()`) to surface 1-tap `UnifiedBlockRule` cards (`"FOCUS ADVISOR"` in `StatsScreen.kt`).
   - `CreateOrEditBlockScreen` preserves draft state across configuration changes via Gson-backed `rememberSaveable`, validates non-empty targets and blank QR/barcode payloads, and enforces `AuthType.RULE_PIN` / Global PIN without double-prompting.
   - Former micro-config screens (`AppBlockerConfigScreen`, `ReelBlockerConfigScreen`, `WebsiteBlockerConfigScreen`, `KeywordBlockerConfigScreen`, `UsageTrackerConfigScreen`) and `AdvancedScreen` have been retired; their live controls are consolidated inside `AlwaysOnShieldsComponents.kt` and `SettingsScreen.kt` (`SECURITY & ANTI-BYPASS`). Only `FocusModeConfigScreen.kt` remains as a dedicated config screen.
4. **Tracker Disk I/O Throttling & Service Survivability (v0.5):**
   - `BrowserSessionTracker.kt` buffers website engagement in memory (`FLUSH_THRESHOLD_MS = 15_000L`) and flushes on `Dispatchers.IO` on threshold, domain change, browser exit, screen off, and `stop()`.
   - `ReelsSessionTracker.kt` buffers watch seconds in memory (`WATCH_FLUSH_THRESHOLD_SECONDS = 10L`) while keeping 1-second in-memory overlay updates, flushing on threshold, package switch, `resetCurrentSession()`, screen off, and `stop()`.
   - `AccessibilityWatchdogWorker.kt` runs a 15-minute `PeriodicWorkRequest` (scheduled in `MainActivity.kt`) verifying `AppPreferences`/`isFirstLaunchComplete` and Accessibility status, posting a high-priority Settings shortcut on `CHANNEL_ID_SECURITY_ALERTS` with a 6-hour cooldown.

### Security, Cooldown Isolation & Anti-Uninstall Flow
- **Isolated Cooldowns (`SavedPreferencesLoader.kt`):** Three strictly separate duration keys and request timestamps with a hard 2-minute minimum (default 5 minutes):
  - Global Anti-Bypass PIN (`SettingsScreen.kt`): `pin_reset_cooldown_mins` / `pin_reset_requested_timestamp` (`PIN Reset Cooldown`).
  - Anti-Uninstall Timed Mode (`ChooseModeFragment.kt`, `SetupTimedModeFragment.kt`): `emergency_access_cooldown_mins` / `emergency_override_requested_timestamp` (`Emergency Access Cooldown`).
  - Anti-Uninstall Password Mode (`ChooseModeFragment.kt`, `AntiUninstallPasswordActivity.kt`): `anti_uninstall_password_reset_cooldown_mins` / `anti_uninstall_password_reset_requested_timestamp` (`Password Reset Cooldown`, shown inside the Password Protection card).
- **Settings Security & Anti-Bypass Card (`SettingsScreen.kt`, `PinPromptDialog.kt`):**
  - `PIN Reset Cooldown` always calls `runWithGlobalBypassProtection(...)` (ignoring the 5-minute Settings session and active whenever a Global PIN is configured, even if Settings Lock is off). Lowering is blocked during an active countdown in both UI and handler.
  - `Reset Global PIN` routes by state: ready -> `NEW_PIN_SETUP`, pending -> live dismissible countdown (`Continue in Background` + warning-confirmed `Cancel Reset Request`), idle -> `ResetPinChooserDialog` (*Start Forgotten PIN Reset* vs *I know my PIN — Change PIN*). `AmniShieldAdaptiveApp.kt` triggers `NotificationHelper.showPinResetReadyNotification()` (`NOTIFICATION_ID_PIN_RESET_READY = 6002`) when a countdown completes.
  - `Require PIN for Settings & Protection` toggle (renamed from *Lock Settings & Anti-Uninstall*) gates disabling behind `runWithGlobalBypassProtection(...)`.
  - **App Lock** uses a compact collapsed `Unlock Method` dropdown (`Device Lock` / `App PIN` / `Global PIN`). `Global PIN` is dynamically excluded when Global Anti-Bypass PIN is disabled (falling back to `Device Lock`). Turning off App Lock or switching modes requires `runWithGlobalBypassProtection(...)` when Settings Lock is active.
- **Anti-Uninstall Isolation (`ChooseModeFragment.kt`, `SetupPasswordModeFragment.kt`, `SetupTimedModeFragment.kt`, `AntiUninstallCooldownDialog.kt`, `AntiUninstallPasswordActivity.kt`):**
  - Mode selection and `Next` stay visible while active; tapping `Next` requires the current Anti-Uninstall password (Password Mode) or offers Emergency Access (Timed Mode) — never the Global PIN.
  - Direct/unverified overwrites in `SetupPasswordModeFragment` and `SetupTimedModeFragment` are blocked by `isOverwriteBlocked()` unless verified via `ARG_VERIFIED_MODE_CHANGE` or an active Emergency Window.
  - `verifyPinIfNeeded()` requires `isPinSecurityEnabled() && isBypassPinLockEnabled()` and sets `allowForgotPin = false`.
  - All Anti-Uninstall cooldown pickers use the single-window Material 3 `AntiUninstallCooldownDialog` (avoiding nested Compose `AlertDialog` inside framework `Dialog` focus/back deadlocks on Android 15–17).
  - `AntiUninstallPasswordActivity.onRecoveryReady()` clears the matching reset/override request timestamp so returning to `ChooseModeFragment` does not re-activate an expired emergency window.
- **`JourneyAndFoundersScreen.kt`:** Offline by default (`Refresh` fetches `public.founding_supporters` on tap). The unguarded 5-tap developer unlock toggle on `JourneyHeroCard` has been removed.

---

## Diagnostic & Crash Logging Architecture (CrashLogger)

AmniShield maintains a strict **zero-external-telemetry** logging policy.

1. **Uncaught Exception Handling:** `CrashLogger.install(this)` registers a global `Thread.UncaughtExceptionHandler` during application initialization.
2. **Rolling File Cache:**
   - Logs are stored in `context.filesDir/logs/app_logs.txt`.
   - Rotates automatically across 5 files (`app_logs.txt` + 4 backups) with a 500 KB per-file ceiling (~2 MB total max footprint).
3. **PII Sanitization Pipeline:**
   All logs undergo automated regex redaction before touching disk:
   - Passwords, master PINs, encryption salts -> `[REDACTED]`
   - Supabase tokens, JWTs, Bearer headers -> `[REDACTED_TOKEN]` / `[REDACTED_JWT]`
   - Email addresses -> `[REDACTED_EMAIL]`
4. **Diagnostic Screen & Sharesheet Export:**
   Users can view, filter, search, copy, or export logs via Android `FileProvider` (`DiagnosticsScreen`).

---

## Invariants & Guardrails for AI & Human Maintainers

> [!IMPORTANT]
> **Node Lifecycle Invariant:** `AmniShieldAccessibilityService` exclusively owns the lifecycle of `rootNode` (recycled once in the `finally` block of `onAccessibilityEvent`). Interceptors and sub-detectors must **never** call `rootNode.recycle()`. Interceptors must only recycle child nodes they generate during internal stack traversals inside `try ... finally`.

> [!TIP]
> **Strict Short-Circuiting:** When a higher-priority interceptor (such as Anti-Uninstall) triggers an action, return immediately to stop processing downstream content blockers.

> [!NOTE]
> **Persistence & Sync Architecture:** Local persistence is driven by `SavedPreferencesLoader.kt` (30 SharedPreferences XML files with `rulesLock`/`statsLock` mutexes and `@Volatile` schedule cache), relational SQLite projection via `AmniShieldRuleDatabase` (including `syncUnifiedBlockRules`), `AmniShieldDataStore` for feature flags/onboarding consent/theme, and `SecureKeyStore.kt` (`EncryptedSharedPreferences`) strictly for sync secrets and E2EE DEK storage.

> [!NOTE]
> **Cloud Sync, Pairing RPCs & Zero-Knowledge E2EE (`PolicyPayload v2.1`):**
> Bidirectional sync enforces a strict 5-device quota per account (`MAX_PAIRED_DEVICES = 5`) via atomic `SECURITY DEFINER` pairing RPCs (`create_pairing_session`, `claim_pairing_token`). `PolicyPayload v2.1` projects `UnifiedBlockRule`, `AlwaysOnShieldsConfig`, `ScreenTimeLimitRule`, schedules, blocked domains, blocked keywords, and salted Master PIN hashes (`masterPinEnabled`, `masterPinHash`), encrypted client-side with AES-256-GCM using a PBKDF2-HMAC-SHA256 (600,000 iterations) wrapped DEK stored in `public.vault`.

> [!IMPORTANT]
> **Mandatory Pre-Refactor Baseline & Dead-Code Audit (Universal Phase-0 Rule):** Before starting any UI refactor, architectural migration, or feature redesign, ALWAYS audit the repository baseline first for unreferenced Kotlin files, orphaned XML layouts/menus, unused flags/toggles, dead navigation routes, and duplicated settings/surfaces. Purge verified dead code and run multi-flavor build + unit test verification before writing new architectural code.

> [!IMPORTANT]
> **No-Workarounds & Context-First Escalation Rule:** Never silence, bypass, or work around unresolved bugs by commenting out broken code, introducing fake fallback data, or applying fragile hacks. When an issue cannot be fixed cleanly, requirements are ambiguous, or a fix requires a large architectural change across the app, stop immediately, gather full codebase context, clearly mark/document the blocker and its impact, and ask the user before proceeding.

> [!IMPORTANT]
> **Clean-Room Reimplementation Rule (Logic Only, Never Verbatim Copy):** It is acceptable to study existing open-source apps or documentation to understand architectural patterns, functional requirements, and problem-solving ideas. However, **never** copy verbatim source code, CSS, comments, UI copy, font binaries, or upstream brand/identifier names into Amni codebases. Always design and implement logic independently in Amni's own structure and vocabulary — and whenever an external dependency, fork, or model weight *is* intentionally retained, preserve its license and credit it explicitly in `LICENSE` / `NOTICE` / `THIRD_PARTY_NOTICES.md`.

> [!NOTE]
> **Single Compose Presentation & Widget Trampoline:** Primary UI presentation runs on the pure-Compose 4-tab shell (`Insights`, `Shield`, `Focus`, `Settings`) hosted in `MainActivity.kt` via `AmniShieldAdaptiveApp.kt` (`mountAdaptiveComposeShell()`), with no global top app bar or navigation drawer (`TopAppBar` only on pushed child screens). `FragmentActivity.kt` remains only as a thin trampoline for remaining Fragment targets (`AllAppsUsage`, `BlocksManager`, `Welcome`, `AntiUninstall`, etc.) via the `FragmentDestination.kt` contract. `GuardianContract` & `GuardianContentProvider` expose read-only IPC gated by `com.alhaq.deenshield.permission.GUARDIAN_IPC`.

> [!CAUTION]
> **Main Binder Thread & Broadcast Safety:** Reflection-based Gson deserialization, UsageStats queries, and disk writes must never run synchronously on the Main Binder Thread during `onAccessibilityEvent`. All dynamic broadcast receivers use `ContextCompat.RECEIVER_NOT_EXPORTED`, and internal refresh intents scope the package via `intent.setPackage(context.packageName)`.

> [!IMPORTANT]
> **Strict Universal Zero-Emoji Policy:** Do not use UTF-8 emojis anywhere in code, UI layouts, strings, comments, logs, or documentation. Use plain-text tags (`[INFO]`, `[OK]`, `[FAIL]`, `[WARNING]`, `[ERROR]`) instead.

> [!NOTE]
> **Multi-Flavor Build Configuration:** Always build with flavor-qualified Gradle tasks across the two distribution flavors:
>
> - `playstoreDebug`: Google Play Store distribution (Google Play Services, Play Billing, FCM)
> - `fdroidDebug`: Pure open-source FOSS clean room (zero proprietary GMS/Firebase/Play Billing SDKs) with offline ECDSA license validation; also distributed as the GitHub Releases FOSS APK

> [!NOTE]
> **Release Stage Badges & Local Preview Toggle:** Feature maturity (`STABLE`, `BETA`, `PREVIEW`) is centralized in `utils/FeatureGates.kt` (`ReleaseStage`), rendered via `ui/components/ReleaseStageBadges.kt` (`BetaBadge`, `PreviewBadge`) and `res/drawable/bg_beta_badge.xml` for legacy XML. `SavedPreferencesLoader.isPreviewFeaturesEnabled()` (default `false`) is a strictly local switch gated by `PremiumManager.isPremium()` to enable bundled Pre-Beta features without online registration or auto-update opt-ins.

