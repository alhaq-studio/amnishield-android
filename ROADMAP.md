# AmniShield Roadmap & Technical Milestone Tracker

Last updated: December 2026

---

## Strategic Architectural Decisions (October 2026)

- **Unified AmniShield Architecture & Direct Stripe Gateway:**
  - **Decision:** Deprecated third-party merchant billing layers in favour of **Stripe Direct** (Checkout + Subscriptions) for non-Google builds (`fdroid`, Windows Desktop, Web Portal) paired with offline ECDSA NIST P-256 license verification. Google Play builds utilise Google Play `BillingClient`.
  - **Single Unified Console:** Eliminated legacy dual-mode concepts ("Guardian Console vs Personal Console"). All policy enforcement and cross-device synchronisation are driven through the unified AmniShield Console architecture.
  - **Privacy-First Local Diagnostic Logging:** Built a 100% on-device, zero-telemetry diagnostic engine (`CrashLogger`) with automated PII sanitisation and in-app Material 3 Log Viewer with native Android Sharesheet export.

---

## Technical Roadmap

### Completed Milestones (Current Baseline - v0.5 / Code 148)

- [x] **Continuous Cross-App & Cross-Session Reels Engine:** Daily accumulation across app launches and multiple shortform platforms (YouTube Shorts, Instagram Reels, TikTok, Facebook Reels, ReVanced, MyInsta, Lite editions) with midnight cache invalidation.
- [x] **Resilient Fallback Node Comparator:** Dynamic view-tree traversal (depth up to 8) extracting title, creator, and audio elements to detect reel progression when native platform resource IDs change.
- [x] **ViewPager2 Swipe Interception:** Integrated `AccessibilityEvent.TYPE_VIEW_SELECTED` for instantaneous vertical swipe progression detection.
- [x] **Synchronous Floating Pill Overlay:** Main-thread `runOnMain` view inflation and real-time counter binding with hour-formatted duration (`hh:mm:ss`).
- [x] **Browser Website Engagement Tracker (`BrowserSessionTracker`):** 2-second background active window domain engagement tracking with screen power-saving lifecycle handling.
- [x] **Pre-Registration Founder Pass & Entitlements:** Google Play Billing pre-registration entitlement check, 90-day security suite grant, and Founding Supporters Wall.
- [x] **Hardware Monotonic Clock Verification:** Defence against local system time manipulation for licence and pass verification.
- [x] **Interceptor-Based `AccessibilityService` Modularization:** Decoupled chain of responsibility pipeline (AntiUninstall, AppBlocker, FocusMode, WebsiteBlocker, KeywordBlocker, ReelsBlocker) with strict node lifecycle and short-circuiting invariants.
- [x] **On-Device ECDSA NIST P-256 Cryptographic License Validation:** Fully offline cryptographic license verification for F-Droid and sideloaded builds.
- [x] **Diagnostics & In-App Crash Log Viewer:** Material 3 diagnostic log console with PII redaction, search, category filtering, copy-to-clipboard, and native Android Sharesheet (`FileProvider`) export.
- [x] **Hardened Anti-Uninstall & Tamper Defence:** Multi-vector interception covering Google Play Store uninstallation, OEM Security Centres, Device Administrator deactivation, and settings tampering with hardened Home exit routing.
- [x] **Home Screen Widgets Suite:** Glanceable Material 3 widgets for Daily Screen Time, Reels Scroll Counter, Quick Focus Sessions, and Mindful Breathing.

---

### Active / Upcoming Milestones (v0.5.x / v1.0)

- [ ] **Multi-Platform Cloud Policy Sync [Under Development - Premium Feature]:**
  - Planned end-to-end encrypted rule and policy synchronisation across Android, Windows, and Web Console for AmniShield Premium.
  - **Phase 1: Backend Infrastructure & Cryptographic Pairing Handshake (Milestone V1.1)**
    - Production PostgreSQL database schema provisioning for `devices`, `sync_records`, and audit ledger in Supabase.
    - Hardened Row Level Security (RLS) enforcement ensuring all policy access is strictly isolated by authenticated user ID (`auth.uid() = owner_id`).
    - Ephemeral 6-digit PIN and ZXing camera QR pairing protocol with zero-knowledge AES-256-GCM client-side key derivation.
  - **Phase 2: Bidirectional Delta Synchronisation & WorkManager Engine (Milestone V1.2)**
    - Monotonic hardware clock and vector timestamp conflict resolution (additive union for domain/keyword blocklists; last-write-wins for scheduled focus intervals).
    - Android WorkManager periodic background sync with exponential backoff and network unmetered constraints.
    - Offline-first cache: local Room DB / EncryptedSharedPreferences with rollback protection and audit journal.
  - **Phase 3: Unified Web Console & Fleet Policy Enforcement (Milestone V1.3)**
    - Production deployment of `app.amnishield.com` Web Console for centralized multi-device fleet oversight.
    - Role-based separation: Personal Mode (self-management) vs Guardian Mode (parental/enterprise non-bypassable policy enforcement).
    - Remote device heartbeat, status monitoring, rule propagation, and instantaneous remote unpair.
  - **Phase 4: Cross-Platform Desktop & Extensions (Milestone V1.5 - V2.0)**
    - Windows elevated background service managing UAC-free network `hosts` resolution and desktop process monitoring.
    - Browser extension policy synchronisation across Chromium and Firefox engines.
