"""Central brain orchestrating skill routing, context chaining, PII guardrails, and execution."""

import asyncio
import logging
import re
import time
from collections import deque
from collections.abc import Awaitable, Callable
from dataclasses import dataclass

from src.brain.app_registry import AppRegistry
from src.brain.context_store import ContextStore
from src.brain.guardrails import GuardrailManager
from src.brain.intent_compiler import IntentCompiler, SubTaskPlan
from src.brain.pii_guard import PIIGuard
from src.mobile.agent_runner import MobileAgentRunner, TaskExecutionResult
from src.mobile.remote_operator import RemoteDeviceOperator

logger = logging.getLogger(__name__)

_STOP_RE = re.compile(r"\b(stop|cancel|abort|ruko|ruk jao|band karo|bas karo)\b", re.IGNORECASE)
_CONFIRM_YES_RE = re.compile(r"^\s*(yes|yeah|yep|haan|ha|han|confirm|ok|okay|karo|kar do|proceed|sure|theek hai|thik hai|go ahead)\b", re.IGNORECASE)
_CONFIRM_NO_RE = re.compile(r"^\s*(no|nope|nahi|nah|cancel|mat karo|stop|ruko|rehne do)\b", re.IGNORECASE)
MAX_QUEUE_SIZE = 5
DEDUP_WINDOW_S = 10.0


@dataclass(slots=True)
class OrchestratorReply:
    """Voice-ready response and status returned to the voice/API layer."""

    spoken_text: str
    awaiting_confirmation: bool = False
    is_payment: bool = False
    skill_used: str = ""
    outcomes: list[str] | None = None


