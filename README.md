# Phone OS for Voice

An **AI Accessibility Layer for Android** that turns any phone into a hands-free, voice-first assistant — designed for elderly, less tech-savvy, and specially-abled users.

Users speak naturally in **Hindi, Hinglish, regional dialects, or English**, and **Voice OS** understands intent, chats normally or automates apps **wirelessly with Zero ADB**, keeps speaking back in natural **Gemini Neural Voice**, and always pauses safely before payments, PIN pads, or high-risk actions.

---

## Architecture

```mermaid
flowchart LR
    U["User (Voice / Hindi / Hinglish / English)"] <--> GL["Gemini Live Wireless\n(scripts/gemini_live_wireless.py)"]
    GL <-->|"/command, /confirm, /cancel\n/interrupt, /queue, /screen"| API["FastAPI Backend\n(mobilerun-agent, :8000)"]
    API <-->|"Gemini 2.5 Flash\nIntent + Adaptive Vision"| AI["Gemini API"]
    API <-->|"/tts (24kHz WAV)\nGemini Neural TTS"| APP["VoiceOS Android App\n(voiceos-app)"]
    API <-->|"WS /ws/device\n(Zero-ADB Control & Screens)"| APP
    API <-->|"WS /ws/events & SSE\n(Insights & Status)"| APP
    API -->|"ADB Fallback\n(mobilerun + portal)"| PHONE["Android Phone"]
```

---

## Repository Structure

| Path | Description |
|---|---|
| `mobilerun-agent/` | Python 3.12 FastAPI backend, Gemini orchestration, Zero-ADB `/ws/device` operator, Gemini Live voice scripts, SQLite memory & guardrails |
| `voiceos-app/` | Kotlin + Jetpack Compose Android companion app (`AccessibilityService`, `NotificationListenerService`, `OverlayBubbleService`, Gemini Neural TTS `MediaPlayer`) |
| `.github/workflows/build-apk.yml` | Cloud APK builder (JDK 17 + Gradle 8.9) publishing `app-debug.apk` to the `latest` GitHub Release |
| `PROJECT_REPORT.md` | 12-slide chronological pitch deck outline (problem statement → architecture → demo → future scope) |
| `mobilerun-agent/ZERO_ADB_PROTOCOL.md` | Full WebSocket JSON protocol between Android app and PC backend |
| `mobilerun-agent/FRONTEND_OS_INTEGRATION_GUIDE.md` | Guide for integrating Android OS events, insights, and autonomy policies |

---

## What's Included (Latest Features)

- **Wireless Zero-ADB Control (`WS /ws/device`):** Full UI tree reading, screenshots, taps, swipes, typing, app launches, deep links, inline notification replies, call answer/reject, and system settings — no USB cable required.
- **Gemini Live Wireless Voice + Live Screen Vision (`scripts/gemini_live_wireless.py`):** Continuous Hindi/Hinglish/English conversation with live `2.0s` screen frames streamed from the phone.
- **Gemini Neural TTS on Phone (`GET /tts`):** Uses `gemini-2.5-flash-preview-tts` (voice `Kore`, `24kHz` WAV) played natively on Android via `MediaPlayer`, with automatic fallback to local TTS when offline.
- **Chat / Clarify / Action Routing:** Normal conversation, Q&A, jokes, and drafting answer instantly (`mode=chat`); missing details prompt a quick question (`mode=clarify`); only real phone tasks invoke automation (`mode=action`).
- **Adaptive Vision + Anti-Loop Validation:** Runs fast UI-tree only by default and auto-enables screenshots on sparse/WebView screens, swipes, or errors. Action + screen fingerprinting blocks repeated unchanged-screen actions and enforces strict forward progress.
- **Cross-App Working Memory (`scratchpad`):** Preserves facts seen on screen (`memo` field — restaurant names, items, prices, contacts) across app switches (e.g., Zomato → Notes / WhatsApp).
- **Clipboard Paste Typing Fallback:** `VoiceOsAccessibilityService` resolves the real `isEditable` `EditText` node, tries `ACTION_SET_TEXT`, and automatically falls back to `ClipboardManager` + `ACTION_PASTE`.
- **Instant Stop + 10-Min Checkpoint Cache + FIFO Multitasking Queue:** Saying *"stop"* / *"ruko"* / *"cancel"* immediately halts execution via `cancel_event` while caching progress for 10 minutes. New commands arriving mid-task queue cleanly (max 5, 10s dedup).
- **Safety & Privacy Guardrails:** PII redaction (`PIIGuard`), password masking, deterministic payment/high-risk confirmation gates (`confirm_phone_action` / `cancel_phone_action`), `FLAG_SECURE` detection, and screenshot rate-limit caching.
- **13-Category App Registry:** Automatically syncs installed packages (incl. WhatsApp, Zomato, Swiggy, Amazon, Flipkart, Samsung Notes, Google Keep, Calendar, Gmail, Clock, Settings) and forbids claiming an app is missing without checking the device.