- [ ] **Ephemeral 6-Digit PIN & In-App ZXing Camera QR Pairing [Under Development - Premium Feature]:**
  - Secure, frictionless cross-device pairing between mobile devices and the Web Console.
- [ ] **Unified AmniShield Console [Under Development - Premium Feature]:**
  - Web management console for multi-device focus rules and schedules.
- [ ] **Decoupled Console Policy vs. Personal Sync [Under Development - Premium Feature]:**
  - Separate tiers for parental/enterprise console lockdown and personal cross-device sync.
- [ ] **Advanced Bulk List Import & Export (CSV/TXT) [In Active Development - V1.1]:**
  - Structured CSV/TXT import and export engine for custom Keyword and Website blocklists.
#### Milestone 0.3.2: Accessibility Engine Hardening & Binder Safety
- [x] **In-Memory Schedule Caching & Broadcast Alignment:** Eliminate reflection-based `Gson().fromJson()` deserialization on the Main Binder Thread during `onAccessibilityEvent` in `AmniShieldAccessibilityService.kt` and `SavedPreferencesLoader.kt`, and dispatch `INTENT_ACTION_REFRESH_WEBSITE_BLOCKER` / unified schedule refresh via `ServiceBroadcastManager.kt`.
- [x] **Deferred Pipeline Temporal Window Guard:** Enforce strict package-identity verification (`rootPackage.equals(packageName, ignoreCase = true)`) and `SystemExclusionManager.isExempt(...)` in `AmniShieldAccessibilityService.processDeferredChecks()` to prevent false-positive interceptions when users rapidly switch windows.
- [x] **Polling Decoupling & Background Disk I/O:** Eliminate continuous `rootInActiveWindow` queries on 1-second and 2-second Handler timers in `ReelsSessionTracker.kt` and `BrowserSessionTracker.kt`, transitioning to event-driven surface tracking and offloading usage persistence writes to `Dispatchers.IO`.
- [x] **Node Traversal Exception Safety:** Implement robust `try ... finally` blocks and null-safe child node recycling across `AntiUninstallDetector.kt` and `ReelDetectionEngine.kt`.
- [x] **Manifest Security Hardening:** Previously set `android:exported="false"` on `LauncherActivity` (subsequently deleted in v0.5 Phase 0 cleanup).

#### Milestone 0.3.3: Store Compliance & Layout Resilience
- [x] **Prominent Disclosure Overhaul:** Implement a `ScrollView` content container with a sticky bottom action bar, `wrap_content` (`minHeight="48dp"`) button sizing in `dialog_accessibility_disclosure.xml`, and `.setCancelable(false)` in `AccessibilityDisclosureDialog.kt` to guarantee compliance in landscape orientation and 200% font scaling.
- [x] **Persistent Affirmative Consent:** Persist the accessibility disclosure acceptance flag and timestamp (`setAccessibilityDisclosureAccepted`) in `SavedPreferencesLoader.kt` to guarantee auditability.
- [x] **Mandatory Accessibility Onboarding Gate:** Close the onboarding bypass loophole in `PermissionsScreen.kt` (line 115) so `canProceed` strictly requires `isAccessibilityGranted`.
- [x] **Screen Rotation State Preservation:** Add `rememberSaveable` state handling in `AmniSpaceActivity.kt` and `AmniSpaceBreathingCircle.kt`, implement `onSaveInstanceState` timer preservation in `WarningActivity.kt`, and dynamically adapt window insets and orientation offsets in `UsageStatOverlayManager.kt`.

