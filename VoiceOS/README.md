# Voice OS Android app

VoiceOS is a standalone Kotlin/Jetpack Compose client for the existing Python
backend in `../mobilerun-agent`. This release-hardening phase keeps that backend
as the source of command execution; it does not silently replace it with local
orchestration.

## Requirements

- JDK 17
- Android SDK Platform 36 and Build Tools 36.0.0
- Android device or emulator running Android 8.0 (API 26) or newer

## Build and tests

From `VoiceOS`:

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:lintDebug
.\gradlew.bat :app:assembleDebug
```

The debug APK is written to
`app/build/outputs/apk/debug/app-debug.apk`. Android Studio can also open this
directory as a standalone Gradle project.

## Development installation and backend

Start the backend from the repository root:

```powershell
cd ..\mobilerun-agent
.\.venv\Scripts\python.exe -m src.main --mode api --port 8000
```

For a USB-connected device, set up ADB reverse, build, and install:

```powershell
adb reverse tcp:8000 tcp:8000
cd ..\VoiceOS
.\gradlew.bat :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

The app requests microphone permission only after the user starts voice input.
An Android emulator can use `http://10.0.2.2:8000` by building with
`-PvoiceOsBackendUrl=http://10.0.2.2:8000`. A LAN device can use the computer's
reachable address. The debug manifest allows cleartext networking for local
development; the main and release manifests prohibit cleartext HTTP.

If the backend has `API_AUTH_TOKEN` configured, enter it in **Security & Vault**.
It is encrypted at rest with an Android Keystore AES-GCM key, masked in the UI,
and protected by device authentication. It is not embedded in either APK.
REST and WebSocket requests use the Bearer header. The Python WebSocket endpoint
accepts this header while retaining its old query-token form for compatibility.

## Release build and signing

Set a real HTTPS backend URL before producing a usable release:

```powershell
.\gradlew.bat :app:assembleRelease -PvoiceOsReleaseBackendUrl=https://your-backend.example
```

The default release URL is the reserved
`https://backend-not-configured.invalid`; release builds reject non-HTTPS URLs.
Without signing credentials Gradle creates
`app/build/outputs/apk/release/app-release-unsigned.apk`, which cannot be
installed as a normal release. To sign through Gradle, provide all four values
from a secure local environment (never commit a keystore or its passwords):

```powershell
$env:VOICEOS_RELEASE_STORE_FILE = "C:\secure\voiceos-release.jks"
$env:VOICEOS_RELEASE_STORE_PASSWORD = "<local keystore password>"
$env:VOICEOS_RELEASE_KEY_ALIAS = "<local key alias>"
$env:VOICEOS_RELEASE_KEY_PASSWORD = "<local key password>"
.\gradlew.bat :app:assembleRelease -PvoiceOsReleaseBackendUrl=https://your-backend.example
```

A signed release APK is output as
`app/build/outputs/apk/release/app-release.apk` and can be installed with:

```powershell
adb install -r .\app\build\outputs\apk\release\app-release.apk
```

## Security behavior

- `FLAG_SECURE` blocks screenshots and recent-app previews.
- Android app data backup and device-transfer restore are disabled so encrypted
  tokens and vault metadata are not copied to another device.
- The backend token and vault secrets are stored separately, encrypted with
  Android Keystore AES-GCM keys, and never written to logs or source.
- Device authentication is required before token changes and vault reveal,
  update, save, or delete actions. The in-memory auth session expires after
  60 seconds and when the app leaves the foreground.
- Vault secrets stay masked by default, auto-hide after 30 seconds, and are not
  added to API requests or sent to the Python backend/LLM.
- Notification summaries are already triaged by the backend; the app additionally
  masks common email, Indian mobile-number, and OTP patterns before display.
  Pattern masking is defense-in-depth, not a guarantee of complete PII detection.
- Sensitive backend actions remain pending until an explicit Confirm tap.
  Payment confirmations also require a separate acknowledgement. Cancel is
  explicit; timers never confirm or cancel. The backend does not expose an expiry
  timestamp, so its 60-second UI countdown is informational only.
- Voice recognition follows Android's runtime microphone permission. Voice
  capture and TTS stop when the app leaves the foreground.
- HTTP errors, malformed JSON, timeouts, and WebSocket failures are surfaced
  without logging tokens. WebSocket reconnection uses capped exponential backoff.

## Tests

Run the unit tests and Android lint with:

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:lintDebug
```

The unit tests cover REST payloads and auth failures, WebSocket events and
disconnection handling, reconnect backoff, notification masking, vault state and
timeout, confirmation/payment gates, voice state, and route configuration.

## Known limitations

- Commands, confirmation, and notifications still require the Python backend;
  standalone on-device orchestration is not implemented.
- No production backend URL or release signing key is supplied in this project.
- Recognition and speech synthesis depend on Android services and installed
  language data. Offline support is not claimed.
- Device-level biometric, microphone, TTS, and live-backend checks must be run on
  the target device before distribution. Unit tests do not certify device behavior.

See [ARCHITECTURE.md](./ARCHITECTURE.md) for the staged standalone migration plan.
