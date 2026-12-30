# F-Droid Publishing Guide - AmniShield

F-Droid is an independent repository of Free and Open Source Software (FOSS) for Android. AmniShield isolates all proprietary Google Play Services, Play Billing, Google Sign-In, and Firebase Messaging dependencies into the `playstore` flavor so the `fdroid` flavor builds as a pure FOSS release.

This guide outlines the verified prerequisites, current F-Droid readiness blockers, metadata recipe, submission workflow, and offline licensing flow.

---

## Prerequisites & Current Readiness Audit

Before submitting a Merge Request to `fdroiddata`, confirm each item below:

1. **License File (`LICENSE`):**
   - Verified present at repository root (`GNU General Public License v3.0`, SPDX `GPL-3.0-or-later` matching upstream GPLv3 code headers).
2. **Release Tag:**
   - F-Droid build servers compile directly from Git tags. `v0.5` (`versionCode 148`) is submitted in F-Droid MR `!47707` (do not move or delete `v0.5`); upcoming release `v0.5.1` (`versionCode 149`) will follow via tag:

   ```bash
   git tag -a v0.5.1 -m "Release v0.5.1"
   git push origin v0.5.1
   ```

3. **Fastlane Metadata (`fastlane/metadata/android/en-GB/`):**
   - Verified present: `title.txt`, `short_description.txt`, `full_description.txt`, `images/icon.png` (512x512 PNG), `images/phoneScreenshots/1.png`-`6.png`, and `changelogs/144.txt`-`149.txt`.
4. **Build-Hygiene Status (Completed in v0.5):**
   - Removed `org.gradle.toolchains.foojay-resolver-convention` from `settings.gradle.kts` and `api.foojay.io` download URLs from `gradle/gradle-daemon-jvm.properties` (`toolchainVersion=21`).
   - Added `dependenciesInfo { includeInApk = false; includeInBundle = false }` to `app/build.gradle.kts` for clean APK verification.
   - Broadened `.github/workflows/release.yml` tag trigger to match both `v*.*.*` and `v*.*` so pushing `v0.5` triggers the release workflow.
   - Note that `compileSdk = 37` / `Gradle 9.6.1` must be available in F-Droid's build image at review time.
   - `app/src/main/` and `app/src/fdroid/` contain **zero** `com.google.firebase`, `com.google.android.gms`, or `com.android.billingclient` imports (the only `com.google.android.gms` strings in `main/` are package-name exclusion entries in `FocusModeBlocker.kt` and `StatsAdaptiveScreen.kt`).
   - *Note on `AntiFeatures`:* Because the `fdroid` build supports optional user-initiated E2EE Cloud Sync against `supabase.co` and links externally to Stripe Checkout for Supporter Passes, F-Droid maintainers may evaluate whether `AntiFeatures: NonFreeNet` applies (even though offline standalone mode is the default and core blocking is 100% local).

---

## F-Droid Metadata Recipe (`com.alhaq.deenshield.yml`)

Save the following YAML snippet as `metadata/com.alhaq.deenshield.yml` inside your `fdroiddata` fork.

> **Note on Fastlane Delegation**: As per F-Droid maintainer policy, do NOT include `Summary`, `Description`, or `AutoName` in the `fdroiddata` YAML file. App text, icons, screenshots, and changelogs are pulled automatically from `fastlane/metadata/android/en-US/`.

```yaml
Categories:
  - Time Tracker
  - App Manager
License: GPL-3.0-or-later
AuthorName: Habib Mukhlis
SourceCode: https://github.com/alhaq-studio/amnishield-android
IssueTracker: https://github.com/alhaq-studio/amnishield-android/issues
Changelog: https://github.com/alhaq-studio/amnishield-android/blob/HEAD/CHANGELOG.md
Donate: https://alhaq.uk/support

RepoType: git
Repo: https://github.com/alhaq-studio/amnishield-android.git

Builds:
  - versionName: '0.5'
    versionCode: 148
    commit: v0.5
    subdir: app
    rm:
      - app/playstore-dependencies.gradle.kts
      - app/src/playstore
    gradle:
      - fdroid

AutoUpdateMode: Version %v
UpdateCheckMode: Tags
CurrentVersion: '0.5'
CurrentVersionCode: 148
```

