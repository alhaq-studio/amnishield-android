# Privacy Policy for AmniShield

**Last Updated: 2026-12-18**

## 1. Introduction

Welcome to AmniShield ("we," "our," "us"). We are committed to protecting your privacy and providing a transparent understanding of how we handle your data. AmniShield is designed with a "privacy-first" approach. Our core mission is to help you build healthier digital habits, and that includes respecting your personal information.

This Privacy Policy explains what information we collect, how we use it, and your choices regarding your information. The fundamental principle of AmniShield is that **all sensitive data processing happens entirely on your device.** We do not have servers that collect your personal activity data.

## 2. Information We Collect

To provide our features, AmniShield collects information in the following ways:

### a. Information You Provide to Us

* **Account Information:** Core blocking and Always-On Shields work 100% offline without an account. If you optionally sign in (for example via Supabase email OTP or Google Sign-In in Play Store builds), we receive minimal account metadata (such as your email address and user ID) solely for authentication, Supporter Pass / Community Access Program entitlement verification, and optional opt-in E2EE Cloud Rule Sync.
* **Configuration Data:** You provide us with your preferences and settings, such as lists of blocked applications, blocked websites, blocked keywords, Always-On Shields, focus mode configurations, and other settings you configure within the app. This data is stored locally on your device unless you explicitly opt in to E2EE Cloud Rule Sync (`policy_v2` records encrypted client-side with AES-256-GCM before upload).
* **Schedule and Limit Rules:** App block schedules, grouped unified schedules, and app launch-limit rules are stored locally on your device to enforce your selected controls, and are only synced off-device as client-side E2EE envelopes if you opt in to Cloud Rule Sync.
* **Installed Launchable App Inventory (Opt-In Cloud Sync Only):** If you opt in to Cloud Rule Sync, AmniShield can upload an E2EE-encrypted list of launchable app package names and labels (`device_inventory`, key `apps:$deviceId`) so you can manage rules from your own paired web console. This is never sent in offline standalone mode.
* **Offline Domain Blocklists (`DomainBlocklistEngine`):** Built-in adult and gambling category blocklists (`adult_domains.gz` and `gambling_domains.gz`) are evaluated 100% on-device using sorted 64-bit FNV-1a hashes. Your browsing URLs are never sent to external servers.

### b. Information Collected Automatically Through App Usage

This is the most sensitive category of data, and we want to be exceptionally clear about it. To perform its functions, AmniShield uses Android's Accessibility Services and other permissions. This data is **processed exclusively on your device** and is **never transmitted to our servers or any third party** (the only optional data leaving your device is E2EE-encrypted rule/inventory sync if you explicitly enable Cloud Rule Sync).

* **Application Usage Data:**
  * We monitor the applications you use (`packageName`) to enforce your app blocking and focus mode rules.
  * We use Android's `UsageStatsManager` API to gather aggregated screen time for different apps to display usage statistics to you within the app.
  * **On-Device Focus Advisor (`FocusHabitAdvisor`):** Locally evaluates aggregated daily screen time, launch frequency, short-form consumption, and top web domains to suggest optional 1-tap block rules. Runs 100% on-device with zero network calls.
  * **Accessibility Service Watchdog (`AccessibilityWatchdogWorker`):** Runs a periodic local `WorkManager` check (every 15 minutes) to notify you if Accessibility protection is turned off after onboarding.
* **On-Screen Content (for Keyword and Wellbeing Features):**
  * **Keyword Blocker:** The Accessibility Service analyzes text appearing on your screen in real-time to identify and block keywords that you have defined.
  * **Crucially, all this analysis happens locally.** The text from other apps never leaves your device.
* **Crash Logs and Error Reports:** The application generates logs when it crashes or encounters errors. These logs contain:
  * Device information (manufacturer, model, Android version)
  * App version and error details
  * System memory usage
  * Stack trace information
  * **No sensitive data:** No app content, keywords, or personal information are included in crash logs.
  * These logs are stored **locally on your device only**.
  * We only have access to this information if you **explicitly choose** to share it with us via the "Export Report" feature.