#### Milestone 0.3.4: Dual-Host Cleanup & Navigation Decoupling
- [x] **Type-Safe Intent Routing:** Implement a sealed route contract (`FragmentDestination.kt`) between `MainActivity.kt` and `FragmentActivity.kt`, replacing loosely-typed string extras (`feature_type`, `fragment`), plus defense-in-depth hardening in `ApiPermissionActivity.kt`, `BootAndAlarmReceiver.kt`, and `AndroidManifest.xml`.
- [x] **SharedPreferences Synchronisation Lock:** Implement static companion mutex synchronisation locks (`rulesLock`, `statsLock`) in `SavedPreferencesLoader.kt` to prevent concurrent multi-threaded read/write file races across instances.
- [x] **Automated Multi-Flavor Matrix Testing:** CI GitHub Actions (`main-pipeline.yml`) executes parallel matrix builds and unit tests across `playstore` and `fdroid` (`universal` flavor retired in v0.5).

#### Milestone 0.3.5: Pure Compose & Storage Architecture Epic (Prep for V1.0)
- [x] **Room & DataStore Migration Epic:** Relational SQLite persistence engine (`AmniShieldRuleDatabase`, `AppBlockRule`, `ScreenTimeLimitRule`, `AmniShieldDatabaseMigrations`) and reactive Preferences DataStore (`AmniShieldDataStore`) integrated with `SavedPreferencesLoader.kt` for seamless migration and zero Main Binder thread latency.
- [x] **Pure-Compose Navigation Epic:** Reconnected and verified `AmniShieldAdaptiveApp.kt` using modern Compose Navigation, adaptive multi-pane scaffolds (`BlocksManagerAdaptiveScreen`, `StatsAdaptiveScreen`), type-safe sub-destinations (`AppDestinations.kt`), and dynamic mounting in `MainActivity.kt` (`mountAdaptiveComposeShell()`).

#### Milestone 0.3.6: Ecosystem Cloud Sync & Multi-Platform Policy Payload v2 Architecture
- [x] **Policy Payload v2 Engine:** Full implementation and migration in `PolicySyncManager.kt` handling structured `websites`, `keywords`, `apps`, `schedules`, and `settings` with conflict resolution and cryptographic verification.
- [x] **Supabase REST & Realtime Integration:** Zero-dependency, lightweight REST client (`SupabaseRest.kt`) supporting user auth token lifecycle, device heartbeat, policy pulling/pushing, and pairing flows.
- [x] **Adaptive UI & Profile Alignment:** Account authentication, pairing modal, and manual/auto sync toggles in `ProfileScreen.kt`, `SettingsScreen.kt`, and `AmniShieldAdaptiveApp.kt` with live status indicators and zero telemetry compliance.
- [x] **Comprehensive Sync Unit Testing:** Added rigorous suite (`PolicySyncManagerTest.kt`) verifying schema migration, payload transformation, schedule conversion, and null-safe deserialization.

#### Milestone 0.4.0: Offline-First Architecture & Zero-Account Ecosystem
- [x] **First-Class Onboarding Choice:** Single Compose onboarding flow (`OnboardingScreen.kt` / `OnboardingCloudAccountStep.kt`, plus `SetupModeScreen.kt`) offering immediate user choice between Complete Offline Standalone Mode (No Account Required) and Ecosystem Cloud Sync/Console Pairing with `MODE_STANDALONE` wiring.
- [x] **Complete `MODE_STANDALONE` Network Gate:** Absolute network gate across `SyncWorker`, `PolicySyncManager.syncNow()`, `PlaystoreSyncProvider`, and `RealtimeClient.disconnectAll()` guaranteeing zero outbound network connections or background polling while keeping offline ECDSA `LicenseValidator` 100% functional.
- [ ] **Air-Gapped Policy Transfer:** Offline `PolicyPayload v2` JSON file export and import between Android, Browser Extension, and Windows Desktop with schema validation and pre-sync rollback snapshots.
- [ ] **F-Droid & Zero-Connection Flavor Hardening:** Strict compile-time and runtime isolation ensuring zero telemetry and zero network calls for offline and F-Droid distributions.

