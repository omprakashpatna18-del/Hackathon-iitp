# Phone OS Voice — Kotlin Android App (`voiceos-app`)

Zero-ADB, Jetpack Compose Android app with an **AirPods-style floating voice bubble & popup**, full OS event hooks, and seamless integration with `mobilerun-agent` backend v0.3.0.

## Features Included
* **AirPods-Style Floating Bubble & Popup (`OverlayBubbleService`):** Draggable glowing voice bubble over any app that expands with a spring bounce animation into a glassmorphic dark prompt card with Voice Orb, Speak button, and Confirm/Cancel controls.
* **Zero-ADB `VoiceOsAccessibilityService`:** UI tree extraction (with on-device `isPassword -> "***"` masking), API 30+ compressed JPEG screenshots, `FLAG_SECURE` detection, `ACTION_CLICK` → `dispatchGesture` fallback, swipe, text input, app launch, and deep links.
* **Instant OS Fast-Paths:** `VoiceOsNotificationListener` (`RemoteInput` inline quick-reply), `TelecomManager` `acceptRingingCall()` / `endCall()`, `CalendarContract` `ContentObserver` 24h sync, Battery & Network monitors, and Flashlight/Volume controls.
* **5 Accessible Compose Screens:** Voice Home, Proactive Insights (Scam warnings / Call Answer / Approve / Dismiss), Live Context, Settings & Permissions, and 60s Payment Confirmation Sheet.

## How to Build & Install
1. Open `voiceos-app/` in **Android Studio** (or install JDK 17 + Android SDK CLI).
2. Connect your phone (`RZCW91KZ51N`) and run:
   * Over USB: `adb reverse tcp:8000 tcp:8000` (uses default `http://127.0.0.1:8000`)
   * Over Wi-Fi: set **PC Backend URL** in app Settings to `http://<PC_LAN_IP>:8000`
3. Start the backend:
   ```powershell
   cd mobilerun-agent
   .venv\Scripts\python.exe -m src.main --mode api --host 0.0.0.0 --port 8000
   ```
4. In the app's **Settings** tab, tap the 4 permission buttons:
   * Accessibility Control · Notification Access · AirPods Floating Bubble Overlay · Battery Unrestricted.
