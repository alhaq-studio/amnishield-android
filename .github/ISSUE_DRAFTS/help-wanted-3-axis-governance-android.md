# Issue Draft: `[Help Wanted] 3-Axis Sync Governance, Decoupled Protection Engine & Portal Guard (Pass 1)`

**Target Repository:** `alhaq-studio/amnishield-android`
**Labels:** `help wanted`, `enhancement`, `architecture`, `security`
**Gate Status:** Admin Portal controls are currently developer-gated under **Path B** ([FEATURE_GATES.md](../../FEATURE_GATES.md)).

---

## Summary

We are inviting contributors to help implement **Pass 1** of AmniShield's **3-Axis Sync Governance & Decoupled Protection Engine** on Android so that local rules, self-managed E2EE cloud sync, and Admin Portal supervision operate cleanly without lock leaks or mode confusion.

- **Canonical Architecture Plan:** [`docs/ADMIN_CONSOLE_PLAN.md` (`amnishield-site`)](https://github.com/alhaq-studio/amnishield-site/blob/main/docs/ADMIN_CONSOLE_PLAN.md)
- **Local Gate Ledger:** [FEATURE_GATES.md](../../FEATURE_GATES.md)

## Pass 1 Deliverables

1. **Remove Legacy Personal Cloud Sync & Adopt 3-Axis Connection Choice:**
   - Give users an explicit 3-way choice in Setup & Sync Hub: **Local / Private (Offline)** (`MODE_STANDALONE`), **Cloud Sync Only (Self-Managed)** (`Cloud Connected`, `is_supervised = false`), and **Managed by Admin Portal (Portal-Guarded)** (`Cloud Connected`, `is_supervised = true`, one-way escalation confirmation dialog; cannot be disabled on-device).
   - Migrate existing `MODE_PERSONAL_SYNC` users cleanly to `Cloud Connected` + `Portal Guard OFF`.
   - Prompt `Merge Local + Cloud Rules` vs. `Replace Local with Cloud Rules` on initial pairing when local rules exist (saving a pre-sync snapshot first), and add 3-5s debounced background auto-push for unsupervised paired devices without passing `clearProfileId = true`.
2. **Decouple Protection Engines (`GlobalBypassConfig`, `AppLockConfig`, `AntiUninstallConfig`):**
   - Stop per-rule `PauseOptionType.DELAY` from leaking into `AccountEmailLinkPolicy.resolveGlobalSyncChallenges` / `RestoreBypassProtectionResolver`.
   - Wire missing protection gates cleanly in `AmniShieldAdaptiveApp.kt`.
   - Transparently migrate any legacy plaintext `app_lock_custom_pin` to PBKDF2 `v3` on first read without locking out users.
   - Support asymmetric local strengthening (`allow_local_strengthening = true` default, or `false` read-only), offline 5-min Portal Guardian unlock vs. `strict_portal_only = true`, and clean local lock clearing on remote unpair / lifting strict mode.
3. **Live Hybrid Sync (Budget-Safe):**
   - Keep `RealtimeClient` subscribed with `id=eq.<deviceId>` **only in the foreground** (always tearing down on background/unmount).
   - Wire zero-payload FCM wake-up ping (`SYNC_POLICY_PING`, `playstore` flavor only; keep `fdroid` 100% FOSS) + `onResume()` / `SyncWorker` REST pulls + 1-tap **"Check Portal Status"** button on Portal-Guarded lock screens.

## Cross-Repo Tracking
- **Web Admin Console & Supabase Trigger/RPC (Pass 2):** `alhaq-studio/amnishield-site`
- **Browser Extension Parity (Pass 2):** `alhaq-studio/amnishield-extension`

## Hard Invariants
- Keep `applicationId = "com.alhaq.deenshield"` (namespace `com.alhaq.amnishield`).
- Keep `fdroid` 100% FOSS (zero GMS/Firebase/Play Billing); ViewModels strictly in `app/src/main/`.
- Zero UTF-8 emojis anywhere (`python3 ~/.agents/plugins/amni-ecosystem/hooks/scripts/verify_flavor_sources.py` must pass alongside zero-emoji checks).