* **User Feedback:** When you submit optional feedback after a crash, you can include:
  * Your description of what happened
  * Your email address (optional, for follow-up)
  * App rating (1-5 stars)
  * This data is stored **locally on your device only** until you explicitly share it.

## 3. Justification for Permissions

We require certain permissions to provide the features of AmniShield. Here is a detailed explanation of why we need each of the key permissions:

* **Accessibility Service:** This is the core permission that allows AmniShield to function. We use it to:
  * Detect the app you are currently using to enforce app blocking and focus mode.
  * Read the text on your screen to identify and block keywords.
  * **We do not log or store any of this data.** It is processed in real-time on your device and then discarded.
* **Package Usage Stats:** This permission allows us to access your app usage history. We use this to:
  * Show you detailed statistics about your app usage.
  * **This data is stored locally on your device and is not transmitted to our servers.**
* **System Alert Window (Overlay):** This permission allows us to display content over other apps. We use this to:
  * Display the warning screen when a blocked app or view is accessed.
* **Device Administrator:** This permission is optional and is only required for the Anti-Uninstall feature. It allows us to:
  * Prevent the app from being uninstalled without your permission.
  * **This permission does not give us access to any of your personal data.**
* **Camera (`CAMERA`):** This permission is optional and is only used strictly on-device (via ZXing) to scan QR codes or barcodes for registering or unlocking QR-locked shields and block rules. No photos or video are ever saved or transmitted.
* **Exact Alarms (`SCHEDULE_EXACT_ALARM`) & Battery Optimization (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`):** Used locally to trigger scheduled blocks on time and keep protection services reliable across device sleep states.
* **Do Not Disturb Access (`ACCESS_NOTIFICATION_POLICY`):** Optional permission used locally when you enable Focus Mode Do Not Disturb automation.
* **POST_NOTIFICATIONS (Android 13+):** Used to deliver reminders, alerts, and reports that you enable.
* **RECEIVE_BOOT_COMPLETED:** Used to restore enabled protections and schedules after device restart.
* **QUERY_ALL_PACKAGES:** Used to detect installed apps for app-blocking setup, category filtering, and auto-block behavior for newly installed apps.
* **INTERNET:** Used for optional authentication (Supabase email OTP / Google Sign-In), optional opt-in E2EE Cloud Rule Sync, Play Billing or offline-verifiable Supporter Pass activation, Community Access entitlement checks, and user-initiated feedback/report sharing. In the `playstore` flavor only, Firebase Cloud Messaging (`CloudSyncPushService`) may be used to wake opt-in cloud sync; the `fdroid` flavor contains zero Google or Firebase SDKs.

## 4. How We Use Your Information

We use the information we collect solely to provide and improve the functionality of the AmniShield app.

* **To Provide Core Features:** Your configuration data and the data from the Accessibility Service are used to make the app, view, and keyword blockers work as you've configured them.
* **To Enforce Scheduled Controls:** Locally stored schedule and launch-limit data are used to apply time-based blocking, feature toggles, and grouped management actions you configure.
* **To Display Your Stats:** App usage data is used to generate the charts and statistics you see on the "Stats" screen.
* **To Authenticate and Manage Your Account:** Your Google Account information is used to sign you in and verify your premium status.
* **To Maintain Reliability:** Local diagnostics support troubleshooting when you choose to export reports.
* **To Run Protection Workflows:** Boot restore, install-event auto protection, widgets, and reminders use local settings stored on your device.
* **To Improve the App:** Anonymized crash logs, which you voluntarily share, help us diagnose and fix bugs.

## 5. How We Do NOT Use Your Information (On-Device Processing)

To reiterate and emphasize our commitment to your privacy:

* We **DO NOT** transmit your app usage history, blocked keywords, or any on-screen content to our servers. (If you explicitly opt in to Cloud Rule Sync, only client-side E2EE-encrypted rules and launchable app inventory are uploaded to Supabase.)
* We **DO NOT** sell or share your personal data with third-party advertisers or data brokers.
* We **DO NOT** have the ability to remotely view your screen or access your personal files.

## 6. Data Sharing and Third Parties

AmniShield is designed to minimize data sharing. We do not share your personal information, except in the limited circumstances described below:

* **Google Sign-In & Supabase Auth:** If you choose to sign in, authentication is handled via Google (in Play Store builds, subject to Google's Privacy Policy) or Supabase email OTP. We only store minimal account metadata needed to verify your identity and Supporter Pass / Community Access status.
* **Google Play Billing & Stripe:** If you purchase a Supporter Pass via the Play Store flavor, billing is processed by Google Play. For F-Droid / direct FOSS builds, Stripe Checkout may be used to issue offline-verifiable NIST P-256 ECDSA license keys. We do not collect or store your payment card information.
* **Firebase Cloud Messaging (`playstore` flavor only):** Play Store builds include `CloudSyncPushService` to wake optional opt-in cloud sync. The `fdroid` build contains zero proprietary Google or Firebase SDKs.
* **Legal Requirements:** We may disclose information if required to do so by law or in the good faith belief that such action is necessary to comply with a legal obligation.

## 7. Data Retention and Deletion

All your personal configuration and usage data is stored locally on your device's internal storage (unless you explicitly opt in to E2EE Cloud Rule Sync). This data is retained as long as you have the AmniShield app installed.

You have full control over your data. You can delete your data in three ways:

1. **Clearing App Data:** You can go to your device's Settings -> Apps -> AmniShield -> Storage and tap "Clear Data." This will permanently delete all local data associated with the app.
2. **Uninstalling the App:** Uninstalling the AmniShield application will remove the app and all of its local data from your device.
3. **Deleting Your Cloud Account & Synced Records:** If you created an optional account or used E2EE Cloud Rule Sync, you can delete your account and synced cloud data from **Profile -> Delete Account** (`POST /functions/v1/delete-account`) or via <https://amnishield.com/legal/delete-account/> (active recurring subscriptions must be cancelled first).

## 8. Error Reporting and Feedback Control

We give you complete control over error reporting and feedback:

**By Default:**

* Crash logs and error reports are **stored locally on your device only**
* We never automatically send them to our servers
* We never share them with third parties without your permission

**Your Choices:**

* **Enable/Disable Crash Reporting:** Toggle in Settings → Error Reporting
* **Enable/Disable Feedback Collection:** Toggle in Settings → Error Reporting
* **View Your Data:** See exactly what's stored locally in Settings → Error Reporting
* **Export Your Data:** Share crash logs and feedback via email or other apps (one tap)
* **Delete Your Data:** Permanently delete all error logs and feedback with one tap

**When You Choose to Share:**

* You can export all error data as a single text file
* You choose which app to use (email, cloud storage, messaging, etc.)
* The report includes crash logs, diagnostics, and any feedback you submitted
* You can manually add or modify recipient addresses before sending
* Our support team emails (<support@alhaq.uk> and <alhaq.dst@gmail.com>) are pre-filled as CC recipients for convenience

## 9. Your Rights and Choices

You have the following rights regarding your information:

* **Access and Modify:** You can access and modify your configuration data at any time within the app's settings.
* **Access Error Data:** View all crash logs and feedback stored on your device anytime
* **Disable Permissions:** You can disable the Accessibility Service or other permissions for AmniShield at any time through your device's settings. Please note that doing so will cause the core features of the app to stop working.
* **Opt-out of Account Sync:** You can use the app offline without signing in (Google Sign-In or Supabase email OTP), though optional cloud sync and certain supporter features may require it.

## 10. Security

We take reasonable measures to protect the information stored locally on your device. The app is built on standard Android platform security features. However, no method of electronic storage is 100% secure, especially as the data resides on your personal device, the security of which is outside our control.

## 11. Children's Privacy

AmniShield is not intended for use by children under the age of 13 (or the relevant age in your jurisdiction). We do not knowingly collect personal information from children.

## 12. Changes to This Privacy Policy

We may update our Privacy Policy from time to time. We will notify you of any changes by posting the new Privacy Policy within the app and updating the "Last Updated" date. You are advised to review this Privacy Policy periodically for any changes.

## 13. Contact Us

If you have any questions or concerns about this Privacy Policy, please contact us at:
**<support@alhaq.uk>**