#### Milestone 0.5 (Shipped — v0.5 / Code 148): Single Compose Shell, Consolidation & Focus Advisor
- [x] **Phases 0–2 (Purge, Shell & Consolidation):** Removed `universal` flavor, dead XML/Fragments/Adapters, and 5 micro-config screens; promoted 4-tab pure-Compose shell (`Insights`, `Shield`, `Focus`, `Settings`) with no global top app bar/drawer; retired `AdvancedScreen` into `SettingsScreen` (`SECURITY & ANTI-BYPASS`); closed external account-deletion bypass; added `WeeklyUsageReportCalculator` under `Insights`.
- [x] **Phase 3 (Typography, State, Onboarding & Brand Policy):** Added real `inter_bold.ttf` weights, zeroed demo defaults in `AmniShieldState.kt`, flattened redundant card `BorderStroke` outlines, enforced required Accessibility permission on Onboarding Step 5, and added `BRANDING.md`.
- [x] **Phase 4 (Tracker Throttling & Watchdog):** Buffered `BrowserSessionTracker` (`15_000L` ms) and `ReelsSessionTracker` (`10L` s) disk writes; added 15-minute `AccessibilityWatchdogWorker` with 6-hour cooldown.
- [x] **Phase 5 (On-Device Focus Advisor):** Added `FocusHabitAdvisor.kt` surfacing 1-tap `UnifiedBlockRule` cards under `FOCUS ADVISOR` in `Insights`.
- [x] **Cloudflare App Links Fix:** Added path-scoped Cloudflare Zero Trust Access Bypass rule for `app.amnishield.com/.well-known/assetlinks.json`.

