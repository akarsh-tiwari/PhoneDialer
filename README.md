# PhoneDialer — Google Pixel-Style Dialer (Kotlin + Jetpack Compose + Material 3)

A native Android Phone / Dialer application inspired by **Google Phone (Pixel Dialer)** built with **Kotlin**, **Jetpack Compose**, and **Material 3 (Material You)**, featuring Android-compliant call recording wherever the platform permits it.

## Features

- **Google Pixel Material 3 / Material You UI**:
  - Dynamic Material You colors (Android 12+) with Google Phone Blue fallback, Light & Dark modes
  - Top pill Search Bar filtering contacts and call history in real time
  - 3-tab Bottom Navigation: **Favorites** (Starred grid + Frequents), **Recents** (`All`, `Missed`, `Recorded` filter chips + expandable actions), and **Contacts** (A–Z section headers, "Create new contact", Contact Details bottom sheet with Favorite star/unstar & Edit)
  - Floating **T9 Dialpad** bottom sheet with live T9 contact matching, DTMF tones, haptic feedback, and quick "Create new contact" / "Send a message" actions
- **Full Default Phone App (`InCallService`)**:
  - Pixel-style full-screen **In-Call UI** supporting lock-screen display
  - Pulsing incoming call animation with Answer / Decline controls
  - Active call panel: **Keypad (DTMF)**, **Mute**, **Speaker / Bluetooth / Headset Audio Route Picker**, **Hold / Resume**, **Record Start/Stop**, and **End Call**
  - **Proximity sensor** automatic screen-off during earpiece calls
  - **Ongoing call notification** to return to the active call screen anytime
- **Android-Compliant Call Recording**:
  - Uses standard Android `MediaRecorder` APIs (`VOICE_COMMUNICATION` with `MIC` fallback) — no Accessibility workarounds or privacy bypasses
  - Visible in-call `Recording 00:00` status badge + Start/Stop controls + transparent foreground notification
  - Optional Auto-Record settings: Off, All Calls, Unknown Numbers, or Selected Contacts
  - Built-in **Call Recordings** player with seekbar, Rename, Share (`FileProvider`), and Delete (`.m4a` AAC saved locally)

---

## How to Build the APK

### Option 1: Android Studio (Recommended)
1. Copy the `PhoneDialer` folder to your PC/Mac.
2. Open **Android Studio (Ladybug 2024.2+)** → **File → Open** → select `PhoneDialer`.
3. Let Gradle sync (JDK 17, Gradle 8.9, AGP 8.7.2, Kotlin 2.0.21, Compile SDK 35).
4. Click **Build → Build Bundle(s) / APK(s) → Build APK(s)** (or Run directly on your connected Android device).

### Option 2: GitHub Actions (Build APK in the Cloud — No PC Required)
1. Push the `PhoneDialer` folder to a GitHub repository.
2. Open the **Actions** tab → select **Build Debug APK** → click **Run workflow**.
3. Download the generated `PhoneDialer-debug-apk` artifact and install `app-debug.apk` on your Android device.

---

## Setup on Your Android Device

1. Open **Phone** and grant Phone, Contacts, Call Logs, Microphone, and Notification permissions.
2. Tap **"Set default"** on the top banner (or go to **3-dot menu → Settings → Set as Default Phone App**) so Android routes incoming and outgoing calls through the custom in-call screen.
3. Configure **Call Recording Automation** and **Audio Source** in **Settings** as needed.

> **Platform & Legal Note**: On non-root Android 10+ devices, Android restricts direct capture of the remote voice line (`VOICE_CALL`) to system apps; standard user-app recording uses `VOICE_COMMUNICATION` / `MIC` as permitted by the OS. Users are responsible for complying with applicable local call recording laws.
