"""Correlates OS events with calendar, device state, and preferences to generate proactive insights."""

from __future__ import annotations

import datetime
import json
import logging
import os
import re
import time
import uuid
from typing import Any

from google import genai
from google.genai import types
from pydantic import BaseModel, Field

from src.brain.autonomy_policy import AutonomyPolicy
from src.brain.context_store import ContextStore
from src.brain.events import AutonomyLevel, OSEvent, ProactiveInsight, SuggestedAction, UrgencyLevel
from src.brain.pii_guard import PIIGuard

logger = logging.getLogger(__name__)

IGNORED_SOURCES = {
    "android",
    "com.android.systemui",
    "com.mobilerun.portal",
    "com.samsung.android.app.routines",
}

_MED_REMINDER_RE = re.compile(
    r"(?i)\b(medicine|medication|tablet|pill|dose|doctor|hospital|insulin|bp|sugar|dawai|goli)\b"
)


class _LLMInsightDraft(BaseModel):
    urgency: UrgencyLevel
    autonomy_level: AutonomyLevel
    spoken_brief: str = Field(
        description="1 calm, natural spoken sentence in the user's preferred language summarizing insight & correlation."
    )
    reason: str = Field(default="", description="Short internal rationale.")
    suggested_action: SuggestedAction = Field(default_factory=SuggestedAction)


