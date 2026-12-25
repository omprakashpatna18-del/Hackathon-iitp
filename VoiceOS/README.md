# Voice OS Android app

VoiceOS is an independent Kotlin/Jetpack Compose client for the Python backend in
`../mobilerun-agent`. It uses the backend's real `/health`, `/command`, `/confirm`,
`/cancel`, and `/ws/events` endpoints. The UI does not generate successful mock
backend responses or sample notifications.

## Requirements

- JDK 17
- Android SDK Platform 36 and Build Tools 36.0.0
- Android Gradle Plugin 8.13.2 (resolved by Gradle)
- Android device or emulator running Android 8.0 (API 26) or newer

## Build

From this directory, build the debug APK with:

```powershell
.\gradlew.bat :app:assembleDebug
```

The first build downloads the Gradle distribution and Maven dependencies. Android
Studio can also open this directory as a standalone Gradle project.

## Connect to the local backend

Start the backend from the repository root:

```powershell
cd ..\mobilerun-agent
.\.venv\Scripts\python.exe -m src.main --mode api --port 8000
```

The default debug URL is `http://127.0.0.1:8000`, intended for a USB-connected
device using ADB reverse:

```powershell
adb reverse tcp:8000 tcp:8000
cd ..\VoiceOS
.\gradlew.bat :app:assembleDebug
```

For an Android emulator, override it with `http://10.0.2.2:8000`:

```powershell
.\gradlew.bat :app:assembleDebug -PvoiceOsBackendUrl=http://10.0.2.2:8000
```

For a device on the same Wi-Fi network, use the computer's reachable LAN address:

```powershell
.\gradlew.bat :app:assembleDebug -PvoiceOsBackendUrl=http://192.168.1.20:8000
```

Replace the example address with the backend host's address. The debug manifest
allows cleartext HTTP for local development only; the main/release manifest does
not enable it. Do not send backend traffic over untrusted networks.

If the backend has `API_AUTH_TOKEN` configured, provide its matching value through
the `VOICEOS_API_TOKEN` environment variable before building the debug APK. The
token is not stored in source control; debug APKs containing it should be treated
as sensitive and must not be distributed. Release builds do not embed this token.
The current backend accepts WebSocket authentication only in the `token` query
parameter, so the event connection uses that supported mechanism; the app does not
log the URL or token. HTTP commands use the Bearer authorization header.

The backend does not return a confirmation-expiry timestamp. The 60-second sheet
timer is informational only and never confirms, cancels, or represents an
authoritative backend deadline. Event-stream failures reconnect automatically with
capped exponential backoff.

## Screens and security

- **Home:** live backend/device status, animated voice states, selectable
  Hindi/English input, text and quick-command entry, and spoken/displayed backend
  replies. On-device recognition is preferred where supported, with system
  recognition as a fallback.
- **Confirmation:** a 60-second countdown sheet appears for backend-pending actions.
  Only explicit Confirm or Cancel taps call the backend; the countdown never acts.
- **Notifications:** displays actual redacted `/ws/events` notifications, with a
  reply-by-voice action. The feed stays empty until the backend sends an event.
- **Security & Vault:** reports microphone, network, and event-stream status;
  Android `FLAG_SECURE` blocks screenshots and recent-app previews. Credential
  labels are stored locally and secret values are AES-GCM encrypted with an
  Android Keystore key. Secrets remain masked unless explicitly revealed and are
  hidden again when the screen loses focus.

The backend API does not expose a live PII-redaction status field, so the app
labels that protection as backend-managed instead of inventing a status.
