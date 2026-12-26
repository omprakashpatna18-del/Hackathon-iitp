"""Zero-ADB remote device operator driven over an outbound Phone -> PC WebSocket (/ws/device)."""

from __future__ import annotations

import asyncio
import base64
import json
import logging
import os
import uuid
from collections.abc import Awaitable, Callable
from dataclasses import dataclass, field
from typing import Any, Literal

from fastapi import WebSocket
from google import genai
from google.genai import types
from pydantic import BaseModel, Field

from src.brain.pii_guard import PIIGuard
from src.mobile.agent_runner import TaskExecutionResult
from src.mobile.task_cache import TaskCheckpointCache

logger = logging.getLogger(__name__)


class DeviceAction(BaseModel):
    """Single atomic action chosen by Gemini Vision + UI-tree reasoning."""

    action: Literal[
        "tap",
        "swipe",
        "input_text",
        "launch_app",
        "open_uri",
        "global_action",
        "wait",
        "complete",
        "fail",
    ]
    x: int | None = None
    y: int | None = None
    x1: int | None = None
    y1: int | None = None
    x2: int | None = None
    y2: int | None = None
    duration_ms: int = 350
    text: str | None = None
    node_id: str | None = None
    package: str | None = None
    uri: str | None = None
    global_name: Literal["back", "home", "recents"] | None = None
    reason: str = Field(default="", description="Brief internal reason (never read verbatim).")
    memo: str = Field(
        default="",
        description="Optional short fact to REMEMBER across app switches (e.g. restaurant name, order item, price, contact, date).",
    )
    summary: str = Field(default="", description="Short factual result when action is complete/fail.")


@dataclass(slots=True)
class RemoteDeviceInfo:
    device_name: str = "Android"
    android_sdk: int = 0
    installed_packages: list[str] = field(default_factory=list)


class RemoteDeviceConnection:
    """Manages a live outbound WebSocket connection from the Android app."""

    def __init__(self, ws: WebSocket) -> None:
        self.ws = ws
        self.info = RemoteDeviceInfo()
        self._pending: dict[str, asyncio.Future[dict[str, Any]]] = {}
        self._send_lock = asyncio.Lock()

    async def send_command(
        self,
        command: dict[str, Any],
        *,
        timeout: float = 15.0,
    ) -> dict[str, Any]:
        """Send a command with a unique request_id and await the phone's reply."""
        request_id = str(command.get("request_id") or uuid.uuid4().hex[:12])
        command["request_id"] = request_id

        loop = asyncio.get_running_loop()
        future: asyncio.Future[dict[str, Any]] = loop.create_future()
        self._pending[request_id] = future

        try:
            async with self._send_lock:
                await self.ws.send_json(command)
            return await asyncio.wait_for(future, timeout=timeout)
        finally:
            self._pending.pop(request_id, None)

    def handle_incoming(self, msg: dict[str, Any]) -> bool:
        """Resolve a matching pending request future. Returns True if consumed."""
        msg_type = msg.get("type")
        if msg_type == "device_hello":
            self.info = RemoteDeviceInfo(
                device_name=str(msg.get("device_name") or "Android"),
                android_sdk=int(msg.get("android_sdk") or 0),
                installed_packages=[str(p) for p in (msg.get("installed_packages") or [])],
            )
            return True

        request_id = msg.get("request_id")
        if request_id and request_id in self._pending:
            fut = self._pending[request_id]
            if not fut.done():
                fut.set_result(msg)
            return True
        return False

    def close_pending(self, reason: str = "Device disconnected") -> None:
        for fut in self._pending.values():
            if not fut.done():
                fut.set_exception(ConnectionError(reason))
        self._pending.clear()


