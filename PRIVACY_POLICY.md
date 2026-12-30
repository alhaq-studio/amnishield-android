# Privacy Policy for AmniShield

**Effective Date: 2026-12-26** · **Version: 2.3 (Offline-First, Optional Cloud Sync & Shared Al-Haq Account)**

> **Canonical public version:** [https://amnishield.com/legal/privacy/](https://amnishield.com/legal/privacy/)
> This file is a concise repository pointer kept in sync with the canonical public Privacy Policy hosted at `amnishield.com/legal/privacy/`.

## Summary

- **Data Controller:** Habibur Rahman Mukhlis, an independent UK developer operating as Al-Haq Studio — `support@alhaq.uk`.
- **Mode Depends on Onboarding Selection:** Whether AmniShield runs in **Local / Private** (100% offline, zero background network calls, pre-selected) or **Cloud Connected** mode depends on your selection during onboarding. You can switch anytime in **Settings > Profile**.
- **On-Device Processing:** App blocking, keyword filtering, website blocking, screen time analytics, and focus schedules run strictly on your device. Usage stats, browsing history, and screen content never leave your hardware.
- **Optional Network Connections & Push Messaging:**
  - **"Our Journey & Founders":** Stays offline until you tap **Refresh** to download the public list of founding supporters from Supabase (no user data is sent; the server sees your IP address as with any website).
  - **Cloud Connected Mode (Opt-In):** Requires explicit opt-in after an in-app disclosure and syncs only end-to-end encrypted blocking rules, schedules, and focus settings.
  - **Firebase Cloud Messaging (Google Play Flavor Only):** In the Google Play build, Firebase Cloud Messaging (FCM) is used solely to deliver optional cloud-sync wakeups and account notifications via device registration tokens when Cloud Connected mode is enabled. The F-Droid (FOSS) flavor excludes Firebase and all Google Play Services SDKs entirely.
  - **Supporter Pass Checkout:** Strictly user-initiated; opens Stripe Checkout via Supabase (falling back to `amnishield.com`).
- **2-Tier Shared Al-Haq Account Deletion:**
  - **App-Scoped Deletion (Inside AmniShield):** Deleting your account from within AmniShield permanently purges all AmniShield cloud data (sync records, encrypted vault, policies, paired devices, license activations, community access requests, feedback, and AmniShield-specific profile fields). If your shared **Al-Haq Account** has active sub-profiles in other Al-Haq apps (such as AmniQuest), the underlying shared Al-Haq Account is preserved so your other apps remain unaffected; if no other app sub-profile exists, the authentication account is permanently deleted as well.
  - **Global Al-Haq Account Deletion:** To permanently delete your entire shared Al-Haq Account and all data across every Al-Haq app at once, visit [https://account.alhaq.uk](https://account.alhaq.uk).
  - Active database records are erased immediately; encrypted cold backups rotate within 30 days. Statutory tax/invoice records retained by Stripe or required by law are excluded under GDPR Article 17(3)(b).
- **Rights & Transfers:** See the canonical policy at [https://amnishield.com/legal/privacy/](https://amnishield.com/legal/privacy/) for full GDPR / UK Data Protection Act 2018 lawful bases, international transfer safeguards (SCCs / UK IDTA), data subject rights, and UK ICO / EU supervisory authority complaint details.