---

## Prerequisites

- **PC:** Windows 10/11 (or macOS/Linux), Python **3.12** (installed via `uv` recommended), paid/active **Gemini API Key**
- **Phone:** Android 11+ (tested on Samsung Galaxy A23 5G, Android 14)
- **No local Android SDK/JDK needed:** APKs are built in the cloud via GitHub Actions.

---

## Quick Start (Recommended: Wireless Zero-ADB Setup)

### 1. Configure & Start the Backend

```powershell
cd mobilerun-agent
# Create venv (first time only)
uv venv --python 3.12
uv pip install -e .

# Create .env from example and add your Gemini API key
copy .env.example .env
# Edit mobilerun-agent/.env and set:
# GEMINI_API_KEY=your_paid_gemini_api_key
```

Start the FastAPI backend:

```powershell
cd mobilerun-agent
.venv\Scripts\python.exe -m src.main --mode api --host 0.0.0.0 --port 8000
```

Verify health:

```powershell
Invoke-RestMethod http://127.0.0.1:8000/health
```

> **Note:** `src/main.py` loads `.env` with `override=True` and removes any conflicting global `GOOGLE_API_KEY` env var so it always uses your `.env` key.

### 2. Expose Backend Wirelessly (Optional — No USB Cable)

Using Cloudflare Quick Tunnel (**use `--protocol http2`** on campus/restricted Wi-Fi that blocks UDP QUIC):

```powershell
cloudflared.exe tunnel --protocol http2 --url http://127.0.0.1:8000 --no-autoupdate
```

Copy the generated `https://*.trycloudflare.com` URL.

*(Over USB instead, run: `adb reverse tcp:8000 tcp:8000` and use `http://127.0.0.1:8000`.)*

### 3. Install & Configure the Android App

Download the latest built APK directly on your phone (or via `adb`):
- **Direct link:** `https://github.com/omprakashpatna18-del/Hackathon-iitp/releases/download/latest/app-debug.apk`
- **Via ADB:**
  ```powershell
  # Uninstall first if switching from a previous CI debug signature
  adb uninstall com.voiceos.app
  adb install "voiceos-app\app-debug.apk"
  adb reverse tcp:8000 tcp:8000
  adb shell monkey -p com.voiceos.app -c android.intent.category.LAUNCHER 1
  ```

Enable these permissions inside **Voice OS → Settings → Device setup**:
1. **Accessibility** (`Phone OS Voice Control`)
2. **Notification access** (`Phone OS Notification Bridge`)
3. **Display over other apps** (floating bubble)
4. **Microphone**
5. **Battery:** Unrestricted

Set **Server URL** to:
- **Wireless:** `https://<your-tunnel>.trycloudflare.com`
- **USB:** `http://127.0.0.1:8000`

### 4. Start Wireless Gemini Live Voice + Live Screen Vision

In a second terminal (while the backend is running):

```powershell
cd mobilerun-agent
.venv\Scripts\python.exe -m scripts.gemini_live_wireless
```

Wait for:
```
Wireless Gemini Live READY (http://127.0.0.1:8000)! Speak in Hindi/Hinglish/English...
Live WIRELESS screen vision ENABLED (every 2.0s)!
```

Then speak naturally into your mic/earbuds:
- *"Screen pe kya dikh raha hai?"* — reads your live screen wirelessly
- *"Battery check karo"* — navigates Settings wirelessly in the background
- *"Aditya ko WhatsApp pe message bhejo..."* — asks confirmation, waits for *"haan"* / *"nahi"*
- *"Stop"* / *"Ruko"* — halts immediately and caches progress for 10 min