class RemoteDeviceOperator:
    """Executes multi-step goals on the phone over /ws/device with zero ADB."""

    FALLBACK_MODELS = ("gemini-2.5-flash", "gemini-3.5-flash-lite", "gemini-3-flash-preview")

    def __init__(
        self,
        model: str = "gemini-2.5-flash",
        cache: TaskCheckpointCache | None = None,
    ) -> None:
        self.model = model
        self.cache = cache or TaskCheckpointCache()
        self.connection: RemoteDeviceConnection | None = None
        self._client: genai.Client | None = None

    @property
    def is_connected(self) -> bool:
        return self.connection is not None

    def attach(self, ws: WebSocket) -> RemoteDeviceConnection:
        if self.connection is not None:
            self.connection.close_pending("Replaced by new device connection")
        conn = RemoteDeviceConnection(ws)
        self.connection = conn
        logger.info("Remote device attached over /ws/device (Zero-ADB mode).")
        return conn

    def detach(self, conn: RemoteDeviceConnection) -> None:
        conn.close_pending("Remote device detached")
        if self.connection is conn:
            self.connection = None
            logger.info("Remote device detached from /ws/device.")

    def _get_client(self) -> genai.Client:
        if self._client is None:
            api_key = os.getenv("GEMINI_API_KEY") or os.getenv("GOOGLE_API_KEY")
            self._client = genai.Client(api_key=api_key)
        return self._client

    async def reply_notification(self, notification_key: str, text: str) -> dict[str, Any]:
        """Fast-path inline notification reply using Android Notification.Action RemoteInput."""
        conn = self.connection
        if conn is None:
            return {"ok": False, "error": "No remote phone connected."}
        return await conn.send_command(
            {
                "type": "reply_notification",
                "notification_key": notification_key,
                "text": text,
            },
            timeout=10.0,
        )

    async def request_calendar_sync(self) -> dict[str, Any]:
        """Ask the connected Android app to push upcoming CalendarContract events."""
        conn = self.connection
        if conn is None:
            return {"ok": False, "error": "No remote phone connected."}
        return await conn.send_command({"type": "sync_calendar"}, timeout=10.0)

    async def answer_call(self) -> dict[str, Any]:
        """Accept the currently ringing call via TelecomManager.acceptRingingCall()."""
        conn = self.connection
        if conn is None:
            return {"ok": False, "error": "No remote phone connected."}
        return await conn.send_command({"type": "answer_call"}, timeout=8.0)

    async def reject_call(self) -> dict[str, Any]:
        """Decline/end the currently ringing call via TelecomManager.endCall()."""
        conn = self.connection
        if conn is None:
            return {"ok": False, "error": "No remote phone connected."}
        return await conn.send_command({"type": "reject_call"}, timeout=8.0)

    async def place_call(self, number: str) -> dict[str, Any]:
        """Place a phone call via ACTION_CALL / ACTION_DIAL Intent."""
        conn = self.connection
        if conn is None:
            return {"ok": False, "error": "No remote phone connected."}
        return await conn.send_command({"type": "open_uri", "uri": f"tel:{number}"}, timeout=8.0)

    async def stop_alarm(self, alarm_id: str = "") -> dict[str, Any]:
        conn = self.connection
        if conn is None:
            return {"ok": False, "error": "No remote phone connected."}
        return await conn.send_command({"type": "stop_alarm", "alarm_id": alarm_id}, timeout=8.0)

    async def snooze_alarm(self, alarm_id: str = "", minutes: int = 10) -> dict[str, Any]:
        conn = self.connection
        if conn is None:
            return {"ok": False, "error": "No remote phone connected."}
        return await conn.send_command(
            {"type": "snooze_alarm", "alarm_id": alarm_id, "minutes": minutes}, timeout=8.0
        )

    async def set_system_setting(self, setting: str, value: str) -> dict[str, Any]:
        """Toggle flashlight, volume, DND, or brightness natively without UI tapping."""
        conn = self.connection
        if conn is None:
            return {"ok": False, "error": "No remote phone connected."}
        return await conn.send_command(
            {"type": "set_system_setting", "setting": setting, "value": value}, timeout=8.0
        )

    async def execute_goal(
        self,
        goal: str,
        *,
        max_steps: int = 12,
        max_continuations: int = 2,
        deep_link: str | None = None,
        app_package: str | None = None,
        mask: bool = True,
        on_status: Callable[[str, str], Awaitable[None]] | None = None,
        cancel_event: asyncio.Event | None = None,
    ) -> TaskExecutionResult:
        """Drive the phone over WebSocket using Gemini Vision + UI tree reasoning."""
        conn = self.connection
        if conn is None:
            return TaskExecutionResult(
                success=False,
                summary="No remote phone is connected.",
                raw_output="RemoteDeviceNotConnected",
            )

        checkpoint = self.cache.get(goal)
        completed_steps = list(checkpoint.completed_steps) if checkpoint else []
        scratchpad: list[str] = []
        attempts = checkpoint.attempts if checkpoint else 0

        try:
            # Launch target only on fresh start (not when resuming mid-screen)
            if checkpoint is None:
                if deep_link:
                    await conn.send_command({"type": "open_uri", "uri": deep_link, "package": app_package})
                    await asyncio.sleep(0.65)
                elif app_package:
                    await conn.send_command({"type": "launch_app", "package": app_package})
                    await asyncio.sleep(0.65)

            total_step_budget = max_steps * (max_continuations + 1)
            need_vision = False  # Adaptive Vision: fast UI-tree first, auto-enable screenshot when needed
            consecutive_inputs = 0
            last_action_sig = ""
            last_screen_sig = ""
            repeat_block_count = 0
            for step_num in range(1, total_step_budget + 1):
                if cancel_event is not None and cancel_event.is_set():
                    self.cache.save(goal, completed_steps=completed_steps, attempts=attempts + 1)
                    logger.info("Remote goal cancelled at step %d; checkpoint cached.", step_num)
                    return TaskExecutionResult(
                        success=False,
                        summary="Stopped. Progress is cached so you can ask me to continue anytime.",
                        raw_output=f"CancelledAtStep({step_num})",
                    )
                use_shot = need_vision or (step_num % 4 == 0)
                screen = await conn.send_command({"type": "get_screen", "include_screenshot": use_shot})
                if screen.get("is_secure"):
                    # Android FLAG_SECURE screen (e.g. UPI PIN / bank password pad)
                    self.cache.save(goal, completed_steps=completed_steps, attempts=attempts + 1)
                    try:
                        await conn.send_command(
                            {
                                "type": "request_user_input",
                                "message": "Protected payment or PIN screen detected. Please complete it manually.",
                            },
                            timeout=5.0,
                        )
                    except Exception:  # noqa: BLE001
                        pass
                    return TaskExecutionResult(
                        success=False,
                        summary="Paused on a protected payment or PIN screen; please complete it manually.",
                        raw_output="FLAG_SECURE",
                    )

                ui_tree = self._sanitize_ui_tree(screen.get("ui_tree") or [], mask=mask)
                current_pkg = str(screen.get("package") or "")
                screenshot_b64 = screen.get("screenshot_b64") if use_shot else None
                screen_sig = self._screen_signature(current_pkg, ui_tree)

                # If UI tree is sparse (e.g. WebView / Amazon / image-heavy app) and we skipped vision, fetch screenshot immediately.
                if not use_shot and len(ui_tree) < 5:
                    logger.info("Sparse UI tree (%d nodes) on %s; escalating to vision=on", len(ui_tree), current_pkg)
                    screen = await conn.send_command({"type": "get_screen", "include_screenshot": True})
                    ui_tree = self._sanitize_ui_tree(screen.get("ui_tree") or [], mask=mask)
                    screenshot_b64 = screen.get("screenshot_b64")
                    use_shot = True

                action = await self._select_action(
                    goal=goal,
                    step_num=step_num,
                    total_steps=total_step_budget,
                    current_package=current_pkg,
                    ui_tree=ui_tree,
                    screenshot_b64=screenshot_b64,
                    completed_steps=completed_steps,
                    scratchpad=scratchpad,
                )
                if action.memo.strip():
                    safe_memo = PIIGuard.redact(action.memo.strip())
                    if safe_memo not in scratchpad:
                        scratchpad.append(safe_memo)
                        scratchpad = scratchpad[-10:]
                    logger.info("Scratchpad saved: %s", safe_memo)
                logger.info(
                    "Remote step %d/%d [vision=%s] -> %s (%s)",
                    step_num,
                    total_step_budget,
                    "on" if use_shot else "off",
                    action.action,
                    PIIGuard.redact(action.reason),
                )
                if on_status is not None:
                    word_map = {
                        "tap": "Tapping",
                        "swipe": "Scrolling",
                        "input_text": "Typing",
                        "launch_app": "Opening",
                        "open_uri": "Opening",
                        "global_action": "Navigating",
                        "wait": "Waiting",
                        "complete": "Done",
                        "fail": "Paused",
                    }
                    await on_status(word_map.get(action.action, "Working"), PIIGuard.redact(action.reason))

                if action.action == "complete":
                    self.cache.clear(goal)
                    return TaskExecutionResult(
                        success=True,
                        summary=PIIGuard.redact(action.summary or "Done."),
                        raw_output=f"Completed in {step_num} remote steps.",
                    )

                if action.action == "fail":
                    self.cache.save(goal, completed_steps=completed_steps, attempts=attempts + 1)
                    return TaskExecutionResult(
                        success=False,
                        summary=PIIGuard.redact(action.summary or "Could not complete the task."),
                        raw_output=f"Failed at step {step_num}: {action.summary}",
                    )

                if action.action == "wait":
                    need_vision = True
                    await asyncio.sleep(0.8)
                    continue

                if cancel_event is not None and cancel_event.is_set():
                    self.cache.save(goal, completed_steps=completed_steps, attempts=attempts + 1)
                    return TaskExecutionResult(
                        success=False,
                        summary="Stopped. Progress is cached so you can resume anytime.",
                        raw_output=f"CancelledBeforeAction({step_num})",
                    )
                cmd = self._action_to_command(action)
                action_sig = self._action_signature(action)

                # Anti-Loop Guard: never repeat the exact same action on the exact same unchanged screen
                if action_sig == last_action_sig and screen_sig == last_screen_sig:
                    repeat_block_count += 1
                    warning = f"BLOCKED REPEAT: '{action.action}' did NOT change the screen. Pick a DIFFERENT action or finish."
                    if warning not in scratchpad:
                        scratchpad.append(warning)
                        scratchpad = scratchpad[-10:]
                    need_vision = True
                    logger.warning("Anti-loop blocked repeat #%d: %s", repeat_block_count, action_sig)
                    if repeat_block_count >= 2:
                        self.cache.save(goal, completed_steps=completed_steps, attempts=attempts + 1)
                        return TaskExecutionResult(
                            success=False,
                            summary="Paused to avoid repeating the same step on an unchanged screen.",
                            raw_output=f"AntiLoopStop({action_sig})",
                        )
                    continue
                repeat_block_count = 0

                res = await conn.send_command(cmd)
                step_ok = bool(res.get("ok", True))
                if action.action == "input_text":
                    consecutive_inputs += 1
                    if consecutive_inputs >= 3:
                        self.cache.save(goal, completed_steps=completed_steps, attempts=attempts + 1)
                        return TaskExecutionResult(
                            success=False,
                            summary="Could not type into this text field after 3 tries. Tap the text box or update the Voice OS app for clipboard paste typing.",
                            raw_output=f"RepeatedInputText({consecutive_inputs})",
                        )
                else:
                    consecutive_inputs = 0

                last_action_sig = action_sig
                last_screen_sig = screen_sig
                status_mark = "✓" if step_ok else f"✗ ({res.get('error', 'unknown')})"
                note = f"{action.action} ({PIIGuard.redact(action.reason)[:40]})" if action.reason else action.action
                step_label = f"{note} -> {status_mark}"
                completed_steps.append(step_label)
                # Escalate to vision on next step only if this action errored or scrolled
                need_vision = (not step_ok) or (action.action == "swipe")
                await asyncio.sleep(0.45)

            self.cache.save(goal, completed_steps=completed_steps, attempts=attempts + 1)
            return TaskExecutionResult(
                success=False,
                summary="Task reached step limit; progress has been cached to resume.",
                raw_output=f"StepLimit({total_step_budget})",
            )
        except Exception as exc:  # noqa: BLE001
            self.cache.save(goal, completed_steps=completed_steps, attempts=attempts + 1)
            logger.warning("Remote execution error: %s", exc)
            return TaskExecutionResult(
                success=False,
                summary="Connection to the phone was interrupted; progress is cached.",
                raw_output=str(exc),
            )

    @staticmethod
    def _screen_signature(pkg: str, ui_tree: list[Any]) -> str:
        """Compact fingerprint of the current screen to detect unchanged-screen loops."""
        parts = [pkg]
        for node in ui_tree[:20]:
            if isinstance(node, dict):
                t = str(node.get("text") or node.get("desc") or "").strip()[:24]
                if t:
                    parts.append(t)
        return "|".join(parts)

    @staticmethod
    def _action_signature(action: DeviceAction) -> str:
        """Compact fingerprint of a chosen action to prevent repeating the same step."""
        return "|".join([
            action.action,
            str(action.node_id or ""),
            str(action.x if action.x is not None else ""),
            str(action.y if action.y is not None else ""),
            (action.text or "")[:24],
            str(action.package or ""),
        ])

    @staticmethod
    def _sanitize_ui_tree(nodes: list[Any], *, mask: bool) -> list[Any]:
        """Mask password fields and redact PII before sending UI state to Gemini."""
        sanitized: list[Any] = []
        for node in nodes[:150]:
            if not isinstance(node, dict):
                continue
            item = dict(node)
            if mask and item.get("is_password"):
                for field_name in ("text", "desc", "hint"):
                    if item.get(field_name):
                        item[field_name] = "***"
            else:
                for field_name in ("text", "desc"):
                    if isinstance(item.get(field_name), str):
                        item[field_name] = PIIGuard.redact(item[field_name])
            sanitized.append(item)
        return sanitized

    @staticmethod
    def _action_to_command(action: DeviceAction) -> dict[str, Any]:
        payload: dict[str, Any] = {"type": action.action}
        if action.action == "tap":
            payload.update(x=action.x, y=action.y, node_id=action.node_id)
        elif action.action == "swipe":
            payload.update(
                x1=action.x1,
                y1=action.y1,
                x2=action.x2,
                y2=action.y2,
                duration_ms=action.duration_ms,
            )
        elif action.action == "input_text":
            payload.update(text=action.text or "", node_id=action.node_id)
        elif action.action == "launch_app":
            payload["package"] = action.package or ""
        elif action.action == "open_uri":
            payload["uri"] = action.uri or ""
            if action.package:
                payload["package"] = action.package
        elif action.action == "global_action":
            payload["name"] = action.global_name or "back"
        return payload

    async def _select_action(
        self,
        *,
        goal: str,
        step_num: int,
        total_steps: int,
        current_package: str,
        ui_tree: list[Any],
        screenshot_b64: str | None,
        completed_steps: list[str],
        scratchpad: list[str] | None = None,
    ) -> DeviceAction:
        prompt = (
            "You are an autonomous Android UI agent controlling a phone over AccessibilityService.\n"
            f"Goal: {goal}\n"
            f"Step: {step_num}/{total_steps}\n"
            f"Current package: {current_package}\n"
            f"Remembered facts (scratchpad across app switches): {scratchpad or []}\n"
            f"Steps already done: {completed_steps[-10:]}\n"
            f"UI tree (masked): {json.dumps(ui_tree)[:12000]}\n\n"
            "Return the single next atomic DeviceAction as JSON.\n"
            "- Prefer `node_id` + center `(x, y)` coordinates from bounds for `tap`.\n"
            "- STRICT FORWARD PROGRESS: Once a step shows `✓` in `Steps already done`, NEVER repeat it! Move strictly to the next unfinished step.\n"
            "- If a `BLOCKED REPEAT` appears in scratchpad, you MUST choose a different node, scroll, press back, or finish (`complete`/`fail`).\n"
            "- Whenever you see an important name, restaurant, item, price, or detail you may need in another app (like Notes/WhatsApp/Calendar), SAVE it in `memo` right away before leaving the screen!\n"
            "- NEVER claim an app is missing or unavailable until you have actually gone to Home / app drawer, searched or swiped for it, and verified directly on screen.\n"
            "- For Samsung Notes, try package `com.samsung.android.app.notes` if needed.\n"
            "- Return `complete` with a crisp factual `summary` as soon as the goal is satisfied.\n"
            "- Return `fail` if blocked or impossible."
        )

        parts: list[Any] = [types.Part(text=prompt)]
        if screenshot_b64:
            try:
                img_bytes = base64.b64decode(screenshot_b64)
                parts.append(types.Part(inline_data=types.Blob(mime_type="image/jpeg", data=img_bytes)))
            except Exception:  # noqa: BLE001
                pass

        client = self._get_client()
        config = types.GenerateContentConfig(
            response_mime_type="application/json",
            response_schema=DeviceAction,
            temperature=0.1,
            max_output_tokens=400,
        )
        candidates = [self.model, *(m for m in self.FALLBACK_MODELS if m != self.model)]
        last_exc: Exception | None = None
        for model_name in candidates:
            try:
                resp = await client.aio.models.generate_content(
                    model=model_name,
                    contents=types.Content(role="user", parts=parts),
                    config=config,
                )
                return DeviceAction.model_validate_json(resp.text)
            except Exception as exc:  # noqa: BLE001
                last_exc = exc
                logger.warning("Remote action model %s failed (%s); trying fallback...", model_name, exc)
        assert last_exc is not None
        raise last_exc
