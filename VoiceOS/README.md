# Voice OS Android app

VoiceOS is an independent Kotlin/Jetpack Compose client for the Python backend in
`../mobilerun-agent`. It uses the backend's real `/health`, `/command`, `/confirm`,
and `/cancel` endpoints. The Phase 1 notifications screen is intentionally empty
until the WebSocket feed is implemented; there are no simulated backend responses.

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

The default debug URL is `http://10.0.2.2:8000` for an Android emulator. For a USB
device, set up ADB reverse and build with the host loopback URL:

```powershell
adb reverse tcp:8000 tcp:8000
cd ..\VoiceOS
.\gradlew.bat :app:assembleDebug -PvoiceOsBackendUrl=http://127.0.0.1:8000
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

## Phase 1 scope

- Home checks live backend health, accepts typed or speech-recognized commands,
  and displays actual backend replies.
- Confirmation actions call the backend's confirmation/cancel endpoints.
- Notification streaming and a credential vault are not implemented yet.
- Microphone access is requested at runtime when speech input is used.