class VoiceOSOrchestrator:
    """Coordinates AppRegistry, IntentCompiler, GuardrailManager, PIIGuard, and MobileAgentRunner."""

    def __init__(
        self,
        runner: MobileAgentRunner | None = None,
        compiler: IntentCompiler | None = None,
        registry: AppRegistry | None = None,
        remote_operator: RemoteDeviceOperator | None = None,
        context_store: ContextStore | None = None,
        on_status: Callable[[str, str], Awaitable[None]] | None = None,
    ) -> None:
        self.runner = runner or MobileAgentRunner()
        self.compiler = compiler or IntentCompiler()
        self.registry = registry or AppRegistry(device_serial=self.runner.device_serial)
        self.remote_operator = remote_operator or RemoteDeviceOperator(cache=self.runner.cache)
        self.context_store = context_store
        self.on_status = on_status
        self.guardrails = GuardrailManager()
        self._device_lock = asyncio.Lock()
        self._cancel_event = asyncio.Event()
        self._task_queue: deque[str] = deque()
        self._recent_queued: dict[str, float] = {}
        self._worker_task: asyncio.Task[None] | None = None
        self._active_task: asyncio.Task[OrchestratorReply] | None = None
        self._active_utterance: str = ""
        self._live_status: dict[str, object] = {
            "running": False,
            "word": "Idle",
            "detail": "",
            "awaiting_confirmation": False,
        }

    def get_live_status(self) -> dict[str, object]:
        """Snapshot of current background task status & queue for Gemini Live & health checks."""
        return {
            **self._live_status,
            "active_utterance": self._active_utterance,
            "queue_length": len(self._task_queue),
            "queued_tasks": list(self._task_queue),
            "awaiting_confirmation": self.guardrails.has_pending,
            "execution_mode": self.execution_mode,
        }

    async def stop_current_task(self) -> OrchestratorReply:
        """Instantly signal cancel_event & abort the active task while keeping its cache."""
        self._cancel_event.set()
        active = self._active_task
        stopped_utt = self._active_utterance
        if active is not None and not active.done():
            active.cancel()
            try:
                await active
            except asyncio.CancelledError:
                pass
            await self._emit_status("Stopped", stopped_utt)
            return OrchestratorReply(
                spoken_text="Stopped. I cached the progress so you can ask me to continue it anytime.",
                awaiting_confirmation=False,
            )
        self.guardrails.clear()
        await self._emit_status("Idle", "")
        return OrchestratorReply(spoken_text="Nothing is running right now.", awaiting_confirmation=False)

    def enqueue_task(self, utterance: str) -> tuple[bool, int, str]:
        """Queue a multitasking voice command (returns accepted, position, reason)."""
        clean = PIIGuard.redact(utterance.strip())
        if not clean:
            return False, 0, "Empty command."
        now = time.monotonic()
        key = clean.lower()
        if (now - self._recent_queued.get(key, 0.0)) < DEDUP_WINDOW_S:
            return False, 0, "Already queued that task a moment ago."
        if len(self._task_queue) >= MAX_QUEUE_SIZE:
            return False, len(self._task_queue), "Task queue is full (max 5). Say stop or wait for one to finish."
        self._recent_queued[key] = now
        self._task_queue.append(clean)
        pos = len(self._task_queue)
        if self._worker_task is None or self._worker_task.done():
            self._worker_task = asyncio.create_task(self._drain_queue())
        return True, pos, f"Added to queue at position {pos}."

    async def _drain_queue(self) -> None:
        while self._task_queue:
            next_utt = self._task_queue.popleft()
            self._cancel_event.clear()
            self._active_utterance = next_utt
            task = asyncio.create_task(self._execute_utterance_core(next_utt))
            self._active_task = task
            try:
                reply = await task
                await self._emit_status(
                    "Confirming" if reply.awaiting_confirmation else "Done",
                    reply.spoken_text,
                )
            except asyncio.CancelledError:
                await self._emit_status("Stopped", next_utt)
            except Exception as exc:  # noqa: BLE001
                logger.exception("Queued task failed: %s", exc)
                await self._emit_status("Failed", str(exc)[:80])
            finally:
                if self._active_task is task:
                    self._active_task = None
                    self._active_utterance = ""

    async def _emit_status(self, word: str, detail: str = "") -> None:
        safe_detail = PIIGuard.redact(detail)
        self._live_status = {
            "running": word.lower() not in ("idle", "done", "paused", "stopped", "failed"),
            "word": word,
            "detail": safe_detail,
            "awaiting_confirmation": self.guardrails.has_pending,
        }
        if self.on_status is not None:
            try:
                await self.on_status(word, safe_detail)
            except Exception:  # noqa: BLE001
                pass

    @property
    def execution_mode(self) -> str:
        return "remote_ws" if self.remote_operator.is_connected else "adb_fallback"

    async def _run_goal(
        self,
        goal: str,
        *,
        max_steps: int,
        deep_link: str | None = None,
        app_package: str | None = None,
    ) -> TaskExecutionResult:
        """Prefer Zero-ADB /ws/device operator when connected; else fall back to ADB runner."""
        await self._emit_status("Opening" if (app_package or deep_link) else "Running", goal)
        async with self._device_lock:
            if self.remote_operator.is_connected:
                return await self.remote_operator.execute_goal(
                    goal,
                    max_steps=max_steps,
                    deep_link=deep_link,
                    app_package=app_package,
                    on_status=self._emit_status,
                    cancel_event=self._cancel_event,
                )
            return await self.runner.execute_goal(
                goal,
                max_steps=max_steps,
                deep_link=deep_link,
                app_package=app_package,
            )

    async def initialize(self) -> None:
        """Cache installed apps on the connected Android device."""
        await self.registry.refresh()
        logger.info("Cached %d app category defaults", len(self.registry.category_defaults))

    async def handle_utterance(self, utterance: str) -> OrchestratorReply:
        """Process a voice command with instant stop interception and non-blocking multitasking queue."""
        clean = utterance.strip()
        if not clean:
            return OrchestratorReply(spoken_text="Yes, I am listening.")

        # 0. If a high-risk/payment confirmation is waiting, handle yes/no directly (never re-compile!)
        if self.guardrails.has_pending and len(clean.split()) <= 6:
            if _CONFIRM_YES_RE.search(clean):
                return await self.confirm_pending()
            if _CONFIRM_NO_RE.search(clean):
                return self.cancel_pending()

        # 1. Instant stop / cancel — caches stopped progress for 10 min
        if _STOP_RE.search(clean) and len(clean.split()) <= 6:
            return await self.stop_current_task()

        # 2. If another task is already running, queue this one instead of blocking or colliding
        if self._active_task is not None and not self._active_task.done():
            ok, pos, msg = self.enqueue_task(clean)
            if ok:
                return OrchestratorReply(
                    spoken_text=f"I'm still finishing '{self._active_utterance}'. Queued '{clean}' at position {pos}."
                )
            return OrchestratorReply(spoken_text=msg)

        # 3. Run immediately with live cancel_event tracking
        self._cancel_event.clear()
        self._active_utterance = PIIGuard.redact(clean)
        task = asyncio.create_task(self._execute_utterance_core(clean))
        self._active_task = task
        try:
            return await task
        except asyncio.CancelledError:
            return OrchestratorReply(
                spoken_text="Stopped. I cached the progress so you can ask me to continue it anytime."
            )
        finally:
            if self._active_task is task:
                self._active_task = None
                self._active_utterance = ""

    async def _execute_utterance_core(self, utterance: str) -> OrchestratorReply:
        """Compile, route to skill, and execute safe subtasks."""
        if not self.registry.category_apps:
            await self.registry.refresh()

        safe_utterance = PIIGuard.redact(utterance)
        await self._emit_status("Understanding", safe_utterance)
        apps_context = self.registry.summary_for_prompt()
        conversation_history = ""
        if self.context_store is not None:
            prefs = self.context_store.get_preferences()
            if prefs:
                pref_lines = "\n".join(f"- {k}: {v}" for k, v in prefs.items())
                apps_context = f"{apps_context}\n\nUser preferences / aliases:\n{pref_lines}"
            conversation_history = self.context_store.format_chat_memory_for_prompt(max_pairs=5)
            self.context_store.save_chat_turn("user", safe_utterance)

        plan = await self.compiler.compile_command(
            safe_utterance,
            apps_context,
            conversation_history=conversation_history,
        )
        logger.info(
            "Compiled mode=%s skill=%s lang=%s subtasks=%d",
            plan.mode,
            plan.skill_used,
            plan.user_language,
            len(plan.subtasks),
        )
        if plan.mode in ("chat", "clarify") or not plan.subtasks:
            direct = PIIGuard.redact((plan.direct_reply or "").strip() or "Haan boliye, kaise madad kar sakta hoon?")
            if self.context_store is not None:
                self.context_store.save_chat_turn("assistant", direct)
                self.context_store.record_audit(
                    category=plan.mode,
                    summary=safe_utterance,
                    risk_level="low",
                    outcome=direct,
                )
            await self._emit_status("Done" if plan.mode == "chat" else "Confirming", direct[:80])
            return OrchestratorReply(
                spoken_text=direct,
                awaiting_confirmation=False,
                skill_used=plan.skill_used or "general_chat",
            )
        await self._emit_status("Planning", f"Skill: {plan.skill_used}")
        reply = await self._execute_subtasks(
            plan.subtasks,
            utterance=safe_utterance,
            user_language=plan.user_language,
            skill_used=plan.skill_used,
        )
        if self.context_store is not None:
            self.context_store.save_chat_turn("assistant", reply.spoken_text)
            self.context_store.record_audit(
                category="command",
                summary=safe_utterance,
                risk_level="high" if reply.awaiting_confirmation else "low",
                outcome=reply.spoken_text,
            )
        await self._emit_status("Confirming" if reply.awaiting_confirmation else "Done", reply.spoken_text)
        return reply

    async def confirm_pending(self) -> OrchestratorReply:
        """Execute a staged high-risk or payment action after explicit user confirmation."""
        pending = self.guardrails.pop_pending()
        if pending is None:
            return OrchestratorReply(
                spoken_text="Nothing is waiting for confirmation, or the request expired."
            )

        result = await self._run_goal(
            pending.subtask.goal,
            max_steps=pending.subtask.max_steps,
            deep_link=pending.subtask.deep_link,
            app_package=pending.subtask.app_package,
        )

        outcomes = [PIIGuard.redact(result.summary)]
        if pending.remaining_subtasks:
            return await self._execute_subtasks(
                pending.remaining_subtasks,
                utterance=pending.original_utterance,
                user_language=pending.user_language,
                prior_outcomes=outcomes,
            )

        spoken = await self.compiler.summarize_for_voice(
            pending.original_utterance, pending.user_language, outcomes
        )
        return OrchestratorReply(
            spoken_text=PIIGuard.redact(spoken),
            awaiting_confirmation=False,
            is_payment=pending.is_payment,
            outcomes=outcomes,
        )

    def cancel_pending(self) -> OrchestratorReply:
        """Abort the staged high-risk action."""
        self.guardrails.clear()
        return OrchestratorReply(spoken_text="Okay, cancelled.", awaiting_confirmation=False)

    async def _execute_subtasks(
        self,
        subtasks: list[SubTaskPlan],
        *,
        utterance: str,
        user_language: str,
        skill_used: str = "",
        prior_outcomes: list[str] | None = None,
    ) -> OrchestratorReply:
        outcomes = list(prior_outcomes or [])

        for idx, task in enumerate(subtasks):
            goal = task.goal
            if "{PREVIOUS_RESULT}" in goal and outcomes:
                goal = goal.replace("{PREVIOUS_RESULT}", outcomes[-1])

            if self.guardrails.effective_risk(task) == "high":
                prompt, is_payment = self.guardrails.stage(
                    subtask=task.model_copy(update={"goal": goal}),
                    user_language=user_language,
                    original_utterance=utterance,
                    remaining=subtasks[idx + 1 :],
                )
                return OrchestratorReply(
                    spoken_text=PIIGuard.redact(prompt),
                    awaiting_confirmation=True,
                    is_payment=is_payment,
                    skill_used=skill_used,
                    outcomes=outcomes,
                )

            result = await self._run_goal(
                goal,
                max_steps=task.max_steps,
                deep_link=task.deep_link,
                app_package=task.app_package,
            )
            outcomes.append(PIIGuard.redact(result.summary))

        spoken = await self.compiler.summarize_for_voice(
            utterance, user_language, outcomes, skill_used=skill_used
        )
        return OrchestratorReply(
            spoken_text=PIIGuard.redact(spoken),
            awaiting_confirmation=False,
            skill_used=skill_used,
            outcomes=outcomes,
        )
