"""Standalone, ultra-clean Gemini Live + Gemini Flash + ADB voice phone agent.

Architecture:
  Mic/Earbuds <--> Gemini Live API (always-listening chat, Hindi/Hinglish/English)
                        |
                        +-- run_phone_task(task)  --> Background asyncio task
                        +-- stop_phone_task()     --> Instant cancel_event
                        +-- get_task_status()     --> Live step status
                               |
                        Gemini Flash API (gemini-2.5-flash)
                               |
                        Direct ADB (screencap + UI dump + tap/swipe/type/key)

Run:
  cd mobilerun-agent
  .venv\\Scripts\\python.exe -m scripts.gemini_live_adb
"""

from __future__ import annotations

import asyncio
import logging
import os
import re
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any, Literal

from dotenv import load_dotenv
from google import genai
from google.genai import types
from pydantic import BaseModel, Field

from src.voice.audio_io import AudioStreamIO

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(message)s",
)
logger = logging.getLogger("live_adb")

# Force .env's paid GEMINI_API_KEY and ignore any stale global GOOGLE_API_KEY
PROJECT_ROOT = Path(__file__).resolve().parents[1]
load_dotenv(PROJECT_ROOT / ".env", override=True)
if os.getenv("GEMINI_API_KEY"):
    os.environ.pop("GOOGLE_API_KEY", None)

SILENCE_TIMEOUT_S = 0.9
MAX_TURN_S = 6.0
VISION_INTERVAL_S = 2.0
LIVE_VISION = os.getenv("LIVE_VISION", "1").strip() != "0"
FALLBACK_MODELS = ("gemini-2.5-flash", "gemini-3.5-flash-lite", "gemini-3-flash-preview")

SYSTEM_PROMPT = (
    "You are a fast, friendly hands-free phone assistant powered by Gemini Live. "
    "You can SEE the user's Android phone screen LIVE via streamed screen frames. "
    "Speak naturally in Hindi, Hinglish, or English (match the user's language). "
    "Keep replies short (1-2 spoken sentences). NEVER read logs or coordinates.\n"
    "- For questions about what's on the screen ('screen pe kya hai?', 'read this', 'which is cheaper?'): "
    "answer directly using the live video frames WITHOUT calling `run_phone_task`.\n"
    "- For normal chat, questions, jokes, drafting emails/messages, or explanations: "
    "answer directly WITHOUT calling `run_phone_task`.\n"
    "- When the user clearly asks to tap, swipe, navigate, or do something on their Android phone: "
    "call `run_phone_task` with a clear English description of the task.\n"
    "- When the user says stop / cancel / ruko: call `stop_phone_task` immediately.\n"
    "- When the user asks what's happening with the task: call `get_task_status`.\n"
    "- You can keep chatting freely while a task runs in the background."
)

_BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


class AdbAction(BaseModel):
    action: Literal["tap", "swipe", "type", "key", "open_app", "wait", "done", "fail"]
    x: int | None = None
    y: int | None = None
    x1: int | None = None
    y1: int | None = None
    x2: int | None = None
    y2: int | None = None
    text: str | None = None
    key: Literal["back", "home", "enter"] | None = None
    package: str | None = None
    reason: str = Field(default="")
    summary: str = Field(default="")


async def adb_run(*args: str, timeout: float = 15.0) -> tuple[int, bytes]:
    proc = await asyncio.create_subprocess_exec(
        "adb",
        *args,
        stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.PIPE,
    )
    try:
        out, _ = await asyncio.wait_for(proc.communicate(), timeout=timeout)
        return proc.returncode or 0, out
    except TimeoutError:
        proc.kill()
        return -1, b""


async def get_adb_device() -> str | None:
    code, out = await adb_run("devices")
    if code != 0:
        return None
    for line in out.decode(errors="replace").splitlines()[1:]:
        parts = line.strip().split()
        if len(parts) >= 2 and parts[1] == "device":
            return parts[0]
    return None


