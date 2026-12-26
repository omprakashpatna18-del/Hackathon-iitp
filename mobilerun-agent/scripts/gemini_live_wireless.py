"""Zero-ADB Wireless Gemini Live + Live Screen Vision + Full Phone Control.

Connects Gemini Live directly to your running FastAPI backend (http://127.0.0.1:8000),
which controls your Android phone WIRELESSLY over /ws/device (NO USB cable needed!).

Features:
  - Always-listening Hindi / Hinglish / English conversation (Gemini Live)
  - Live wireless screen vision streamed from phone (GET /screen -> video frames)
  - Non-blocking background tasks (POST /command)
  - Instant stop with 10-min cache (POST /interrupt)
  - Live status & multitasking queue (GET /queue)

Run:
  cd mobilerun-agent
  .venv\\Scripts\\python.exe -m scripts.gemini_live_wireless
"""

from __future__ import annotations

import asyncio
import base64
import logging
import os
import time
from pathlib import Path
from typing import Any

import httpx
from dotenv import load_dotenv
from google import genai
from google.genai import types

from src.voice.audio_io import AudioStreamIO

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(message)s",
)
logging.getLogger("httpx").setLevel(logging.WARNING)
logger = logging.getLogger("live_wireless")

PROJECT_ROOT = Path(__file__).resolve().parents[1]
load_dotenv(PROJECT_ROOT / ".env", override=True)
if os.getenv("GEMINI_API_KEY"):
    os.environ.pop("GOOGLE_API_KEY", None)

BACKEND_URL = os.getenv("BACKEND_URL", "http://127.0.0.1:8000").rstrip("/")
SILENCE_TIMEOUT_S = 0.9
MAX_TURN_S = 6.0
VISION_INTERVAL_S = 2.0

SYSTEM_PROMPT = (
    "You are a fast, friendly hands-free Android assistant powered by Gemini Live. "
    "You can SEE the user's phone screen LIVE via streamed wireless frames (no USB cable). "
    "Speak naturally in Hindi, Hinglish, or English (match the user's language). "
    "Keep replies short (1-2 spoken sentences). NEVER read logs or raw coordinates.\n"
    "- For questions about what's on the screen ('screen pe kya hai?', 'chats ki list do', 'read this', 'which is cheaper?'): "
    "answer directly from the live video frames WITHOUT calling `run_phone_task`.\n"
    "- For normal chat, jokes, questions, or drafting messages/emails: answer directly.\n"
    "- When the user clearly asks to tap, swipe, open an app, or automate something on the phone: "
    "call `run_phone_task` with their exact request.\n"
    "- NEVER guess or claim an app (like Notes, Samsung Notes, WhatsApp, Zomato) is NOT installed or unavailable "
    "from memory — ALWAYS call `run_phone_task` to actually check/open/navigate on the phone first!\n"
    "- When the user says yes / haan / confirm / ok to a pending confirmation question: call `confirm_phone_action` (NEVER `run_phone_task`).\n"
    "- When the user says no / nahi / cancel to a pending confirmation question: call `cancel_phone_action`.\n"
    "- When the user says stop / cancel / ruko: call `stop_phone_task` immediately.\n"
    "- When the user asks what's happening: call `get_task_status`."
)


def _auth_headers() -> dict[str, str]:
    token = os.getenv("API_AUTH_TOKEN", "").strip()
    return {"Authorization": f"Bearer {token}"} if token else {}


