# Android Google Play Release & 14-Day Closed Testing Runbook

This guide covers end-to-end packaging, signing, and Google Play Console submission for **PocketIon** (`com.thousandtimes.pocketion`).

---

## 1. Pre-Release Baseline

SDK versions, R8/ProGuard config, adaptive icons, and release signing hooks are maintained directly in `apps/android/app/build.gradle.kts`. Before submitting to Google Play, confirm `scripts/verify-android-16kb.py` passes, upload `docs/store/google-play/ic_play_store_512.png`, and publish root `PRIVACY.md`.

---

## 2. Generate Your Upload Keystore (One-Time Setup)

Keep your Upload Keystore safely backed up offline (never commit `.jks` or `keystore.properties` to Git):

```bash
keytool -genkeypair -v \
  -keystore apps/android/pocketion-upload.jks \
  -alias pocketion-upload \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000
```

### Option A: Local Signed `.aab` Build

1. Copy the template:
   ```bash
   cp apps/android/keystore.properties.example apps/android/keystore.properties
   ```
2. Fill in `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.
3. Build the signed Play Store `.aab` and verify 16 KB alignment:
   ```bash
   ./gradlew :apps:android:app:bundleRelease :apps:android:app:assembleRelease \
     -PPOCKETION_VERSION_CODE=1 \
     -PPOCKETION_VERSION_NAME=0.0.1 \
     --no-daemon
   python3 scripts/verify-android-16kb.py \
     apps/android/app/build/outputs/bundle/release/app-release.aab \
     apps/android/app/build/outputs/apk/release/app-release.apk
   ```
   Outputs:
   - Play Console bundle: `apps/android/app/build/outputs/bundle/release/app-release.aab`
   - Direct/GitHub APK: `apps/android/app/build/outputs/apk/release/app-release.apk`
   - R8 deobfuscation mapping (upload to Play Console for crash symbolication): `apps/android/app/build/outputs/mapping/release/mapping.txt`

### Option B: GitHub Actions Dual Release & Google Play Auto-Upload (`.github/workflows/android-release.yml`)

One release pipeline produces **both** your **GitHub Releases sideload APK** (Obtainium-compatible) and automatically uploads your signed **Google Play `.aab`** + R8 `mapping.txt` via pinned `r0adkll/upload-google-play`:

1. Encode your `.jks` to Base64:
   ```bash
   base64 -i apps/android/pocketion-upload.jks | pbcopy   # Linux: base64 -w 0 apps/android/pocketion-upload.jks
   ```
2. Create a Google Play Service Account (one-time):
   - In **Google Cloud Console**, enable **Google Play Android Developer API**.
   - Under **IAM & Admin → Service Accounts**, create a service account (no GCP IAM roles needed) and generate a **JSON key**.
   - In **Google Play Console → Users and permissions → Invite new users**, add the service account email, restrict **App permissions** strictly to **PocketIon** (`com.thousandtimes.pocketion`), and grant `View app information and download bulk reports`, `Release to testing tracks`, `Manage testing tracks and edit tester lists`, and (when ready for production) `Release apps to production, exclude devices, and use Play App Signing`.
3. Create a GitHub Environment named **`android-production`** (`Settings → Environments`, matching `ios-production`) and add five secrets (repository secrets also work as fallback):
   - `ANDROID_KEYSTORE_BASE64` — Base64 string of `pocketion-upload.jks`
   - `ANDROID_KEYSTORE_PASSWORD` — Keystore password
   - `ANDROID_KEY_ALIAS` — `pocketion-upload`
   - `ANDROID_KEY_PASSWORD` — Key password
   - `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON` — Full JSON contents of the Google Play service account key
4. **One-time Play Console bootstrap:** Before the very first API upload, Google Play requires uploading the initial signed `.aab` manually once in Play Console (for example to **Internal testing**) to initialize **Play App Signing**. You can build that first signed `.aab` locally (Option A) or via `workflow_dispatch` with `publish_github_release = true` and `upload_google_play = false`.
5. Trigger a release in either way:
   - **Tag Push (Default — GitHub Releases + Google Play `internal`):**
     ```bash
     git tag v0.0.1 && git push origin v0.0.1
     ```
     Publishes `pocketion-android-v0.0.1-vc<N>-signed.apk` + `SHA256SUMS.txt` to **GitHub Releases**, uploads the `.aab` + `mapping.txt` to workflow artifacts, and automatically uploads to Google Play **`internal`** track for instant smoke testing without queuing Play Review.
   - **Manual Run (`Actions → Android Release Packaging & Google Play Upload → Run workflow`):**
     - Leave `publish_github_release = false` and `upload_google_play = false` for an unsigned dry-run build (no `android-production` secrets required).
     - Toggle `upload_google_play = true` and pick `play_track` (`internal` / `alpha` / `beta` / `production`) plus `play_release_status` (`completed`, or `draft` while the Play Console app is still in initial Draft state).
     - To start or update the 14-day Closed Testing gate, either dispatch with `play_track = alpha` or click **Promote release → Closed testing** on a verified `internal` build directly inside Google Play Console.

> **Seamless GitHub Releases ↔ Google Play Upgrade Tip (Play App Signing):**
> When enrolling in **Google Play App Signing** for the first time, if you want users who sideloaded from GitHub Releases to upgrade in-place from Google Play without uninstalling first, choose **"Export and upload a key from Java keystore"** (using Google's `pepk.jar`) to upload your existing keystore as the App Signing Key, or note in GitHub Releases that switching to Play Store requires a one-time reinstall. Also remember: once your Google Play Console personal account is verified, registering `com.thousandtimes.pocketion` there covers Google's 2027 global Android Developer Verification requirement for sideloaded APKs too.

---

## 3. Publish Privacy Policy URL via GitHub Pages (Free HTTPS)

1. In GitHub repo **Settings → Pages**, set Source to **GitHub Actions** (deployed by `.github/workflows/pages.yml` from `site/`).
2. Your HTTPS Privacy Policy URL becomes:
   - `https://venciallee.github.io/PocketIon/privacy.html` (or `https://github.com/venciallee/PocketIon/blob/main/PRIVACY.md`).

