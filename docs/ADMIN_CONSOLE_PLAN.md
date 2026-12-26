# AmniShield Admin Console & 3-Axis Governance Architecture Plan

> **[STATUS]:** Approved permanent architecture & implementation specification (not yet executed). Admin Portal / Supervised features are developer-gated under **Path B (Offline + E2EE Cloud Rule Sync Only)** — see [FEATURE_GATES.md](../FEATURE_GATES.md).
>
> Cross-repo companion summary: [`docs/ADMIN_CONSOLE_PLAN.md` in `amnishield-site`](https://github.com/alhaq-studio/amnishield-site/blob/main/docs/ADMIN_CONSOLE_PLAN.md).

This document archives the complete approved **Pass 1 (`AmniShield-Android`)** and **Pass 2 (`AmniShield-site` + Supabase Postgres + `AmniShield-Extension` + `sync-contracts.md`)** design specification for the **3-Axis Sync Governance & Decoupled Protection Engine**.

---

## 1. Core Problem Statement & Root Causes (Conflicts A-E)

Codebase investigation across `amnishield-cloud-sync`, `amnishield-site`, and `amnishield-extension` identified five structural defects in the current implementation:

1. **Conflict A — Global Anti-Bypass <-> Anti-Uninstall Silent Overwrite & Status Mismatch:**
   - `SavedPreferencesLoader.saveGlobalAntiBypassPin()` (`L1829-L1858`) and `setBypassPinLockEnabled()` (`L1911-L1931`) automatically set `anti_uninstall.is_anti_uninstall_on = true` in `PASSWORD_MODE` and overwrite `anti_uninstall.password` with the Global PIN hash (unless `mode == TIMED_MODE`).
   - `setPinCode()` (`L1801`) checks `use_separate_anti_uninstall_password`, but `SetupPasswordModeFragment.setupPasswordMode()` (`L146-L167`) never sets `use_separate_anti_uninstall_password = true`, causing custom Anti-Uninstall passwords to be silently overwritten on Global PIN updates or cloud sync.
   - *(Historical note: `AdvancedFragment.kt`, `AdvancedScreen.kt`, and `AppRoutes.ADVANCED_SETTINGS` were retired in v0.5 and consolidated inline into `SettingsScreen.kt` `SECURITY & ANTI-BYPASS`; apply the decoupled rules below directly inside `SettingsScreen.kt` and `AmniShieldAdaptiveApp.kt`.)*
   - Formerly `AdvancedFragment.kt` (`L126`) reported Anti-Uninstall as `"OFF"` whenever `DevicePolicyManager.isAdminActive == false`, even while `AntiUninstallDetector` is actively intercepting Settings via Accessibility.
2. **Conflict B — Local Emergency Cooldown Defeats Portal Protection:**
   - `AntiUninstallPasswordActivity` (`L150-L215`), `ChooseModeFragment` (`L257-L283`), and `PinPromptDialog` (`allowForgotPin = true`) allow a local user on a Portal-guarded device to tap **"Forgot PIN?"** or **"Emergency Turn Off"**, wait 2-5 minutes (`emergency_access_cooldown_minutes`), and bypass Settings locks or disable Anti-Uninstall.
3. **Conflict C — Cloud Master PIN Forcibly Toggles App Launch Lock ("Phone Lock"):**
   - `PolicySyncManager.applyPolicyPayload()` (`L658-L676`) forces `setAppLockEnabled(true)` when `masterPinEnabled = true` and `setAppLockEnabled(false)` when `false`.
   - `AdvancedFragment.togglePinSecurity(false)` (`L208-L210`) disables `App Lock` entirely, wiping native `DEVICE_LOCK` (biometrics) or `APP_PIN` choices.
   - `SavedPreferencesLoader.setAppLockCustomPin()` (`L1891`) stores custom App Lock PINs in plaintext instead of PBKDF2 `v3`.
   - `AccountEmailLinkPolicy.resolveGlobalSyncChallenges()` (`L103`) triggers `GlobalPin` whenever `isAppLockEnabled()` is true, conflating phone-launch lock with sync bypass protection.
4. **Conflict D — Dual-Host Gate Gaps (`MainActivity` Compose Shell vs. `FragmentActivity`):**
   - `FragmentActivity.kt` (`L81-L105`) gates `BlocksManagerFragment` and `ChooseModeFragment` behind Global PIN, while the legacy pre-v0.5 `AmniShieldAdaptiveApp.kt` (`L349-L362`) lacked bypass gating on retired `AppRoutes.ADVANCED_SETTINGS` and left `onNavigateToAntiUninstall` un-wired. *(v0.5 unified Settings inline with `PinPromptDialog` bypass gating.)*
5. **Conflict E — Per-Rule `PauseOptionType.DELAY` Leaks Into Sync & Push Detaches Profiles:**
   - `AccountEmailLinkPolicy.resolveGlobalSyncChallenges()` (`L89-L114`) delegates directly to `RestoreBypassProtectionResolver.resolveRequiredChallenges()` (`RestoreBypassProtection.kt#L65-L336`), sweeping every active `UnifiedBlockRule.pauseOption` (including the default 10s `PauseOptionType.DELAY`) into `Sync now`, `Merge`, `Push`, `Pull`, `Personal cloud sync`, `Unlink`, `Local / Private`, and `Delete account`.
   - `RestoreBypassChallengeDialog` (`ProfileVerificationDialogs.kt#L1044`) hardcodes `"Pause and confirm you want to overwrite local data with a backup."` on `Delay` even during non-destructive syncs or pushes.
   - `PolicySyncManager.pushLocalPolicyToCloud()` (`L967-L975`) passes `clearProfileId = true`, silently detaching a device from its Managed Profile (`policy_v2:profile:<id>`).
   - `SavedPreferencesLoader.getDeviceOperationMode()` (`L2133`) contains the trap `(isExplicitManaged || (isLegacyPaired && !personalSync)) && !pairedDeviceId.isNullOrBlank() -> MODE_CONSOLE_ENFORCED`, flipping paired self-managed users into `MODE_CONSOLE_ENFORCED` when `Personal cloud sync` is toggled off.

---

## 2. Target 3-Axis Governance Architecture

Every client device resolves three orthogonal axes independently:

```text
+-----------------------------------------------------------------------------+
|            AXIS 1: ON-DEVICE CONNECTION & CONTROL CHOICE                    |
|                                                                             |
|  [1] Local / Private (Offline)  <---->  [2] Cloud Sync Only (Self-Managed)  |
|      (MODE_STANDALONE, 0 net)               (Cloud Connected,               |
|                                              is_supervised = false)         |
|                                                       |                     |
|                             One-Way Escalation Only   |  (Admin Portal RPC  |
|                             (Confirmation Modal)      v   required to lift) |
|                                         [3] Managed by Admin Portal         |
|                                             (Portal-Guarded,                |
|                                              is_supervised = true)          |
+-----------------------------------------------------------------------------+
                                        |
                                        v
+-----------------------------------------------------------------------------+
|            AXIS 2: CLOUD POLICY SCOPE (public.sync_records)                 |
|  - Unified Sync:     policy_v2:global            (Free <=2, Pro <=10)       |
|  - Managed Profile:  policy_v2:profile:<id>      (Pro <=10, preserved)      |
|  - Per-Device:       policy_v2:device:<deviceId> (Pro <=10, isolated)       |
+-----------------------------------------------------------------------------+
                                        |
                                        v
+-----------------------------------------------------------------------------+
|            DECOUPLED PROTECTION ENGINES (No Cross-Contamination)            |
|                                                                             |
|  GlobalBypassConfig (NONE | PIN | PASSWORD | DELAY | COMBO | STRICT_PORTAL) |
|    +---> Optional Inheritance ---> AppLockConfig (OFF | DEVICE_LOCK |       |
|    |                                 APP_PIN [v3] | INHERIT_GLOBAL_BYPASS)  |
|    +---> Default Auto-Link ------> AntiUninstallConfig (OFF |               |
|    |     (unless Custom/Timed;       INHERIT_GLOBAL_BYPASS |                |
|    |      forced ON when Guarded)    CUSTOM_PASSWORD | TIMED_UNTIL_DATE)    |
|    +---> Portal Authority -------> Blocks & Always-On Shields               |
|                                      (Asymmetric Strengthening by default)  |
+-----------------------------------------------------------------------------+
```

### Axis 1: Device Connection & Control Choice (On-Device Setup & Sync Hub)
Retire `Personal Cloud Sync` (`PersonalCloudSyncRow` and `MODE_PERSONAL_SYNC` toggle logic) and replace it with an explicit 3-way choice:
1. **Local / Private (Offline)** (`MODE_STANDALONE`):
   - 100% offline on-device blocking, zero background network calls, offline ECDSA NIST P-256 license validation.
2. **Cloud Sync Only (Self-Managed)** (`Cloud Connected`, `is_supervised = false`):
   - Multi-device E2EE rule sync (`public.sync_records`) without remote admin lockdown.
   - **Initial Pairing Prompt:** Whenever local rules already exist, prompt **`Merge Local + Cloud Rules`** vs. **`Replace Local with Cloud Rules`** and save a `PreSyncRuleSnapshot` before applying.
   - **Ongoing Auto-Sync:** Debounced background push (3-5 seconds) of local Blocks/Shields edits to the device's assigned scope (`policy_v2:global`, `policy_v2:profile:<id>`, or `policy_v2:device:<id>` — never passing `clearProfileId = true`), while keeping manual `Sync Now` / `Force Pull` in Sync Hub.
3. **Managed by Admin Portal (Portal-Guarded)** (`Cloud Connected`, `is_supervised = true`):
   - **One-way escalation (`false -> true`)** from on-device setup/Sync Hub with `PortalGuardEscalationConfirmDialog` explaining that supervision can **only** be turned off or unlinked from `app.amnishield.com`.
   - Neither `AmniShield-Android` nor `AmniShield-Extension` may expose any toggle to set `is_supervised = false` or unlink a supervised device locally.

### Axis 2: Cloud Policy Scope (`public.sync_records`, E2EE `v1:<iv_b64>:<ct_b64>`)
- **Unified Sync (`policy_scope = "global"` -> `policy_v2:global`):** Free (up to 2 devices) and Pro (up to 10 devices). One shared policy automatically applies across all inheriting devices; Capability-Layered Passthrough preserves Layer 2 (Android-only) and Layer 3 (Desktop-only) fields untouched when Web Hub or Extension pushes Layer 1 changes.
- **Managed Profile (`policy_scope = "profile"` -> `policy_v2:profile:<profileId>`):** Pro Supporter shared profile groups (`device_profiles`).
- **Per-Device Custom (`policy_scope = "custom"` -> `policy_v2:device:<deviceId>`):** Pro Supporter isolated per-device rule overrides.

### Axis 3: Portal Guard Authority (Admin Console Granular Flags)
Controlled exclusively from `app.amnishield.com` via `admin_set_device_guard` when `is_supervised = true`:
- `allow_local_strengthening` (default `true`): Local users can create stricter blocks and strengthen rules/shields, but cannot edit, pause, weaken, or delete Portal-synced rules without passing the Portal Bypass challenge. Setting `false` enforces 100% read-only blocks/shields.
- `allow_local_security_edits` (default `false`): Controls whether local security settings (Global Anti-Bypass, Anti-Uninstall) can be edited on-device.
- `allow_local_emergency_reset` (default `false`): Controls whether local "Forgot PIN?" / 2-minute emergency cooldown reset is permitted.
- `enforce_app_lock` (default `false`): Forces App Launch Lock ON without coupling it implicitly to `masterPinEnabled`.
- `strict_portal_only` (default `false`):
  - When `false`: Supports offline 5-minute unlock on-device using the synced PBKDF2 `v3` Portal Guardian PIN/Password.
  - When `true`: No PIN works on-device; protection can only be lifted or the device unpaired remotely from `app.amnishield.com`.

---

## 3. Pass 1 Specification (`AmniShield-Android` / `amnishield-cloud-sync`)

### Step 1.1 — Migration Guardrails & 3-Axis State (`SavedPreferencesLoader.kt`, `AmniShieldDataStore.kt`)
1. **Explicit Persistence Keys (`AppPreferences`):**
   - `cloud_connection_enabled: Boolean`, `is_portal_supervised: Boolean`, and the 5 synced Portal flags (`portal_allow_local_strengthening`, `portal_allow_local_security_edits`, `portal_allow_local_emergency_reset`, `portal_enforce_app_lock`, `portal_strict_portal_only`).
2. **Migration Guardrail 1 (`MODE_PERSONAL_SYNC` -> `Cloud Sync Only`):**
   - Idempotent `migrateLegacySyncAndSecurityState()` removes the `isLegacyPaired && !personalSync -> MODE_CONSOLE_ENFORCED` trap.
   - `is_console_managed == true && !paired_device_id.isNullOrBlank()` migrates to `cloud_connection_enabled = true, is_portal_supervised = true`.
   - `personal_cloud_sync_enabled == true` or `account_setup_choice in ("PERSONAL_SYNC", "CLOUD_SYNC")` or `is_paired_with_console == true` (unmanaged) migrates to `cloud_connection_enabled = true, is_portal_supervised = false`.
3. **Migration Guardrail 2 (Plaintext `app_lock_custom_pin` -> PBKDF2 `v3`):**
   - On first read/verify, if `app_lock_custom_pin` is non-empty and `PasswordHasher.isPlainText(raw)` is true, transparently hash with `PasswordHasher.hash(raw)` (`v3`), persist back atomically, and verify without locking out existing users. Always store new custom App Lock PINs as PBKDF2 `v3`.
4. **One-Way Local Escalation:**
   - Expose `escalateToPortalSupervised(deviceId, ownerId)` (`false -> true` only).
   - Restrict `applyAuthoritativeRemoteGuardState(...)` to `PolicySyncManager` after authenticated Supabase `fetchDeviceMetadata` responses.

### Step 1.2 — Decoupled Protection Engines (`GlobalBypassProtectionEngine.kt`, `AuthResolver.kt`, Anti-Uninstall, App Lock)
1. **New `GlobalBypassProtectionEngine.kt` & `GlobalBypassConfig`:**
   - Challenge types: `NONE`, `PIN` (numeric PBKDF2 `v3`), `PASSWORD` (alphanumeric PBKDF2 `v3`), `DELAY` (5-600s countdown), `PIN_AND_DELAY`, `PASSWORD_AND_DELAY`, `STRICT_PORTAL_ONLY`.
   - Resolves active policy from Portal metadata when `isPortalSupervised() == true`, or local `AppPreferences` when `false`.
   - Exposes `canUseLocalEmergencyReset()` (`true` when unsupervised; `portalAllowLocalEmergencyReset && !portalStrictPortalOnly` when supervised).
2. **Decoupled `AppLockConfig` (`MainActivity.kt`, `SettingsScreen.kt`, `PolicySyncManager.kt`):**
   - `masterPinEnabled` in `PolicySyncManager.applyPolicyPayload` (`L658-L676`) must **no longer** toggle `setAppLockEnabled(true/false)` unless `portal_enforce_app_lock == true`.
   - Disabling Global Anti-Bypass locally must never turn off `DEVICE_LOCK` or `APP_PIN`; if mode was `GLOBAL_PIN`, degrade cleanly to `DEVICE_LOCK`.
   - Remove `loader.isAppLockEnabled()` from `AccountEmailLinkPolicy.resolveGlobalSyncChallenges` (`L103`).
3. **Fixed `AntiUninstallConfig` (`SetupPasswordModeFragment.kt`, `ChooseModeFragment.kt`, `AntiUninstallPasswordActivity.kt`, `AntiUninstallDetector.kt`):**
   - `SetupPasswordModeFragment` sets `use_separate_anti_uninstall_password = true` explicitly when saving a dedicated password, and `ChooseModeFragment` offers `"Use Global Anti-Bypass Protection"` (`use_separate_anti_uninstall_password = false`).
   - When `isPortalSupervised() == true && !portalAllowLocalSecurityEdits`: force `is_anti_uninstall_on = true` in `INHERIT_GLOBAL_BYPASS` mode (overriding `TIMED_MODE` and custom passwords), lock `ChooseModeFragment` / `SettingsScreen` controls (`"Managed by Admin Portal"`), hide `"Forgot PIN?"` / `"Emergency Turn Off"` unless `canUseLocalEmergencyReset()`, and render a 1-tap **"Check Portal Status"** button on `AntiUninstallPasswordComposeScreen`.
   - Report `"ON"` (Accessibility + Device Admin active) vs. `"NEEDS ADMIN"` (Accessibility active, 1-tap `DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN` prompt) vs. `"OFF"` in `SettingsScreen`.

### Step 1.3 — Action-Scoped Sync Challenges & Dual-Host Gates
1. **`SyncGuardedAction` in `AccountEmailLinkPolicy.kt` & `RestoreBypassProtection.kt`:**
   - `PULL_MERGE` / `CHECK_PORTAL_STATUS`: **Zero** challenges in all modes.
   - `PUSH_RULES`: **Zero** challenges when unsupervised; Portal `GlobalBypassConfig` when supervised (blocked if `strict_portal_only = true`).
   - `PULL_FORCE_REPLACE` / `RESTORE_PRESYNC_SNAPSHOT` / `SWITCH_TO_LOCAL_PRIVATE` / `UNLINK_DEVICE` / `DELETE_ACCOUNT`:
     - When supervised: `SWITCH_TO_LOCAL_PRIVATE` and `UNLINK_DEVICE` are strictly disallowed on-device; `RESTORE_PRESYNC_SNAPSHOT` and `DELETE_ACCOUNT` require Portal `GlobalBypassConfig`.
     - When unsupervised: Enforces **only** `GlobalBypassConfig` + active Always-On Shield credential locks (`CUSTOM_PIN`, `QR_CODE`). **Never** sweeps per-rule `UnifiedBlockRule.pauseOption` (`PauseOptionType.DELAY`, etc.).
   - `IMPORT_LOCAL_BACKUP` (`RestoreBypassProtectionResolver`): Enforces active rule/shield locks while excluding default `PauseOptionType.DELAY` on inactive/unscheduled rules with `AuthType.NONE`.
2. **Dialog & Dual-Host Parity:**
   - Extend `RestoreBypassChallengeDialog` (`ProfileVerificationDialogs.kt`) with `BypassProtectionChallenge.GlobalPassword`, `BypassProtectionChallenge.StrictPortalOnly` (with **"Check Portal Status"**), and dynamic `actionSubtitle` text on `Delay`.
   - Gate `Settings` / `SECURITY & ANTI-BYPASS` in `AmniShieldAdaptiveApp.kt` behind `GlobalBypassProtectionEngine`, wire `onNavigateToAntiUninstall` to `ChooseModeFragment`, and persist PIN/AppLock/Bypass toggles through `SavedPreferencesLoader`.

### Step 1.4 — 3-Way Setup, First-Link Prompt, Debounced Scope-Preserving Auto-Push & Asymmetric Guard
1. **UI Updates & Dynamic Managed-Device Adaptation (`ProfileScreen.kt`, `CloudSyncProfileComponents.kt`, `OnboardingCloudAccountStep.kt`, `SetupModeScreen.kt`, `SettingsScreen.kt`, `UnifiedBlocksDashboardScreen.kt`, `FocusScreen.kt`, `StatsAdaptiveScreen.kt`):**
   - Remove remaining `setPersonalCloudSyncEnabled(true)` legacy calls (`ProfileScreen.kt`, `CloudSyncProfileComponents.kt`); note `PersonalCloudSyncRow` has already been replaced by `ProfileModeSelectorRow`.
   - Present the 3-way choice (`Local / Private`, `Cloud Sync Only (Self-Managed)`, one-way `Managed by Admin Portal` with `PortalGuardEscalationConfirmDialog` gated behind `FeatureGates.isAdminPortalEnabled(isDeveloperAdmin)` under Path B), and replace local `Unlink` with **"Check Portal Status"** whenever `isPortalSupervised() == true`.
   - **Decouple Self-Managed Pairing from Path B:** Self-managed QR/PIN pairing for `Cloud Sync Only` secondary devices must not remain gated behind `adminPortalEnabled`; only `Managed by Admin Portal` escalation and remote supervision toggles stay developer-gated.
   - **Reactive State & Defense-in-Depth Enforcement (not UI-only):**
     - Expose `isPortalSupervised` and the 5 `portal_*` flags in `AmniShieldState` (backed by `DataStore`/`Flow` or change listener) so all screens adapt immediately on Realtime/push updates without screen re-entry.
     - Guard **every underlying mutation callback** (`onUnlinkDevice`, `onSelectLocalPrivate`, `onToggleFocusSchedule`, `onDeleteFocusSchedule`, `executePushWithTarget`, `onConfirmDelete`, `onSignOut`, `startImportFlow`, and `FragmentActivity` routes like `ChooseModeFragment`) — fix the current gap where `executePushWithTarget` omits `runWithGlobalAntiBypass`.
   - **Dynamic Supervised-Mode Surface Swap (hide/replace restricted controls immediately on connection):**
     - `ProfileScreen` / `CloudSyncProfileComponents`: When `isPortalSupervised() == true`, hide the mode selector, vault passphrase setup/unlock controls, push-target selector, and local unlink/disconnect actions; replace them with a read-only **Managed Device Status** card showing supervision state, last synced policy version, and **"Check Portal Status"**.
     - `SettingsScreen`: Hide/lock sync management, security/anti-bypass edits (when `!portalAllowLocalSecurityEdits`), emergency reset entries (when `!canUseLocalEmergencyReset()`), **Backup & Restore** import (cannot overwrite supervised rules), and **Sign Out** (require Portal challenge when supervised). Keep appearance, reminders, and diagnostics visible with a `"Managed by Admin Portal"` badge on locked sections.
     - `UnifiedBlocksDashboardScreen` / `FocusScreen` / `StatsAdaptiveScreen`: Render Portal-synced `UnifiedBlockRule` **and** `ScheduleRule` entries as locked/read-only (allowing local strengthening only when `portalAllowLocalStrengthening == true`, including `FocusHabitAdvisor` 1-tap rule creation). Keep usage tracking toggles locked on when supervised while preserving read-only usage insights.
   - **Passphrase-Less QR / 6-Digit PIN DEK Handoff (Zero-Knowledge Authenticated ECDH):**
     - *Crypto:* Ephemeral ECDH (`X25519` or `P-256`) + `HKDF-SHA256` + `AES-256-GCM` with AAD bound to the pairing session and device IDs.
     - *Relay MITM defense:* Embed the initiator's ephemeral public-key fingerprint in the QR payload; for 6-digit PIN flows, require matching **Short Authentication String (SAS)** confirmation on both devices before the primary device uploads the wrapped DEK.
     - *Schema & RPCs:* Add `initiator_ecdh_pub`, `claimer_ecdh_pub`, `wrapped_dek`, and `dek_handoff_expires_at` on the pairing session (or a dedicated short-lived table), add `submit_wrapped_dek` RPC, and immediately clear/delete `wrapped_dek` upon claimer acknowledgment (single-use).
     - *Offline/locked primary fallback:* If no unlocked primary device responds within the timeout window, show `"Waiting for approval from an unlocked device"` with Retry / Cancel / **Enter Sync Vault Passphrase** fallback.
     - *Key custody & ownership:* Supervised child devices store the received DEK strictly in hardware-backed `SecureKeyStore` (non-exportable; never allowed to rotate/re-wrap the vault passphrase). Clarify cross-user claimer RLS explicitly before enabling `v_caller != v_target_owner` (today `sync_records` RLS requires `(SELECT auth.uid()) = user_id`).
     - *All-devices-lost fallback:* Sync Vault Passphrase remains required if every paired device is lost or signed out (dual-wrapped recovery codes are deferred / out of scope until designed).
2. **First-Link Prompt (`FirstLinkSyncResolutionDialog`):**
   - On initial pairing or first vault unlock when `PolicySyncManager.hasNonEmptyLocalRules(context)` is true: prompt `Merge Local + Cloud Rules` vs. `Replace Local with Cloud Rules` for unsupervised devices (saving `PreSyncRuleSnapshot` first).
3. **Debounced Scope-Preserving Auto-Push (`CloudAutoPushCoordinator.kt`, `PolicySyncManager.kt`):**
   - Add `PushTarget.ASSIGNED_SCOPE` resolving `"device:$targetDeviceId"`, `"profile:$profileId"`, or `"global"` from `cloud_policy_scope` / `cloud_profile_id` without ever passing `clearProfileId = true`.
   - Debounce local rule/shield saves by 4 seconds (`isApplyingRemotePolicy` echo-loop guard), active only when `isCloudConnected() && !isPortalSupervised() && hasCloudSession && isVaultUnlocked`.
4. **Asymmetric Strengthening (`UnifiedBlocksDashboardScreen.kt`, `CreateOrEditBlockScreen.kt`, `AlwaysOnShieldsComponents.kt`):**
   - Track `portal_synced_rule_ids`; when supervised, allow new rules and strengthening edits if `portalAllowLocalStrengthening == true`, while gating weakening/pausing/archiving/deleting behind Portal `GlobalBypassConfig` (or blocking if `strict_portal_only == true`).
5. **Migration Guardrail 3 (`SupabaseRest.kt`, `PolicySyncManager.kt`):**
   - Refactor `SupabaseRest.fetchDeviceMetadata` (`select=*`) to return `DeviceMetadataResult.Found` | `NotFound` (HTTP `200` empty `[]`) | `TransientError` (offline/network/`5xx`).
   - Clear local `is_portal_supervised`, `is_console_managed`, `portal_strict_portal_only`, `is_paired_with_console`, and `paired_device_id` on `NotFound` (never on `TransientError`), and update flags immediately on `Found`.

### Step 1.5 — Live Hybrid Supabase Sync (Foreground Realtime + Background Wake-Up)
1. **Foreground-Only Filtered Realtime (`ForegroundRealtimeController.kt`, `RealtimeClient.kt`, `AmniShield.kt`):**
   - Filter `public.devices` by `id=eq.$deviceId` (with `sync_records` filtered by `user_id=eq.$userId`).
   - Start only while `startedActivitiesCount > 0` in `AmniShield`, and call `RealtimeClient.disconnectAll()` in `onActivityStopped` after the 1.5s transition grace period (`startedActivitiesCount == 0`).
2. **Background Wake-Up & Safe `SyncWorker` (`CloudSyncPushService.kt`, `MainActivity.kt`, `SyncWorker.kt`):**
   - PlayStore flavor only (`app/src/playstore/.../CloudSyncPushService.kt`): handle zero-payload `SYNC_POLICY_PING` via REST `PolicySyncManager.syncNow(..., ApplyMode.MERGE)` (preserving 100% FOSS purity in `fdroid`).
   - `MainActivity.onResume()`: throttled (>= 15s) REST `syncNow(MERGE)` when `isCloudConnected()`.
   - `SyncWorker.doWork()`: pull via `syncNow(MERGE)`, and only push (`PushTarget.ASSIGNED_SCOPE`) when `!isPortalSupervised() && hasPendingLocalPolicyChanges`.
   - Expose 1-tap **"Check Portal Status"** REST pull button on all Portal-Guarded lock screens.

### Step 1.6 — Pass 1 Verification
- New unit/Robolectric suite `ThreeAxisGovernanceAndBypassTest.kt` + updated `ProfileScreenAndSyncSafeguardsTest.kt` and `RestoreBypassProtectionTest.kt`.
- Commands:
  - `./gradlew :app:testFdroidDebugUnitTest` and `./gradlew :app:testPlaystoreDebugUnitTest` (run separately)
  - `python3 ~/.agents/plugins/amni-ecosystem/hooks/scripts/verify_flavor_sources.py <repo>`

---

## 4. Pass 2 Specification (`AmniShield-site` + Supabase Postgres + `AmniShield-Extension` + `sync-contracts.md`)

1. **Tamper-Proof Supabase Postgres Migration (`jrgpmcomvibgklmvnxud`):**
   - Fix `create_pairing_session` to default `is_managed = false` (currently hardcodes `is_managed = (v_platform <> 'extension')`, bypassing the `enforce_developer_admin_for_supervision` trigger) and reconcile the 5-device SQL cap with the planned Free/Pro tier caps.
   - Add columns to `public.devices`: `is_supervised BOOLEAN NOT NULL DEFAULT false`, `strict_portal_only BOOLEAN NOT NULL DEFAULT false`, `allow_local_strengthening BOOLEAN NOT NULL DEFAULT true`, `allow_local_security_edits BOOLEAN NOT NULL DEFAULT false`, `allow_local_emergency_reset BOOLEAN NOT NULL DEFAULT false`, `enforce_app_lock BOOLEAN NOT NULL DEFAULT false` (backfilling `is_supervised = COALESCE(is_managed, false)`).
   - Add `BEFORE UPDATE OR DELETE ON public.devices` trigger `tr_prevent_client_guard_downgrade`:
     - Rejects (`ERRCODE = '42501'`) any direct client REST `UPDATE` or `DELETE` on a supervised row (`OLD.is_supervised IS TRUE OR OLD.is_managed IS TRUE`) that sets `is_supervised = false`, `is_managed = false`, `strict_portal_only = false`, weakens `allow_local_security_edits` / `allow_local_emergency_reset`, mutates `pin_scope` / `guardian_pin_hash`, or deletes/unpairs the device unless `current_setting('app.authorized_guard_rpc', true) = 'true'` or `service_role`.
     - Permits one-way escalation (`false -> true`) and heartbeat / `applied_policy_version` / `applied_summary` updates.
   - Add `SECURITY DEFINER` RPC `public.admin_set_device_guard(...)` (`SET search_path = public, extensions, pg_temp`; `REVOKE ALL FROM PUBLIC, anon; GRANT EXECUTE TO authenticated`):
     - Verifies `(SELECT auth.uid()) = owner_id`, checks Portal Guardian PIN/Password against `profiles.guardian_master_pin_hash` / `devices.guardian_pin_hash` (or authenticated Portal admin session when `strict_portal_only = true`, rate-limited via `private.pairing_attempts`), sets transaction-local `set_config('app.authorized_guard_rpc', 'true', true)`, executes the guard update or supervised unpair, and optionally triggers FCM `SYNC_POLICY_PING`.
2. **Web Sync Hub (`AmniShield-site` — `assets/js/admin-console.js` mirrored to `app/assets/js/admin-console.js`):**
   - Expose per-device / profile Portal Guard toggles (`Supervised Guard`, `Strict Portal-Only`, `Allow Local Strengthening`, `Allow Local Security Edits`, `Allow Emergency Reset Cooldown`, `Enforce App Launch Lock`) calling `admin_set_device_guard`.
   - Tear down foreground Realtime channels on `visibilitychange` (`hidden`) and `pagehide`.
3. **Browser Extension (`AmniShield-Extension`) & Canonical Contract (`sync-contracts.md`):**
   - Remove `Personal Cloud Sync` toggle, add 3-way mode choice (`Local / Private`, `Cloud Sync Only`, one-way `Managed by Admin Portal`), enforce foreground-only popup/options Realtime (`id=eq.<deviceId>`), and update `references/sync-contracts.md`.