class InsightEngine:
    """Transforms all Android OS signals into correlated, policy-checked ProactiveInsights."""

    FALLBACK_MODELS = ("gemini-2.5-flash", "gemini-3.5-flash-lite", "gemini-3-flash-preview")

    def __init__(
        self,
        store: ContextStore,
        policy: AutonomyPolicy | None = None,
        *,
        model: str = "gemini-2.5-flash",
        dedupe_window_s: float = 15.0,
        use_llm: bool = True,
    ) -> None:
        self.store = store
        self.policy = policy or AutonomyPolicy()
        self.model = model
        self.dedupe_window_s = dedupe_window_s
        self.use_llm = use_llm
        self._recent_keys: dict[str, float] = {}
        self._client: genai.Client | None = None

    def _get_client(self) -> genai.Client:
        if self._client is None:
            api_key = os.getenv("GEMINI_API_KEY") or os.getenv("GOOGLE_API_KEY")
            self._client = genai.Client(api_key=api_key)
        return self._client

    async def process_event(
        self,
        raw_event: OSEvent,
        *,
        now_ts: float | None = None,
    ) -> ProactiveInsight | None:
        """Persist event, correlate with world state, apply policy, and return insight (if noteworthy)."""
        if raw_event.source in IGNORED_SOURCES:
            return None

        event = self.store.record_event(raw_event)
        ts = now_ts if now_ts is not None else time.time()

        # Pure state sync events update WorldState silently without bothering the user
        if event.event_type in ("calendar_sync", "foreground_app", "location", "device_state"):
            return None

        # Deduplicate noisy identical events within window (except urgent calls/alarms/emergency)
        if event.event_type not in ("call_state", "alarm", "emergency"):
            dedupe_key = f"{event.event_type}:{event.source}:{event.title}:{event.body}"
            last_seen = self._recent_keys.get(dedupe_key)
            if last_seen is not None and (ts - last_seen) < self.dedupe_window_s:
                return None
            self._recent_keys[dedupe_key] = ts

        context = self.store.build_context_snapshot(now=ts)
        prefs = context.get("user_preferences") or {}
        preferred_lang = prefs.get("language", "Hinglish")
        is_en = preferred_lang.lower() == "english"

        insight = self._deterministic_insight(event, context, is_en=is_en)
        if insight is None:
            # Silent state changes that don't merit an alert (e.g., idle call, normal battery, Wi-Fi restored)
            if event.event_type in ("battery", "network", "call_state"):
                return None
            if self.use_llm and event.event_type in ("notification", "sms"):
                insight = await self._llm_insight(event, context, preferred_lang)

        if insight is None:
            insight = self._fallback_insight(event, context, is_en=is_en)

        insight = self.policy.apply(insight, event, context, now_ts=ts)
        insight.spoken_brief = PIIGuard.redact(insight.spoken_brief)
        self.store.save_insight(insight, status="suppressed" if insight.suppressed else "pending")
        return insight

    def _deterministic_insight(
        self,
        event: OSEvent,
        context: dict[str, Any],
        *,
        is_en: bool,
    ) -> ProactiveInsight | None:
        combined = f"{event.title} {event.body}"
        prefs = context.get("user_preferences") or {}

        # 1. Emergency / SOS alert
        if event.event_type == "emergency":
            contact = prefs.get("emergency_contact", "")
            return ProactiveInsight(
                insight_id=uuid.uuid4().hex[:12],
                event_type="emergency",
                urgency="critical",
                autonomy_level="L3_gate",
                spoken_brief=(
                    "Emergency alert detected — say yes to call your emergency contact."
                    if is_en
                    else "Emergency alert mila hai — emergency contact ko call karne ke liye haan boliye."
                ),
                reason="Emergency/SOS OS event.",
                suggested_action=SuggestedAction(
                    action_type="trigger_sos",
                    target=contact,
                    payload="Call emergency contact and share location",
                    risk_level="high",
                ),
            )

        # 2. Scam / phishing SMS alert
        if self.policy.is_scam_text(combined):
            return ProactiveInsight(
                insight_id=uuid.uuid4().hex[:12],
                event_type=event.event_type,
                urgency="critical",
                autonomy_level="L3_gate",
                spoken_brief=(
                    f"Warning: {event.title or 'This message'} looks suspicious — "
                    "do not share OTP, PIN, or click any link."
                    if is_en
                    else f"Savdhan: {event.title or 'yeh message'} suspicious lag raha hai — "
                    "OTP, PIN ya kisi link pe click mat karna."
                ),
                reason="Matched phishing/scam heuristic.",
                is_scam_warning=True,
                suggested_action=SuggestedAction(action_type="none", risk_level="high"),
            )

        # 3. Call state: incoming ringing & missed calls
        if event.event_type == "call_state":
            state = str(event.metadata.get("state") or "").lower()
            caller = str(event.metadata.get("caller_name") or event.title or "Someone").strip()
            number = str(event.metadata.get("number") or "")
            if state == "ringing":
                return ProactiveInsight(
                    insight_id=uuid.uuid4().hex[:12],
                    event_type="call_state",
                    urgency="critical",
                    autonomy_level="L2_suggest",
                    spoken_brief=(
                        f"{caller} is calling — should I pick up or decline?"
                        if is_en
                        else f"{caller} call kar rahe hain — pickup kar du ya reject karu?"
                    ),
                    reason="Incoming call ringing.",
                    suggested_action=SuggestedAction(
                        action_type="answer_call",
                        target=number,
                        payload=caller,
                        dismiss_action_type="reject_call",
                        risk_level="medium",
                    ),
                )
            if state == "missed":
                return ProactiveInsight(
                    insight_id=uuid.uuid4().hex[:12],
                    event_type="call_state",
                    urgency="actionable",
                    autonomy_level="L2_suggest",
                    spoken_brief=(
                        f"You missed a call from {caller} — want me to call back?"
                        if is_en
                        else f"{caller} ka missed call aaya hai — wapas call karu?"
                    ),
                    reason="Missed call detected.",
                    suggested_action=SuggestedAction(
                        action_type="call_back",
                        target=number,
                        payload=caller,
                        risk_level="medium",
                    ),
                )
            return None

        # 4. Alarm / Medication ringing
        if event.event_type == "alarm":
            label = event.title or event.body or "Alarm"
            is_med = bool(_MED_REMINDER_RE.search(label))
            return ProactiveInsight(
                insight_id=uuid.uuid4().hex[:12],
                event_type="alarm",
                urgency="critical",
                autonomy_level="L2_suggest",
                spoken_brief=(
                    (
                        f"Reminder: time for {label} — say done to stop or snooze for 10 minutes."
                        if is_med
                        else f"Alarm ringing: {label} — say stop or snooze for 10 minutes."
                    )
                    if is_en
                    else (
                        f"Yaad dilana: {label} ka time ho gaya hai — band karu ya 10 min baad yaad dilau?"
                        if is_med
                        else f"Alarm baj raha hai: {label} — stop karu ya 10 minute snooze kar du?"
                    )
                ),
                reason="Alarm or medication reminder active.",
                suggested_action=SuggestedAction(
                    action_type="stop_alarm",
                    target=str(event.metadata.get("alarm_id") or ""),
                    payload="10",
                    dismiss_action_type="snooze_alarm",
                    risk_level="low",
                ),
            )

        # 5. Calendar reminder / medication event
        if event.event_type == "calendar_event":
            title = event.title or "Upcoming event"
            location = str(event.metadata.get("location") or "")
            is_med = bool(_MED_REMINDER_RE.search(f"{title} {event.body}"))
            loc_note = f" at {location}" if location else ""
            return ProactiveInsight(
                insight_id=uuid.uuid4().hex[:12],
                event_type="calendar_event",
                urgency="critical" if is_med else "actionable",
                autonomy_level="L2_suggest",
                spoken_brief=(
                    f"Upcoming: {title}{loc_note}."
                    if is_en
                    else f"Aane wala event: {title}{loc_note}."
                ),
                reason="Calendar event alert.",
                suggested_action=SuggestedAction(action_type="none", risk_level="low"),
            )

        # 6. Battery rules (low <=15% unplugged, or fully charged 100%)
        if event.event_type == "battery":
            level = int(event.metadata.get("level", 100))
            charging = bool(event.metadata.get("charging", False))
            if not charging and level <= 15:
                auto_saver = str(prefs.get("auto_power_saver", "on")).lower() == "on"
                return ProactiveInsight(
                    insight_id=uuid.uuid4().hex[:12],
                    event_type="battery",
                    urgency="actionable",
                    autonomy_level="L1_auto" if auto_saver else "L2_suggest",
                    spoken_brief=(
                        f"Battery is at {level}%. Turning on power saving mode."
                        if auto_saver and is_en
                        else (
                            f"Bhai, battery sirf {level}% bachi hai — power saving mode on kar raha hoon."
                            if auto_saver
                            else f"Battery sirf {level}% bachi hai — power saving on kar du?"
                        )
                    ),
                    reason=f"Battery dropped to {level}% while unplugged.",
                    suggested_action=SuggestedAction(
                        action_type="enable_power_saver",
                        target="com.android.settings",
                        payload="Open Settings, navigate to Battery or Device care, and turn on Power saving mode.",
                        risk_level="low",
                    ),
                )
            if charging and level >= 100:
                return ProactiveInsight(
                    insight_id=uuid.uuid4().hex[:12],
                    event_type="battery",
                    urgency="digest",
                    autonomy_level="L0_silent",
                    spoken_brief=(
                        "Battery is 100% charged — you can unplug the charger."
                        if is_en
                        else "Battery 100% charge ho gayi hai, charger hata sakte hain."
                    ),
                    reason="Battery fully charged.",
                    suggested_action=SuggestedAction(action_type="none", risk_level="low"),
                )
            return None

        # 7. Network lost alert
        if event.event_type == "network":
            connected = bool(event.metadata.get("connected", True))
            if not connected:
                return ProactiveInsight(
                    insight_id=uuid.uuid4().hex[:12],
                    event_type="network",
                    urgency="actionable",
                    autonomy_level="L2_suggest",
                    spoken_brief=(
                        "Internet connection lost — switching to offline mode until reconnected."
                        if is_en
                        else "Internet band ho gaya hai — connect hone tak offline mode me hoon."
                    ),
                    reason="Device lost network connectivity.",
                    suggested_action=SuggestedAction(action_type="none", risk_level="low"),
                )
            return None

        return None

    async def _llm_insight(
        self,
        event: OSEvent,
        context: dict[str, Any],
        preferred_lang: str,
    ) -> ProactiveInsight | None:
        upcoming = context.get("upcoming_calendar") or []
        calendar_text = [
            {
                "title": e["title"],
                "start": datetime.datetime.fromtimestamp(e["start_ts"]).strftime("%H:%M"),
                "end": datetime.datetime.fromtimestamp(e["end_ts"]).strftime("%H:%M"),
                "location": e.get("location", ""),
            }
            for e in upcoming[:5]
        ]

        has_inline_reply = bool(event.metadata.get("has_inline_reply"))
        notif_key = str(event.metadata.get("notification_key") or "")

        system_instruction = (
            "You are the Proactive Insight Engine of Phone OS for Voice, an AI accessibility layer "
            "for elderly, less tech-savvy, and specially-abled Android users.\n"
            f"Reply strictly in {preferred_lang}.\n"
            "Your job:\n"
            "1. Correlate the incoming OS event with upcoming_calendar, device_state, and user_preferences.\n"
            "2. Assign urgency: 'critical' (urgent call/safety), 'actionable' (worth asking now), "
            "'digest' (low priority/promo), or 'silent'.\n"
            "3. Assign autonomy_level: 'L0_silent', 'L1_auto' (safe non-financial), 'L2_suggest' (ask user), "
            "or 'L3_gate' (payments/money/sensitive).\n"
            "4. Produce ONE calm, clear spoken sentence mentioning any calendar conflict or context.\n"
            "5. Never read raw package names, timestamps, or JSON logs.\n"
            f"6. Inline reply available: {has_inline_reply} (notification_key='{notif_key}'). "
            "If replying to a notification makes sense and inline reply is available, use action_type='reply_notification' "
            "with target=notification_key and payload=<short draft reply>."
        )

        payload = {
            "event": event.model_dump(),
            "upcoming_calendar": calendar_text,
            "device_state": context.get("device_state") or {},
            "user_preferences": context.get("user_preferences") or {},
        }

        client = self._get_client()
        config = types.GenerateContentConfig(
            system_instruction=system_instruction,
            response_mime_type="application/json",
            response_schema=_LLMInsightDraft,
            temperature=0.2,
        )
        candidates = [self.model, *(m for m in self.FALLBACK_MODELS if m != self.model)]
        for model_name in candidates:
            try:
                resp = await client.aio.models.generate_content(
                    model=model_name,
                    contents=json.dumps(payload),
                    config=config,
                )
                draft = _LLMInsightDraft.model_validate_json(resp.text)
                return ProactiveInsight(
                    insight_id=uuid.uuid4().hex[:12],
                    event_type=event.event_type,
                    urgency=draft.urgency,
                    autonomy_level=draft.autonomy_level,
                    spoken_brief=draft.spoken_brief,
                    reason=draft.reason,
                    is_payment=self.policy.is_payment_text(f"{event.title} {event.body}"),
                    suggested_action=draft.suggested_action,
                )
            except Exception as exc:  # noqa: BLE001
                logger.warning("InsightEngine model %s failed (%s); trying fallback...", model_name, exc)
        return None

    def _fallback_insight(
        self,
        event: OSEvent,
        context: dict[str, Any],
        *,
        is_en: bool,
    ) -> ProactiveInsight:
        upcoming = context.get("upcoming_calendar") or []
        conflict_note = ""
        if upcoming and event.event_type in ("notification", "sms"):
            evt = upcoming[0]
            end_str = datetime.datetime.fromtimestamp(evt["end_ts"]).strftime("%H:%M")
            conflict_note = f" (Calendar note: '{evt['title']}' until {end_str})"

        is_pay = self.policy.is_payment_text(f"{event.title} {event.body}")
        has_inline_reply = bool(event.metadata.get("has_inline_reply"))
        notif_key = str(event.metadata.get("notification_key") or "")

        action = SuggestedAction(action_type="none", risk_level="low")
        if has_inline_reply and notif_key and not is_pay:
            action = SuggestedAction(
                action_type="reply_notification",
                target=notif_key,
                payload="Okay, I will check and get back to you soon.",
                risk_level="medium",
            )

        sender = event.title or event.source
        brief = f"{sender}: {event.body}{conflict_note}" if event.body else f"Update from {sender}{conflict_note}"
        if not is_en and conflict_note:
            evt = upcoming[0]
            end_str = datetime.datetime.fromtimestamp(evt["end_ts"]).strftime("%H:%M")
            brief = f"{sender} ka message hai: {event.body} — dhyan rahe, '{evt['title']}' {end_str} baje tak hai."

        return ProactiveInsight(
            insight_id=uuid.uuid4().hex[:12],
            event_type=event.event_type,
            urgency="actionable" if (event.event_type in ("notification", "sms")) else "digest",
            autonomy_level="L3_gate" if is_pay else "L2_suggest",
            spoken_brief=brief,
            reason="Rule-based fallback insight.",
            is_payment=is_pay,
            suggested_action=action,
        )