async def capture_live_frame(serial: str | None) -> tuple[bytes | None, str]:
    """Capture a lightweight live phone screenshot for Gemini Live vision streaming."""
    prefix = ("-s", serial) if serial else ()
    code, raw = await adb_run(*prefix, "exec-out", "screencap", "-p", timeout=8.0)
    if code != 0 or not raw.startswith(b"\x89PNG"):
        return None, ""
    try:
        import io
        from PIL import Image  # type: ignore

        img = Image.open(io.BytesIO(raw)).convert("RGB")
        if img.width > 540:
            new_h = int(img.height * (540 / img.width))
            img = img.resize((540, new_h))
        buf = io.BytesIO()
        img.save(buf, format="JPEG", quality=60)
        return buf.getvalue(), "image/jpeg"
    except Exception:  # noqa: BLE001
        return raw, "image/png"


async def capture_screen(serial: str | None, *, include_image: bool) -> tuple[list[dict[str, Any]], bytes | None]:
    prefix = ("-s", serial) if serial else ()
    # Compact UI tree dump
    await adb_run(*prefix, "shell", "uiautomator", "dump", "/sdcard/voiceos_ui.xml", timeout=10.0)
    _, xml_bytes = await adb_run(*prefix, "shell", "cat", "/sdcard/voiceos_ui.xml", timeout=10.0)
    nodes: list[dict[str, Any]] = []
    try:
        root = ET.fromstring(xml_bytes.decode("utf-8", errors="ignore"))
        for elem in root.iter("node"):
            text = (elem.attrib.get("text") or "").strip()
            desc = (elem.attrib.get("content-desc") or "").strip()
            clickable = elem.attrib.get("clickable") == "true"
            pwd = elem.attrib.get("password") == "true"
            if pwd:
                text = "***"
                desc = "***"
            if not (text or desc or clickable):
                continue
            m = _BOUNDS_RE.match(elem.attrib.get("bounds", ""))
            if not m:
                continue
            x1, y1, x2, y2 = map(int, m.groups())
            if x2 <= x1 or y2 <= y1:
                continue
            nodes.append({
                "text": text[:60],
                "desc": desc[:60],
                "clickable": clickable,
                "cx": (x1 + x2) // 2,
                "cy": (y1 + y2) // 2,
            })
            if len(nodes) >= 100:
                break
    except Exception:  # noqa: BLE001
        pass

    img_bytes: bytes | None = None
    if include_image or len(nodes) < 5:
        code, raw = await adb_run(*prefix, "exec-out", "screencap", "-p", timeout=10.0)
        if code == 0 and raw.startswith(b"\x89PNG"):
            img_bytes = raw
    return nodes, img_bytes


async def execute_adb_action(serial: str | None, act: AdbAction) -> None:
    prefix = ("-s", serial) if serial else ()
    if act.action == "tap" and act.x is not None and act.y is not None:
        await adb_run(*prefix, "shell", "input", "tap", str(act.x), str(act.y))
    elif act.action == "swipe" and None not in (act.x1, act.y1, act.x2, act.y2):
        await adb_run(*prefix, "shell", "input", "swipe", str(act.x1), str(act.y1), str(act.x2), str(act.y2), "350")
    elif act.action == "type" and act.text:
        safe = act.text.replace(" ", "%s").replace("'", "").replace('"', "")
        await adb_run(*prefix, "shell", "input", "text", safe)
    elif act.action == "key" and act.key:
        keycode = {"back": "4", "home": "3", "enter": "66"}[act.key]
        await adb_run(*prefix, "shell", "input", "keyevent", keycode)
    elif act.action == "open_app" and act.package:
        await adb_run(*prefix, "shell", "monkey", "-p", act.package, "-c", "android.intent.category.LAUNCHER", "1")


