# Feature Gates Ledger (`AmniShield` Ecosystem)

> **[GATE MODE]:** **Path B — Offline + E2EE Cloud Rule Sync Only**
> **[STATUS]:** Admin Portal (`app.amnishield.com`) & Portal-Guarded / Supervised Management are **developer-gated**. Offline Standalone Mode and self-managed Zero-Knowledge E2EE Cloud Rule Sync remain active. Zero existing sync/vault code has been deleted.

---

## 1. Active & Specified Feature Gates Across Surfaces

| Surface | Gate File / Location | Exact Flag / Symbol Names | Why Gated | Current State |
| :--- | :--- | :--- | :--- | :--- |
| **Web Marketing Site (`amnishield.com`)** | `amnishield-site`: `firebase.json` (`target: "amnishield"`), `console/index.html` | `firebase.json` redirects (`/console`, `/app`) & `ignore` (`assets/js/admin-console.js`); static `console/index.html` | Prevents public visitors from hitting an unfinished Web Admin Console before Pass 1 & Pass 2 tamper-proof guard rails are complete. | **Gated (Live)**: `console/index.html` renders static zero-JS Coming Soon page; `firebase.json` redirects `/console` & `/app` to `https://app.amnishield.com`. |
| **Web Sync Hub (`app.amnishield.com`)** | `amnishield-site`: `app/index.html`, `app/assets/js/admin-console.js`, Cloudflare Zero Trust Access | `profiles.is_developer_admin`, Cloudflare Access `app.amnishield.com/*` Allow policy, `[COMING SOON - PRO]` UI banners | Prevents unguarded/unverified remote supervision before Postgres `tr_prevent_client_guard_downgrade` and `admin_set_device_guard` RPC ship in Pass 2. | **Gated (Web UI banners + Edge Gate)**: `app/index.html` shows `[COMING SOON - PRO]` development notices; full `is_developer_admin` post-auth wall specified in `amnishield-site/FEATURE_GATES.md`. |
| **Supabase Postgres (`jrgpmcomvibgklmvnxud`)** | `supabase/migrations/` (`20261201120000_cloud_sync_v2_security_hardening.sql` & `20261214120000_developer_admin_portal_gate.sql`) | `profiles.is_developer_admin` (locked in `tr_protect_profile_privileged_fields`), `enforce_developer_admin_for_supervision` | Blocks non-admin client REST mutations to `is_managed` / `is_supervised` / `device_profiles` while keeping E2EE `sync_records` & `vault` self-sync operational. | **Present in repo**: `20261214120000_developer_admin_portal_gate.sql` exists in `supabase/migrations/` (verify production deployment state separately). |
| **Android (`amnishield-android` / `amnishield-cloud-sync`)** | `app/src/main/java/com/alhaq/amnishield/utils/FeatureGates.kt`, `SavedPreferencesLoader.kt`, `SupabaseRest.kt`, `ProfileScreen.kt`, `CloudSyncProfileComponents.kt`, `SetupModeScreen.kt`, `SettingsScreen.kt` | `FeatureGates.ADMIN_PORTAL_PUBLIC_ENABLED = false`, `FeatureGates.CLOUD_RULE_SYNC_ENABLED = true`, `SavedPreferencesLoader.isDeveloperAdmin()` / `setDeveloperAdmin()`, `UserProfile.isDeveloperAdmin` | Keeps Path B (Offline Standalone + E2EE Cloud Rule Sync) open while hiding `app.amnishield.com` Admin Console CTAs & `"Console Managed"` enrollment until Pass 1 (`docs/ADMIN_CONSOLE_PLAN.md`) lands. | **Implemented (Gate Active)**: `FeatureGates.kt` is live and wired in `MainActivity.kt` & `ProfileScreen.kt`; `isDeveloperAdmin` exists in `SupabaseRest.kt`, `SavedPreferencesLoader`, and `PolicySyncManager.kt`. |
| **Browser Extension (`amnishield-extension`)** | `src/lib/featureGates.ts` (planned), `src/lib/cloudSync.ts`, `src/ui/protection.tsx`, `src/ui/OnboardingTour.tsx`, `src/entrypoints/options/App.tsx`, `src/entrypoints/popup/App.tsx` | `ADMIN_PORTAL_PUBLIC_ENABLED = false`, `CLOUD_RULE_SYNC_ENABLED = true`, `isAdminPortalEnabled()`, `CloudSyncStatus.isDeveloperAdmin` | Keeps browser DNR/keyword/focus protection + E2EE cloud rule sync & local Windows `127.0.0.1:48192` sync working while hiding Web Admin Console links for non-developer users. | **Specified in Gate Ledger**: `FEATURE_GATES.md` present in `amnishield-extension`; `src/lib/featureGates.ts` & `CloudSyncStatus.isDeveloperAdmin` scheduled with Pass 2 parity. |