#### Milestone 0.5.x / V1.0: 3-Axis Sync Governance, Decoupled Protection Engine & Portal Guard [HELP WANTED - PASS 1 & DEVELOPER GATED]
See canonical specification ([docs/ADMIN_CONSOLE_PLAN.md](docs/ADMIN_CONSOLE_PLAN.md)), active gate ledger ([docs/FEATURE_GATES.md](docs/FEATURE_GATES.md)), and [`.github/ISSUE_DRAFTS/help-wanted-3-axis-governance-android.md`](.github/ISSUE_DRAFTS/help-wanted-3-axis-governance-android.md):
- [x] **Developer-Only Admin Portal Gate (Path B):** Added `FeatureGates.kt` (`ADMIN_PORTAL_PUBLIC_ENABLED = false`, `CLOUD_RULE_SYNC_ENABLED = true`) and Supabase migration `20261214120000_developer_admin_portal_gate.sql` (`profiles.is_developer_admin` + supervision trigger).
- [ ] **3-Axis Governance & Personal Cloud Sync Removal (Pass 1):** Explicit separation of Axis 1 (`Local / Private` vs `Cloud Sync Only` vs one-way `Managed by Admin Portal`), Axis 2 (`Unified Sync`, `Managed Profile`, `Per-Device`), and Axis 3 (Portal Guard Authority); cleanly migrate `MODE_PERSONAL_SYNC` to `Cloud Connected` (`Portal Guard OFF`), prompt Merge vs Replace on first link, and add 3-5s debounced scope-preserving auto-push.
- [ ] **Decoupled Protection Engine (`GlobalBypassConfig`, `AppLockConfig`, `AntiUninstallConfig`):** Fix `PauseOptionType.DELAY` leak into `AccountEmailLinkPolicy.resolveGlobalSyncChallenges` / `RestoreBypassProtectionResolver`, migrate legacy plaintext `app_lock_custom_pin` to PBKDF2 `v3`, and close dual-host gate gaps in `AmniShieldAdaptiveApp.kt`.
- [ ] **Hybrid Foreground Realtime + PlayStore FCM Wake-Up:** Keep `RealtimeClient` scoped to `id=eq.<deviceId>` in foreground only, pair with PlayStore-only FCM `SYNC_POLICY_PING` wake-ups and 1-tap **"Check Portal Status"** REST pull on Portal-Guarded lock screens.
- [ ] **Dynamic Managed-Device UI Adaptation (Supervised Mode):** Automatically hide/lock self-management sync, mode-selector, vault-passphrase, local unlink, backup-import, and sign-out controls across `ProfileScreen`, `CloudSyncProfileComponents`, `SettingsScreen`, `UnifiedBlocksDashboardScreen`, `FocusScreen`, and `StatsAdaptiveScreen` via reactive `AmniShieldState` flags as soon as `is_portal_supervised == true` — **and enforce the same guards in the underlying mutation callbacks** (not UI-only hiding). *Audit note (Dec 2026): Currently only `isLocalPrivateMode` (offline) hides Cloud Sync controls; `SettingsScreen`, `UnifiedBlocksDashboardScreen`, `FocusScreen`, and `StatsAdaptiveScreen` have zero supervision-state checks. `isConsoleManaged` updates the subtitle, `operationModeLabel`, `isPairedWithConsole`, and a warning label inside `PushLocalRulesTargetDialog` (though `executePushWithTarget` does not currently invoke `runWithGlobalAntiBypass`).*
- [ ] **Passphrase-Less QR / 6-Digit PIN DEK Handoff (Zero-Knowledge Preserved):** Extend `create_pairing_session` / `claim_pairing_token` with an authenticated ephemeral ECDH key exchange (X25519/P-256 + HKDF-SHA256 + AES-256-GCM) so a newly paired secondary/child device receives the wrapped 32-byte DEK directly from an already-unlocked device without typing the Sync Vault Passphrase. QR flows embed the initiator's public-key fingerprint; 6-digit PIN flows require Short Authentication String (SAS) confirmation on both devices to prevent relay MITM. Retains the Sync Vault Passphrase as the all-devices-lost fallback (recovery-code schema not yet designed). *Audit note (Dec 2026): Pairing RPCs bind device identity and enforce a 5-device cap today, but do not transfer the DEK — and `create_pairing_session` currently hardcodes `is_managed = (v_platform <> 'extension')`, which must be changed to default `false` in Pass 2.*
- [ ] **Hybrid Username + Optional Email Recovery Model:** Keep real email as the primary Supabase Auth credential for online password reset and verification, add a unique `username` profile handle with rate-limited `username -> email` lookup RPC for sign-in, label email as optional (recommended for password recovery), and generate a one-time local recovery key for users who skip email.
- [ ] **Passkey / WebAuthn Authentication (Optional Cloud Mode):** Add optional device-bound passkey sign-in for Cloud Connected accounts to replace passwords with biometric/hardware verification.
- [ ] **In-App Guided Feedback Composer Sheet:** Build a dedicated Compose feedback wizard (category, feature stage, reproduction steps, optional screenshot redaction) that feeds local `ErrorReportManager` exports and pre-filled GitHub issue URLs.
- [ ] **Legacy Anti-Uninstall & Anti-Bypass XML -> Compose Migration:** Migrate remaining XML screens and dialogs (`fragment_chose_anti_uninstall_mode.xml`, `dialog_remove_anti_uninstall.xml`, and related legacy fragments) into pure Jetpack Compose aligned with Amni Emerald tokens.
- [ ] **Per-Feature Preview (Pre-Beta) Registry & Graduation Dashboard:** Add individual local switches inside `Settings -> Advanced` as specific Pre-Beta experiments are introduced, keeping `PremiumManager.isPremium()` gating and strictly local-only behaviour.
- [ ] **Cross-Platform Beta / Preview Parity:** Align `BETA` / `PREVIEW` badges, local preview switches, and feedback templates across `AmniShield-Desktop`, `AmniShield-Extension`, and `AmniShield-site`.
- [ ] **Ecosystem-Wide Beta/Preview Rollout & Claims Audit (Canonical Plan: `amni-ecosystem/ROADMAP.md` Section 6):** Roll out `STABLE` / `BETA` / local `PREVIEW` claims and audit/fix all **FOSS & licensing**, **legal & privacy**, **feature maturity & docs**, and **marketing / web / ASO** claims across the full ecosystem — `AmniShield` suite (`Android`, `Desktop`, `Extension`, `AmniShield-site`), Al-Haq sites (`/home/habib/PROJECTS/ALHAQ`: `Initiative-site`, `Studio-site`, `Al-Haq Hub`, plus `habibmukhlis.github.io` check), `amni-ecosystem` plugin, and sibling Amni apps (`AmniGaze-Android`, `AmniHaze-Extention`, `AmniQuest`, `AmniGuard-FireWall`, `amni-browser`). **Execution rule:** strictly use **`swarm`**, **teamwork**, or **dedicated parallel subagents** with **`egm`**, **`modern-web-guidance-plugin`**, **`legal-data-hunter`**, and **`marketing-growth`** in a **read-only audit wave first**, then stop at a **mandatory user-approval gate** before applying any fixes.
- [ ] **Automated Beta -> Stable Graduation Checklist:** Enforce soak checks, zero blocker regressions, and feedback triage criteria in release docs/CI before promoting features out of `BETA`.


---

## Architectural Standards & Development Invariants

1. **Accessibility Node Lifecycle Invariant:** `AmniShieldAccessibilityService` exclusively owns the lifecycle of `rootNode`. Sub-interceptors and detectors must **never** call `rootNode.recycle()`.
2. **Deterministic Priority (Fail-Safe First):** Security and Anti-Uninstall evaluation runs first at Priority 0.
3. **Zero External Telemetry:** All diagnostic logs, crash reports, and usage metrics remain 100% on-device in app-private storage.
4. **PII Sanitization Rule:** Sensitive tokens, passwords, PINs, auth headers, and emails are stripped by regex filters before being written to disk.
5. **Zero Emoji Policy:** Strict universal rule prohibiting unicode emojis across all code, UI layouts, strings, commit messages, and documentation.