class BackgroundAdbAgent:
    def __init__(self, client: genai.Client, serial: str | None) -> None:
        self.client = client
        self.serial = serial
        self.cancel_event = asyncio.Event()
        self.active_task: asyncio.Task[None] | None = None
        self.status: dict[str, Any] = {"running": False, "task": "", "step": 0, "last": "Idle"}

    async def start(self, task_desc: str, on_done: Any) -> str:
        if self.active_task and not self.active_task.done():
            await self.stop()
        self.cancel_event.clear()
        self.status = {"running": True, "task": task_desc, "step": 0, "last": "Starting"}
        self.active_task = asyncio.create_task(self._run_loop(task_desc, on_done))
        return f"Started task in background: {task_desc}"

    async def stop(self) -> str:
        self.cancel_event.set()
        if self.active_task and not self.active_task.done():
            self.active_task.cancel()
            try:
                await self.active_task
            except asyncio.CancelledError:
                pass
        self.status = {"running": False, "task": "", "step": 0, "last": "Stopped"}
        return "Stopped the active phone task."

    async def _choose_action(
        self, task_desc: str, step: int, nodes: list[dict[str, Any]], img_bytes: bytes | None, history: list[str]
    ) -> AdbAction:
        prompt = (
            f"Android ADB Agent. Goal: {task_desc}\n"
            f"Step {step}/15. Recent steps: {history[-6:]}\n"
            f"UI nodes (cx, cy are tap coords): {nodes}\n"
            "Return the single next atomic AdbAction as JSON. "
            "Use `done` with a short factual `summary` as soon as the task is complete."
        )
        parts: list[Any] = [types.Part(text=prompt)]
        if img_bytes:
            parts.append(types.Part(inline_data=types.Blob(mime_type="image/png", data=img_bytes)))
        config = types.GenerateContentConfig(
            response_mime_type="application/json",
            response_schema=AdbAction,
            temperature=0.1,
        )
        last_exc: Exception | None = None
        for model in FALLBACK_MODELS:
            try:
                resp = await self.client.aio.models.generate_content(
                    model=model,
                    contents=types.Content(role="user", parts=parts),
                    config=config,
                )
                return AdbAction.model_validate_json(resp.text)
            except Exception as exc:  # noqa: BLE001
                last_exc = exc
                logger.warning("Model %s failed (%s); trying fallback...", model, exc)
        assert last_exc is not None
        raise last_exc

    async def _run_loop(self, task_desc: str, on_done: Any) -> None:
        history: list[str] = []
        summary = "Task ended."
        try:
            for step in range(1, 16):
                if self.cancel_event.is_set():
                    summary = "Task stopped by user."
                    break
                self.status["step"] = step
                use_img = (step == 1) or (step % 3 == 0)
                nodes, img = await capture_screen(self.serial, include_image=use_img)
                act = await self._choose_action(task_desc, step, nodes, img, history)
                logger.info("ADB step %d -> %s (%s)", step, act.action, act.reason)
                self.status["last"] = act.reason or act.action
                if act.action == "done":
                    summary = act.summary or "Done."
                    break
                if act.action == "fail":
                    summary = act.summary or "Could not complete the task on screen."
                    break
                if act.action == "wait":
                    await asyncio.sleep(0.9)
                    continue
                if self.cancel_event.is_set():
                    summary = "Task stopped by user."
                    break
                await execute_adb_action(self.serial, act)
                history.append(f"{act.action}:{act.reason[:25]}")
                await asyncio.sleep(0.6)
        except asyncio.CancelledError:
            summary = "Task stopped by user."
        except Exception as exc:  # noqa: BLE001
            logger.exception("ADB loop error")
            summary = f"Error: {str(exc)[:100]}"
        finally:
            self.status = {"running": False, "task": task_desc, "step": self.status["step"], "last": summary}
            await on_done(summary)