---

## 2. Developer Override Instructions

### A. Grant Developer Preview Access in Supabase (SQL Editor)
`is_developer_admin` is protected by `tr_protect_profile_privileged_fields` and cannot be modified via client REST calls. Grant access from the Supabase Dashboard SQL Editor for project `jrgpmcomvibgklmvnxud`:

```sql
UPDATE public.profiles
SET is_developer_admin = true
WHERE email = 'your-developer-email@example.com';
```

### B. Edge-Gate `app.amnishield.com` with Cloudflare Zero Trust Access
1. Open **Cloudflare Zero Trust -> Access -> Applications -> Add Application (Self-Hosted)**.
2. Set the protected domain/path to `app.amnishield.com/*`.
3. Add an **Allow** policy restricted to authorized developer emails (Email OTP or GitHub Org).
4. Keep Firebase Hosting target `amnishield-app` (`public: "app"`) deployed so authorized developers reach the full `app/index.html` + `app/assets/js/admin-console.js` console while public traffic stops at Cloudflare Access.
5. **Android App Links Bypass (Active):** Maintain a separate path-scoped **Bypass** Access application (`AmniShield Asset Links Bypass`, ID `5e640117-21dd-4886-afdf-fe231ac78f31`) for `app.amnishield.com/.well-known/assetlinks.json` returning `HTTP/2 200` with `application/json` so Google Play `autoVerify="true"` domain verification succeeds while the root console stays gated (`HTTP/2 302`).

### C. Local Client Overrides (Android & Extension Development)
- **Android:** Sign in via `Profile -> Sync Hub` with a `profiles.is_developer_admin = true` account (hydrates `SavedPreferencesLoader.setDeveloperAdmin(true)`), or temporarily set `FeatureGates.ADMIN_PORTAL_PUBLIC_ENABLED = true` in debug-only local builds (never commit `true` before GA).
- **Extension:** Sign in with an `is_developer_admin = true` account or set `ADMIN_PORTAL_PUBLIC_ENABLED = true` locally in `src/lib/featureGates.ts` during Pass 2 verification.

---

## 3. Public Launch Checklist (Un-Gating After Pass 1 & Pass 2)

Complete every item below in order before flipping Admin Portal gates to public GA:

1. **Pass 1 Complete (`amnishield-android`):**
   - [ ] Retire `Personal Cloud Sync` (`MODE_PERSONAL_SYNC` -> `Cloud Connected` unsupervised migration verified).
   - [ ] Ship 3-Axis setup & Sync Hub controls (`Local / Private`, `Cloud Sync Only`, one-way `Managed by Admin Portal`).
   - [ ] Ship decoupled `GlobalBypassConfig`, `AppLockConfig` (with transparent plaintext `app_lock_custom_pin` -> PBKDF2 `v3` upgrade), and `AntiUninstallConfig`.
   - [ ] Isolate `PauseOptionType.DELAY` in `RestoreBypassProtectionResolver` / `AccountEmailLinkPolicy` and wire `AmniShieldAdaptiveApp.kt` gate parity.
   - [ ] Ship debounced scope-preserving auto-push (planned `CloudAutoPushCoordinator`, `clearProfileId = false`), planned `FirstLinkSyncResolutionDialog`, and `DeviceMetadataResult.NotFound` cleanup.
   - [ ] Ship foreground-only `id=eq.<deviceId>` Realtime + PlayStore-only FCM `SYNC_POLICY_PING` + 1-tap **"Check Portal Status"** REST pull.
   - [ ] Pass separated `:app:testFdroidDebugUnitTest` and `:app:testPlaystoreDebugUnitTest`, plus `python3 ~/.agents/plugins/amni-ecosystem/hooks/scripts/verify_flavor_sources.py <repo>` and zero-emoji scan.
2. **Pass 2 Complete (Supabase, `amnishield-site`, `amnishield-extension`, `amni-ecosystem`):**
   - [ ] Deploy Postgres migration adding `is_supervised`, `strict_portal_only`, `allow_local_strengthening`, `allow_local_security_edits`, `allow_local_emergency_reset`, `enforce_app_lock`, `tr_prevent_client_guard_downgrade` trigger, and `admin_set_device_guard` `SECURITY DEFINER` RPC.
   - [ ] Expose granular Portal Guard controls in `app/assets/js/admin-console.js` (mirrored to `assets/js/admin-console.js`) with foreground Realtime teardown on `visibilitychange` / `pagehide`.
   - [ ] Align `amnishield-extension` (`local/cloud/portal-guarded` 3-way mode, foreground popup Realtime, `npm run check`, `npm run build`, `npm run build:firefox`) and update `references/sync-contracts.md`.
3. **Final Public Un-Gate:**
   - [ ] Apply Supabase un-gating migration removing `enforce_developer_admin_for_supervision()` while keeping `tr_protect_profile_privileged_fields()` protecting privileged profile columns.
   - [ ] Flip `ADMIN_PORTAL_PUBLIC_ENABLED = true` in Android `FeatureGates.kt` and Extension `src/lib/featureGates.ts`.
   - [ ] Remove the `is_developer_admin` UI wall and `[COMING SOON - PRO]` banners in `amnishield-site`, restore `/console` -> `https://app.amnishield.com` in `firebase.json`, and remove the temporary Cloudflare Access developer policy.

---

## 4. Release Stages: Stable / Beta / Local Preview (Pre-Beta)

Distinct from the developer-only Admin Portal gate above, user-facing features use `ReleaseStage` in `app/src/main/java/com/alhaq/amnishield/utils/FeatureGates.kt`:

| Stage | Flag / Helper | Scope | Notes |
| :--- | :--- | :--- | :--- |
| **Beta (`BETA`)** | `STAGE_ADVANCED`, `STAGE_CLOUD_SYNC`, `STAGE_ANTI_UNINSTALL`, `STAGE_ANTI_BYPASS` | `Advanced` (Smart Focus Insights, Focus Advisor / Suggestions cards, Diagnostics & Logs, Share Crash Logs), `Cloud Connected` & `Sync & Pass`, `Anti-Uninstall` (Compose + legacy XML), `Anti-Bypass` (Compose + dialogs). | Displayed via `BetaBadge()` / `@drawable/bg_beta_badge`. |
| **Preview (`PREVIEW`)** | `FeatureGates.isPreviewEnabled(isSupporterEligible, localToggleEnabled)` + `SavedPreferencesLoader.isPreviewFeaturesEnabled()` | Unstable pre-beta experiments toggled in `Settings -> Advanced` for `PremiumManager.isPremium()` tiers (Paid Pro, Verified Founders, Community/Compassionate Access). | Strictly a **local feature enabler** — never online registration, telemetry opt-in, or an automatic update channel. Turning off hides/disables preview features without affecting Stable or Beta. |