> Using `gradle: [fdroid]` tells `fdroidserver` to invoke `:app:assembleFdroidRelease` directly, which also triggers `isFdroidBuild = true` in `app/build.gradle.kts` so Google Services and `playstore-dependencies.gradle.kts` are excluded automatically. Once `v0.5.1` (`versionCode 149`) is tagged, `AutoUpdateMode` / `UpdateCheckMode: Tags` will pick it up automatically.

---

## Step-by-Step Submission Workflow

F-Droid is managed via the [fdroiddata](https://gitlab.com/fdroid/fdroiddata) repository on GitLab.

### Step 1: Fork and Clone the F-Droid Data Repo

1. Go to [gitlab.com/fdroid/fdroiddata](https://gitlab.com/fdroid/fdroiddata) and click **Fork**.
2. Clone your fork locally:

   ```bash
   git clone https://gitlab.com/habibmukhlis/fdroiddata.git
   cd fdroiddata
   ```

### Step 2: Add Your App's Metadata File

1. Create `metadata/com.alhaq.deenshield.yml` inside the `fdroiddata` repo.
2. Paste the YAML configuration above into it.

### Step 3: Test the Build Locally (Recommended)

Verify metadata parsing and the release build with `fdroidserver`:

```bash
fdroid readmeta
fdroid build --verbose com.alhaq.deenshield:148
```

### Step 4: Submit a Merge Request

1. Commit and push the metadata file to your GitLab fork:

   ```bash
   git checkout -b add-amnishield
   git add metadata/com.alhaq.deenshield.yml
   git commit -m "Add AmniShield (com.alhaq.deenshield)"
   git push origin add-amnishield
   ```

2. Open a **Merge Request** on the upstream GitLab repo ([fdroid/fdroiddata](https://gitlab.com/fdroid/fdroiddata)).
3. F-Droid maintainers will review the submission, run automated checks, and merge once approved.

---

## F-Droid Monetization & Offline License Verification

F-Droid strictly forbids proprietary in-app billing libraries (such as Google Play Billing). For `fdroid` builds, AmniShield uses an **external Stripe checkout + offline ECDSA cryptographic license model**:

### How It Works (Verified Against Codebase)

1. **Exclusion of Play Billing:** The `fdroid` flavor sets `IS_PLAYSTORE = false`, excludes `app/playstore-dependencies.gradle.kts`, and skips Google Services tasks.
2. **External Checkout (Stripe):** Users who choose to purchase an optional Supporter Pass do so externally via our Stripe Checkout flow (`supabase/functions/stripe-checkout/index.ts`).
3. **Webhook Signature & ECDSA Signing:** Stripe fires a webhook to `supabase/functions/stripe-webhook/index.ts`. The Edge Function verifies `stripe-signature` via `stripe.webhooks.constructEventAsync`, updates `profiles.license_key`, and signs the payload with our server-side **ECDSA Private Key (NIST P-256)**.
4. **Key Delivery:** The signed key is formatted as `Base64(Payload).Base64(Signature)` and delivered by email via Resend (when `RESEND_API_KEY` is configured) as well as displayed in the account portal (`app.amnishield.com`) with an `amnishield://activate?key=...` deep link.
5. **100% Offline Validation (`LicenseValidator.kt`):** The user pastes the license key in **Profile** (`ProfileScreen.kt` -> Redeem Supporter License Key) or **Onboarding Step 6**. `LicenseValidator.verifyLicense()` decodes the Base64 payload, checks `payload.version` against its embedded X.509 NIST P-256 `KEYRING`, and verifies the `SHA256withECDSA` signature completely offline with zero network requests.