async def main() -> None:
    serial = await get_adb_device()
    logger.info("ADB device: %s", serial or "NONE (connect USB debugging)")

    api_key = os.getenv("GEMINI_API_KEY")
    if not api_key:
        raise RuntimeError("GEMINI_API_KEY missing in mobilerun-agent/.env")

    client = genai.Client(api_key=api_key, http_options={"api_version": "v1beta"})
    adb_agent = BackgroundAdbAgent(client=client, serial=serial)
    audio = AudioStreamIO()
    audio.start()

    notify_queue: asyncio.Queue[str] = asyncio.Queue()

    async def on_task_done(summary: str) -> None:
        await notify_queue.put(summary)

    tools = [
        types.Tool(
            function_declarations=[
                types.FunctionDeclaration(
                    name="run_phone_task",
                    description="Run an Android phone task in the background using ADB.",
                    parameters=types.Schema(
                        type=types.Type.OBJECT,
                        properties={"task": types.Schema(type=types.Type.STRING)},
                        required=["task"],
                    ),
                ),
                types.FunctionDeclaration(
                    name="stop_phone_task",
                    description="Immediately stop the currently running phone task.",
                ),
                types.FunctionDeclaration(
                    name="get_task_status",
                    description="Get the live step and status of the background phone task.",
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
                    logger.info("Gemini Live + ADB READY! Speak in Hindi, Hinglish, or English...")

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
                                    logger.info("[Max turn reached -> Sending to Gemini]")
                                    await session.send_realtime_input(audio_stream_end=True)
                            elif speaking:
                                await session.send_realtime_input(
                                    audio=types.Blob(data=chunk, mime_type="audio/pcm;rate=16000")
                                )
                                if (now - last_t) >= SILENCE_TIMEOUT_S or (now - turn_start_t) >= MAX_TURN_S:
                                    speaking = False
                                    logger.info("[Sending turn to Gemini]")
                                    await session.send_realtime_input(audio_stream_end=True)

                    async def notify_loop() -> None:
                        while True:
                            summary = await notify_queue.get()
                            await session.send_client_content(
                                turns=types.Content(
                                    role="user",
                                    parts=[types.Part(text=f"[Background phone task finished — summarize in 1 short sentence]: {summary}")],
                                ),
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
                                            msg = await adb_agent.start(str(args.get("task", "")), on_task_done)
                                            responses.append(types.FunctionResponse(id=fn.id, name=fn.name, response={"result": msg}))
                                        elif fn.name == "stop_phone_task":
                                            msg = await adb_agent.stop()
                                            responses.append(types.FunctionResponse(id=fn.id, name=fn.name, response={"result": msg}))
                                        elif fn.name == "get_task_status":
                                            responses.append(types.FunctionResponse(id=fn.id, name=fn.name, response=adb_agent.status))
                                    if responses:
                                        await session.send_tool_response(function_responses=responses)

                    async def vision_loop() -> None:
                        if not LIVE_VISION:
                            return
                        nonlocal serial
                        announced = False
                        while True:
                            try:
                                if not serial:
                                    serial = await get_adb_device()
                                    adb_agent.serial = serial
                                    if not serial:
                                        await asyncio.sleep(2.0)
                                        continue
                                if not announced:
                                    logger.info("Live screen vision ENABLED for %s (every %.1fs)", serial, VISION_INTERVAL_S)
                                    announced = True
                                frame, mime = await capture_live_frame(serial)
                                if frame:
                                    await session.send_realtime_input(
                                        video=types.Blob(data=frame, mime_type=mime)
                                    )
                                else:
                                    serial = await get_adb_device()
                                    adb_agent.serial = serial
                            except Exception as exc:  # noqa: BLE001
                                logger.debug("Vision frame skipped: %s", exc)
                            await asyncio.sleep(VISION_INTERVAL_S)

                    tasks = [
                        asyncio.create_task(mic_loop()),
                        asyncio.create_task(notify_loop()),
                        asyncio.create_task(recv_loop()),
                        asyncio.create_task(vision_loop()),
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
        await adb_agent.stop()
        audio.stop()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        logger.info("Stopped.")