async def main() -> None:
    api_key = os.getenv("GEMINI_API_KEY")
    if not api_key:
        raise RuntimeError("GEMINI_API_KEY missing in mobilerun-agent/.env")

    client = genai.Client(api_key=api_key, http_options={"api_version": "v1beta"})
    http = httpx.AsyncClient(base_url=BACKEND_URL, headers=_auth_headers(), timeout=120.0)
    audio = AudioStreamIO()
    audio.start()

    notify_queue: asyncio.Queue[str] = asyncio.Queue()
    bg_tasks: set[asyncio.Task[Any]] = set()

    async def _run_command_bg(utterance: str) -> None:
        try:
            r = await http.post("/command", json={"utterance": utterance})
            data = r.json()
            reply = str(data.get("spoken_text") or "Done.")
            if data.get("awaiting_confirmation"):
                await notify_queue.put(f"[Confirmation needed — ask user clearly]: {reply}")
            else:
                await notify_queue.put(f"[Background task finished — summarize in 1 short sentence]: {reply}")
        except Exception as exc:  # noqa: BLE001
            await notify_queue.put(f"[Background task error]: {str(exc)[:100]}")

    tools = [
        types.Tool(
            function_declarations=[
                types.FunctionDeclaration(
                    name="run_phone_task",
                    description="Run or queue a wireless phone automation task via Zero-ADB backend.",
                    parameters=types.Schema(
                        type=types.Type.OBJECT,
                        properties={"utterance": types.Schema(type=types.Type.STRING)},
                        required=["utterance"],
                    ),
                ),
                types.FunctionDeclaration(
                    name="confirm_phone_action",
                    description="Confirm and execute the pending high-risk/payment action when user says yes/haan/confirm.",
                ),
                types.FunctionDeclaration(
                    name="cancel_phone_action",
                    description="Cancel the pending high-risk/payment action when user says no/nahi/cancel.",
                ),
                types.FunctionDeclaration(
                    name="stop_phone_task",
                    description="Immediately stop the active task (progress stays cached for 10 min).",
                ),
                types.FunctionDeclaration(
                    name="get_task_status",
                    description="Get the live status and queue of background phone tasks.",
                ),
            ]
        )
    ]

    config = types.LiveConnectConfig(
        response_modalities=["AUDIO"],
        system_instruction=SYSTEM_PROMPT,
        tools=tools,
    )

    try:
        while True:
            try:
                async with client.aio.live.connect(model="gemini-live-1", config=config) as session:
                    logger.info("Wireless Gemini Live READY (%s)! Speak in Hindi/Hinglish/English...", BACKEND_URL)

                    async def mic_loop() -> None:
                        samples = [(await audio.mic_queue.get())[1] for _ in range(15)]
                        floor = sum(samples) / max(len(samples), 1)
                        threshold = min(max(floor * 2.5, 220.0), 600.0)
                        logger.info("Mic #%s ready (floor=%.1f, threshold=%.1f)", audio.input_device, floor, threshold)
                        speaking = False
                        turn_start_t = 0.0
                        last_t = 0.0
                        while True:
                            chunk, rms = await audio.mic_queue.get()
                            now = time.monotonic()
                            if rms >= threshold:
                                if not speaking:
                                    speaking = True
                                    turn_start_t = now
                                    logger.info("[Listening...]")
                                last_t = now
                                await session.send_realtime_input(
                                    audio=types.Blob(data=chunk, mime_type="audio/pcm;rate=16000")
                                )
                                if (now - turn_start_t) >= MAX_TURN_S:
                                    speaking = False
                                    logger.info("[Sending turn to Gemini]")
                                    await session.send_realtime_input(audio_stream_end=True)
                            elif speaking:
                                await session.send_realtime_input(
                                    audio=types.Blob(data=chunk, mime_type="audio/pcm;rate=16000")
                                )
                                if (now - last_t) >= SILENCE_TIMEOUT_S or (now - turn_start_t) >= MAX_TURN_S:
                                    speaking = False
                                    logger.info("[Sending turn to Gemini]")
                                    await session.send_realtime_input(audio_stream_end=True)

                    async def vision_loop() -> None:
                        announced = False
                        while True:
                            try:
                                r = await http.get("/screen", params={"include_screenshot": "true"}, timeout=12.0)
                                data = r.json()
                                if data.get("ok") and data.get("screenshot_b64"):
                                    if not announced:
                                        logger.info("Live WIRELESS screen vision ENABLED (every %.1fs)!", VISION_INTERVAL_S)
                                        announced = True
                                    img_bytes = base64.b64decode(data["screenshot_b64"])
                                    await session.send_realtime_input(
                                        video=types.Blob(data=img_bytes, mime_type="image/jpeg")
                                    )
                            except Exception as exc:  # noqa: BLE001
                                logger.debug("Wireless frame skipped: %s", exc)
                            await asyncio.sleep(VISION_INTERVAL_S)

                    async def notify_loop() -> None:
                        while True:
                            msg = await notify_queue.get()
                            await session.send_client_content(
                                turns=types.Content(role="user", parts=[types.Part(text=msg)]),
                                turn_complete=True,
                            )

                    async def recv_loop() -> None:
                        while True:
                            async for resp in session.receive():
                                sc = getattr(resp, "server_content", None)
                                if sc:
                                    in_tx = getattr(sc, "input_transcription", None)
                                    if in_tx and getattr(in_tx, "text", None):
                                        logger.info("[You]: %s", in_tx.text)
                                    out_tx = getattr(sc, "output_transcription", None)
                                    if out_tx and getattr(out_tx, "text", None):
                                        logger.info("[TrioAgent]: %s", out_tx.text)
                                    if getattr(sc, "interrupted", False):
                                        audio.flush_output()
                                        continue
                                    mt = getattr(sc, "model_turn", None)
                                    if mt:
                                        for part in mt.parts:
                                            if part.inline_data and part.inline_data.data:
                                                audio.enqueue_output(part.inline_data.data)

                                tc = getattr(resp, "tool_call", None)
                                if tc:
                                    responses: list[types.FunctionResponse] = []
                                    for fn in tc.function_calls:
                                        args = fn.args or {}
                                        if fn.name == "run_phone_task":
                                            utt = str(args.get("utterance", ""))
                                            t = asyncio.create_task(_run_command_bg(utt))
                                            bg_tasks.add(t)
                                            t.add_done_callback(bg_tasks.discard)
                                            responses.append(
                                                types.FunctionResponse(
                                                    id=fn.id,
                                                    name=fn.name,
                                                    response={"result": f"Started wirelessly in background: {utt}"},
                                                )
                                            )
                                        elif fn.name == "confirm_phone_action":
                                            r = await http.post("/confirm")
                                            responses.append(
                                                types.FunctionResponse(id=fn.id, name=fn.name, response=r.json())
                                            )
                                        elif fn.name == "cancel_phone_action":
                                            r = await http.post("/cancel")
                                            responses.append(
                                                types.FunctionResponse(id=fn.id, name=fn.name, response=r.json())
                                            )
                                        elif fn.name == "stop_phone_task":
                                            r = await http.post("/interrupt")
                                            responses.append(
                                                types.FunctionResponse(id=fn.id, name=fn.name, response=r.json())
                                            )
                                        elif fn.name == "get_task_status":
                                            r = await http.get("/queue")
                                            responses.append(
                                                types.FunctionResponse(id=fn.id, name=fn.name, response=r.json())
                                            )
                                    if responses:
                                        await session.send_tool_response(function_responses=responses)

                    tasks = [
                        asyncio.create_task(mic_loop()),
                        asyncio.create_task(vision_loop()),
                        asyncio.create_task(notify_loop()),
                        asyncio.create_task(recv_loop()),
                    ]
                    try:
                        await asyncio.gather(*tasks)
                    finally:
                        for t in tasks:
                            t.cancel()
            except asyncio.CancelledError:
                raise
            except Exception as exc:  # noqa: BLE001
                logger.warning("Reconnecting Gemini Live (%s)...", exc)
                await asyncio.sleep(1.5)
    finally:
        for t in bg_tasks:
            t.cancel()
        await http.aclose()
        audio.stop()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        logger.info("Stopped.")
