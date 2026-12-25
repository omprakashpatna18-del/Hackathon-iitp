"""Central brain orchestrating skill routing, context chaining, PII guardrails, and execution."""

import asyncio
import logging
import re
import uuid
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

_STOP_PATTERNS = re.compile(
    r"\b(stop|cancel|abort|ruko|ruk jao|band karo|bas karo|chhod do)\b", re.IGNORECASE
)
_RESUME_YES = re.compile(
    r"^\s*(yes|yeah|yep|haan|ha|han|resume|restart|continue|karo|chalu karo|please)\b",
    re.IGNORECASE,
)
_RESUME_NO = re.compile(
    r"^\s*(no|nope|nahi|mat karo|leave it|skip|ignore)\b",
    re.IGNORECASE,
)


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
        on_plan: Callable[[dict[str, object]], Awaitable[None]] | None = None,
    ) -> None:
        self.runner = runner or MobileAgentRunner()
        self.compiler = compiler or IntentCompiler()
        self.registry = registry or AppRegistry(device_serial=self.runner.device_serial)
        self.remote_operator = remote_operator or RemoteDeviceOperator(cache=self.runner.cache)
        self.context_store = context_store
        self.on_status = on_status
        self.on_plan = on_plan
        self.guardrails = GuardrailManager()
        self._device_lock = asyncio.Lock()
        self._active_task: asyncio.Task[OrchestratorReply] | None = None
        self._active_task_id: str | None = None
        self._active_utterance: str | None = None
        self._paused_tasks: list[dict[str, str]] = []
        self._awaiting_resume_prompt: bool = False
        self._current_plan: dict[str, object] | None = None

    async def _emit_plan(self, plan_payload: dict[str, object]) -> None:
        self._current_plan = plan_payload
        if self.on_plan is not None:
            try:
                await self.on_plan(plan_payload)
            except Exception:  # noqa: BLE001
                pass

    @property
    def current_plan(self) -> dict[str, object] | None:
        return self._current_plan

    async def _emit_status(self, word: str, detail: str = "") -> None:
        if self.on_status is not None:
            try:
                await self.on_status(word, PIIGuard.redact(detail))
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

    def get_tasks(self, limit: int = 10) -> list[dict[str, object]]:
        if self.context_store is None:
            return []
        return self.context_store.get_task_history(limit=limit)

    def clear_tasks(self) -> None:
        self._paused_tasks.clear()
        self._awaiting_resume_prompt = False
        if self.context_store is not None:
            self.context_store.clear_task_history()

    async def interrupt_current(self, *, pause: bool = False) -> OrchestratorReply:
        """Stop the currently running task, optionally keeping it cached to resume later."""
        active = self._active_task
        prev_id = self._active_task_id
        prev_utt = self._active_utterance
        if active is not None and not active.done():
            active.cancel()
            try:
                await active
            except asyncio.CancelledError:
                pass
            if pause and prev_id and prev_utt:
                if self.context_store is not None:
                    self.context_store.update_task_entry(prev_id, "paused", "Paused for priority task")
                self._paused_tasks.append({"task_id": prev_id, "utterance": prev_utt})
                await self._emit_status("Paused", prev_utt)
                await self._emit_plan_overall("paused")
                return OrchestratorReply(spoken_text=f"Paused '{prev_utt}'.")
            if prev_id and self.context_store is not None:
                self.context_store.update_task_entry(prev_id, "cancelled", "Stopped by user")
            await self._emit_status("Stopped", prev_utt or "")
            await self._emit_plan_overall("cancelled")
            return OrchestratorReply(spoken_text="Okay, stopped the task.")
        self.guardrails.clear()
        await self._emit_status("Idle", "")
        await self._emit_plan_overall("cancelled")
        return OrchestratorReply(spoken_text="Nothing is running right now.")

    async def _emit_plan_overall(self, overall: str) -> None:
        if self._current_plan is not None:
            updated = dict(self._current_plan)
            updated["overall"] = overall
            await self._emit_plan(updated)

    async def handle_utterance(self, utterance: str) -> OrchestratorReply:
        """Process a voice command with wake-word interruption, task preemption, and resume prompts."""
        clean = utterance.strip()
        if not clean:
            return OrchestratorReply(spoken_text="Yes, I am listening.")

        # 1. Explicit stop command interrupts any active task
        if _STOP_PATTERNS.search(clean) and len(clean.split()) <= 6:
            return await self.interrupt_current(pause=False)

        # 2. If we asked the user whether to resume a paused task, handle their answer
        if self._awaiting_resume_prompt and self._paused_tasks:
            if _RESUME_YES.search(clean):
                self._awaiting_resume_prompt = False
                prev = self._paused_tasks.pop()
                await self._emit_status("Resuming", prev["utterance"])
                return await self._execute_utterance_tracked(prev["utterance"], resume_id=prev["task_id"])
            if _RESUME_NO.search(clean):
                self._awaiting_resume_prompt = False
                self._paused_tasks.clear()
                return OrchestratorReply(spoken_text="Okay, leaving the previous task stopped.")

        # 3. Preempt any currently running task, keeping it on the pause stack
        if self._active_task is not None and not self._active_task.done():
            await self.interrupt_current(pause=True)

        reply = await self._execute_utterance_tracked(clean)

        # 4. After priority task completes, ask to resume the paused task
        if (
            not reply.awaiting_confirmation
            and self._paused_tasks
            and not self._awaiting_resume_prompt
        ):
            prev_utt = self._paused_tasks[-1]["utterance"]
            self._awaiting_resume_prompt = True
            return OrchestratorReply(
                spoken_text=f"{reply.spoken_text} Should I resume your paused task: {prev_utt}?",
                awaiting_confirmation=False,
                is_payment=reply.is_payment,
                skill_used=reply.skill_used,
                outcomes=reply.outcomes,
            )
        return reply

    async def _execute_utterance_tracked(self, utterance: str, *, resume_id: str | None = None) -> OrchestratorReply:
        task_id = resume_id or uuid.uuid4().hex[:10]
        safe_utterance = PIIGuard.redact(utterance)
        if self.context_store is not None:
            if resume_id:
                self.context_store.update_task_entry(task_id, "running", "Resuming from cache")
            else:
                self.context_store.create_task_entry(task_id, safe_utterance, status="running")

        self._active_task_id = task_id
        self._active_utterance = safe_utterance
        coro = self._run_utterance_pipeline(safe_utterance)
        task = asyncio.create_task(coro)
        self._active_task = task
        try:
            reply = await task
            if self.context_store is not None:
                status_label = "paused" if reply.awaiting_confirmation else "completed"
                self.context_store.update_task_entry(task_id, status_label, reply.spoken_text)
            return reply
        except asyncio.CancelledError:
            raise
        except Exception as exc:  # noqa: BLE001
            logger.exception("Task %s failed", task_id)
            if self.context_store is not None:
                self.context_store.update_task_entry(task_id, "failed", str(exc)[:180])
            await self._emit_status("Failed", str(exc)[:80])
            return OrchestratorReply(spoken_text="Sorry, I could not finish that task.")
        finally:
            if self._active_task is task:
                self._active_task = None
                self._active_task_id = None
                self._active_utterance = None

    async def _run_utterance_pipeline(self, safe_utterance: str) -> OrchestratorReply:
        """Compile intent, route to skill, and execute safe subtasks."""
        if not self.registry.category_apps:
            await self.registry.refresh()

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

        # Fast path: general Q&A, drafting emails/docs, summarizing, or asking a clarifying question
        if plan.mode in ("chat", "clarify") or not plan.subtasks:
            direct = PIIGuard.redact((plan.direct_reply or "").strip() or "Could you tell me a bit more?")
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
        await self._emit_plan_overall("success")
        return OrchestratorReply(
            spoken_text=PIIGuard.redact(spoken),
            awaiting_confirmation=False,
            is_payment=pending.is_payment,
            outcomes=outcomes,
        )

    def cancel_pending(self) -> OrchestratorReply:
        """Abort the staged high-risk action."""
        self.guardrails.clear()
        if self._current_plan is not None:
            updated = dict(self._current_plan)
            updated["overall"] = "cancelled"
            self._current_plan = updated
            if self.on_plan is not None:
                asyncio.create_task(self._emit_plan(updated))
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

        # Build Antigravity-style live checklist plan (steps + final summary step)
        steps: list[dict[str, object]] = [
            {
                "index": i + 1,
                "title": PIIGuard.redact(t.goal)[:72],
                "status": "pending",
            }
            for i, t in enumerate(subtasks)
        ]
        if steps:
            steps.append({"index": len(steps) + 1, "title": "Summarize result for user", "status": "pending"})

        plan_id = self._active_task_id or uuid.uuid4().hex[:8]
        await self._emit_plan({
            "task_id": plan_id,
            "title": PIIGuard.redact(utterance)[:80],
            "skill": skill_used,
            "overall": "running",
            "steps": steps,
        })

        for idx, task in enumerate(subtasks):
            goal = task.goal
            if "{PREVIOUS_RESULT}" in goal and outcomes:
                goal = goal.replace("{PREVIOUS_RESULT}", outcomes[-1])

            if idx < len(steps):
                steps[idx]["status"] = "in_progress"
                await self._emit_plan({
                    "task_id": plan_id,
                    "title": PIIGuard.redact(utterance)[:80],
                    "skill": skill_used,
                    "overall": "running",
                    "steps": [dict(s) for s in steps],
                })

            if self.guardrails.effective_risk(task) == "high":
                if idx < len(steps):
                    steps[idx]["status"] = "paused"
                    await self._emit_plan({
                        "task_id": plan_id,
                        "title": PIIGuard.redact(utterance)[:80],
                        "skill": skill_used,
                        "overall": "awaiting_confirmation",
                        "steps": [dict(s) for s in steps],
                    })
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
            if idx < len(steps):
                steps[idx]["status"] = "done" if result.success else "failed"
                await self._emit_plan({
                    "task_id": plan_id,
                    "title": PIIGuard.redact(utterance)[:80],
                    "skill": skill_used,
                    "overall": "running",
                    "steps": [dict(s) for s in steps],
                })

        if steps:
            steps[-1]["status"] = "done"
        spoken = await self.compiler.summarize_for_voice(
            utterance, user_language, outcomes, skill_used=skill_used
        )
        await self._emit_plan({
            "task_id": plan_id,
            "title": PIIGuard.redact(utterance)[:80],
            "skill": skill_used,
            "overall": "success",
            "steps": [dict(s) for s in steps],
        })
        return OrchestratorReply(
            spoken_text=PIIGuard.redact(spoken),
            awaiting_confirmation=False,
            skill_used=skill_used,
            outcomes=outcomes,
        )