---

## Other Run Modes

| Command (from `mobilerun-agent/`) | Purpose |
|---|---|
| `.venv\Scripts\python.exe -m src.main --mode api` | FastAPI + WebSocket backend (`:8000`) |
| `.venv\Scripts\python.exe -m scripts.gemini_live_wireless` | **Recommended:** Wireless Gemini Live + live screen vision |
| `.venv\Scripts\python.exe -m scripts.gemini_live_adb` | Direct USB ADB Gemini Live + live vision (no backend needed) |
| `.venv\Scripts\python.exe -m src.main --mode voice` | Integrated Gemini Live + `mobilerun` ADB agent |
| `.venv\Scripts\python.exe -m src.main --mode cli` | Interactive text CLI (`confirm` / `cancel` / `quit`) |
| `.venv\Scripts\python.exe -m scripts.demo` | 3-part automated demo (settings, payment guardrail, PII redaction) |

---

## Key Backend API Endpoints

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/health` | Backend status, `execution_mode`, connected device, `apps_cached`, pending insights |
| `POST` | `/command` | Compile and run (or queue) a voice/text utterance (`chat` / `clarify` / `action`) |
| `POST` | `/confirm` | Execute the staged high-risk or payment action |
| `POST` | `/cancel` | Cancel the staged confirmation action |
| `POST` | `/interrupt` | Immediately stop the active task (progress cached for 10 min) |
| `GET` | `/queue` | Live running task status and FIFO queued tasks |
| `GET` | `/screen` | Live PII-safe screenshot & UI tree (cached during active task execution) |
| `GET` | `/tts?text=...` | Natural Gemini neural voice synthesis (`audio/wav`, 24kHz PCM) |
| `GET` | `/insights` | List proactive OS insights (`approve` / `dismiss` via POST) |
| `GET` | `/context` | Device state, upcoming 24h calendar events, user preferences |
| `GET` / `DELETE` | `/memory` | View or clear short-term SQLite chat memory (last 5 pairs) |
| `GET` | `/stream/logs` | SSE live 1-word status stream (6s heartbeat) |
| `WS` | `/ws/device` | Zero-ADB outbound connection from the Android app |
| `WS` | `/ws/events` | Real-time broadcast channel for replies, confirmations, and insights |

---

## Known Android Platform Limitations

- **`FLAG_SECURE` screens** (UPI/bank PIN pads, password fields) cannot be automated or captured — Voice OS pauses and asks the user to complete them manually.
- **Lockscreen & CAPTCHAs:** Automation cannot unlock the device or solve CAPTCHAs. Increase **Screen timeout** during demos so the phone doesn't lock mid-task.
- **Always-on screen-off hotword:** Android restricts third-party apps from hardware DSP wake-word listening when the screen is off without a dedicated offline engine (e.g., Picovoice Porcupine / openWakeWord).

---

## Troubleshooting

- **HTTP `500` / `429 RESOURCE_EXHAUSTED` (Free Tier quota):** Ensure your paid key is set in `mobilerun-agent/.env` (`GEMINI_API_KEY`). Check if an old Free Tier `GOOGLE_API_KEY` is saved in Windows Environment Variables.
- **`INSTALL_FAILED_UPDATE_INCOMPATIBLE` when reinstalling APK:** Fresh GitHub Actions runners rotate the debug keystore. Run `adb uninstall com.voiceos.app` before installing the new APK.
- **Cloudflare tunnel times out on campus Wi-Fi:** Always pass `--protocol http2` (TCP 443) to `cloudflared.exe`.
- **`adb devices` shows `offline` or empty:** Unlock phone, switch USB mode to **File transfer**, toggle **USB debugging** off/on, and run `adb kill-server; adb start-server`.
- **Voice script stops after 1st turn or logs too much:** Restart with `.venv\Scripts\python.exe -m scripts.gemini_live_wireless` (includes `while True` receive loop, `MAX_TURN_S = 6.0`, and silenced `httpx` logs).
- **Safe rollback tag:** Commit `fb92858` is bookmarked locally at `stable/fb92858` (tag `stable-fb92858`).