---

## 4. Google Play Console Submission Checklist

### A. Store Listing (Trademark-Safe Naming)
- **App Name (≤30 chars):** `PocketIon` (or `PocketIon: Companion`)
- **Short Description (≤80 chars):** `Independent companion to monitor and approve Antigravity AI agents on mobile.`
- **Full Description Opening Disclaimer:** Clearly state that PocketIon is an independent, unofficial open-source companion app not affiliated with or endorsed by Google LLC.
- **Hi-Res Icon:** Upload `docs/store/google-play/ic_play_store_512.png`.
- **Feature Graphic:** Create a `1024×500 PNG` dark obsidian banner (`#090A0D` + `#8EB4FF` accent).
- **Phone Screenshots:** Capture 4–8 portrait screenshots from a physical Android device or from `apps/android/app/build/outputs/android_ue/` (UE01 Home, UE07 Chat, UE10 Structured Question, UE11 Plan Review, UE12 Diff Review, UE15 Settings).

### B. App Content Forms (Exact Answers)

1. **Privacy Policy:** Paste your `PRIVACY.md` HTTPS URL.
2. **App Access (Critical — Reviewers Have No Paired PC!):**
   - Select **"All or some functionality is restricted"** → Add instruction:
     > **Name:** Offline Interactive Demo Mode  
     > **Instructions:** Launch the app, tap **"Get Started"**, and choose **"Try Offline Demo"** in the Connect sheet. No desktop host, account, or credentials are required. You can browse sample projects and conversations, open the sidebar drawer, inspect live chat steps, submit structured question replies, review implementation plans and line-level code diffs, toggle Automations, and adjust theme/language settings. Tap **"Exit Demo & Pair"** in Settings at any time to return to host pairing.
3. **Ads:** `No, my app does not contain ads`.
4. **Data Safety:**
   - Does your app collect or share any of the required user data types? → **No** (no developer-operated backend; all connections go strictly to the user's own paired endpoint; credentials stay on-device in encrypted Keystore/Tink).
5. **Foreground Service Permissions (`FOREGROUND_SERVICE_DATA_SYNC`):**
   - **Declared Service:** `AgentProgressForegroundService`
   - **Core Justification:** Keeps the user-initiated real-time agent stream synchronized and surfaces Android 16 Live Update / ongoing progress notifications with interactive Approve / Deny gates while the app is backgrounded. Deferring with `WorkManager` causes users to miss time-sensitive terminal execution approval prompts.
   - **Demo Video (Unlisted YouTube, ~30s):** Record screen showing: (1) Launch PocketIon → enter Demo Mode or paired session, (2) send a prompt / start agent run, (3) press Home to background the app, (4) pull down notification shade showing the active progress notification & quick actions, (5) tap notification to return to the active chat.

### C. Personal Account 14-Day Closed Testing Gate
1. Create a **Closed testing** track (e.g. `Closed Beta`), upload the signed `.aab` + `mapping.txt`, and select **Google Play App Signing**.
2. Invite **15–20 testers** via Email list or Google Group (Google requires **≥12 opted-in testers continuously for 14 consecutive days** — having a buffer prevents accidental drop-offs).
3. During the 14 days, publish at least 1–2 small feedback-driven updates and document fixes for the Production Access questionnaire.
4. After Day 14 clears, click **Apply for production** and submit your testing summary.
