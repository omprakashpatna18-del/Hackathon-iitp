"""Simulates all OS access-point scenarios to verify insights, guardrails, and WS APIs."""

from __future__ import annotations

import asyncio
import datetime
import tempfile
import time
from pathlib import Path

from src.brain.autonomy_policy import AutonomyPolicy
from src.brain.context_store import ContextStore
from src.brain.events import OSEvent
from src.brain.insight_engine import InsightEngine


async def main() -> None:
    today = datetime.datetime.now().replace(hour=14, minute=0, second=0, microsecond=0)
    daytime_ts = today.timestamp()
    night_ts = today.replace(hour=23, minute=30).timestamp()

    with tempfile.TemporaryDirectory() as tmp:
        store = ContextStore(db_path=Path(tmp) / "test_context.db")
        policy = AutonomyPolicy(quiet_start_hour=23, quiet_end_hour=7, cooldown_s=20.0)
        engine = InsightEngine(store=store, policy=policy, use_llm=False)

        store.set_preference("language", "Hinglish")
        store.set_preference("home", "Kankarbagh, Patna")
        store.set_preference("auto_power_saver", "on")
        store.set_preference("emergency_contact", "+919876543210")

        # 1. Calendar sync
        cal_res = await engine.process_event(
            OSEvent(
                event_type="calendar_sync",
                source="com.google.android.calendar",
                timestamp=daytime_ts,
                metadata={
                    "events": [
                        {
                            "event_id": "m1",
                            "title": "Project Demo Review",
                            "start_ts": daytime_ts + 1800,
                            "end_ts": daytime_ts + 5400,
                            "location": "Lab 204",
                        }
                    ]
                },
            ),
            now_ts=daytime_ts,
        )
        assert cal_res is None
        assert len(store.get_upcoming_calendar(now=daytime_ts)) == 1
        print("1_CALENDAR_SYNC_OK:", store.get_upcoming_calendar(now=daytime_ts)[0]["title"])

        # 2. WhatsApp dinner message x Calendar conflict + RemoteInput
        ins_msg = await engine.process_event(
            OSEvent(
                event_type="notification",
                source="com.whatsapp",
                title="Mom",
                body="Free ho dinner ke liye?",
                timestamp=daytime_ts + 10,
                metadata={"notification_key": "0|com.whatsapp|99", "has_inline_reply": True},
            ),
            now_ts=daytime_ts + 10,
        )
        assert ins_msg and not ins_msg.suppressed and "Project Demo Review" in ins_msg.spoken_brief
        assert ins_msg.suggested_action.action_type == "reply_notification"
        print("2_CORRELATION_OK:", ins_msg.spoken_brief)

        # 3. Incoming ringing call (even during quiet hours!) -> announce + answer/reject
        ins_ring = await engine.process_event(
            OSEvent(
                event_type="call_state",
                source="telephony",
                timestamp=night_ts,
                metadata={"state": "ringing", "caller_name": "Mom", "number": "+919876543210"},
            ),
            now_ts=night_ts,
        )
        assert ins_ring and not ins_ring.suppressed and ins_ring.urgency == "critical"
        assert ins_ring.suggested_action.action_type == "answer_call"
        assert ins_ring.suggested_action.dismiss_action_type == "reject_call"
        print("3_INCOMING_CALL_OK:", ins_ring.spoken_brief, "| yes=answer_call, no=reject_call")

        # 4. Missed call -> callback offer
        ins_miss = await engine.process_event(
            OSEvent(
                event_type="call_state",
                source="telephony",
                timestamp=daytime_ts + 15,
                metadata={"state": "missed", "caller_name": "Rohan", "number": "+919988776655"},
            ),
            now_ts=daytime_ts + 15,
        )
        assert ins_miss and ins_miss.suggested_action.action_type == "call_back"
        print("4_MISSED_CALL_OK:", ins_miss.spoken_brief)

        # 5. Medication alarm (even during quiet hours!) -> stop / snooze
        ins_alarm = await engine.process_event(
            OSEvent(
                event_type="alarm",
                source="com.sec.android.app.clockpackage",
                title="BP Medicine",
                timestamp=night_ts + 10,
                metadata={"alarm_id": "med_1"},
            ),
            now_ts=night_ts + 10,
        )
        assert ins_alarm and not ins_alarm.suppressed and ins_alarm.urgency == "critical"
        assert ins_alarm.suggested_action.action_type == "stop_alarm"
        assert ins_alarm.suggested_action.dismiss_action_type == "snooze_alarm"
        print("5_MED_ALARM_OK:", ins_alarm.spoken_brief)

        # 6. Emergency / SOS alert (always critical L3_gate)
        ins_sos = await engine.process_event(
            OSEvent(event_type="emergency", source="sos_button", timestamp=night_ts + 20),
            now_ts=night_ts + 20,
        )
        assert ins_sos and not ins_sos.suppressed and ins_sos.urgency == "critical"
        assert ins_sos.autonomy_level == "L3_gate" and ins_sos.suggested_action.action_type == "trigger_sos"
        print("6_EMERGENCY_SOS_OK:", ins_sos.spoken_brief)

        # 7. Low battery (L1_auto) & 100% charged (digest)
        ins_bat_low = await engine.process_event(
            OSEvent(event_type="battery", source="android.os.battery", timestamp=daytime_ts + 20, metadata={"level": 12, "charging": False}),
            now_ts=daytime_ts + 20,
        )
        assert ins_bat_low and ins_bat_low.autonomy_level == "L1_auto"
        ins_bat_full = await engine.process_event(
            OSEvent(event_type="battery", source="android.os.battery", timestamp=daytime_ts + 50, metadata={"level": 100, "charging": True}),
            now_ts=daytime_ts + 50,
        )
        assert ins_bat_full and ins_bat_full.urgency == "digest"
        print("7_BATTERY_OK: low=L1_auto, full=digest")

        # 8. Network lost alert
        ins_net = await engine.process_event(
            OSEvent(event_type="network", source="connectivity", timestamp=daytime_ts + 60, metadata={"connected": False, "transport": "none"}),
            now_ts=daytime_ts + 60,
        )
        assert ins_net and ins_net.urgency == "actionable"
        print("8_NETWORK_LOST_OK:", ins_net.spoken_brief)

        # 9. Scam KYC SMS with OTP/UPI -> critical L3_gate + PII redaction
        ins_scam = await engine.process_event(
            OSEvent(
                event_type="sms",
                source="com.google.android.apps.messaging",
                title="Alert",
                body="Urgent KYC expired! Share OTP 482910 for user@okicici or account will be blocked.",
                timestamp=daytime_ts + 70,
            ),
            now_ts=daytime_ts + 70,
        )
        assert ins_scam and ins_scam.is_scam_warning and ins_scam.urgency == "critical" and ins_scam.autonomy_level == "L3_gate"
        assert "482910" not in ins_scam.spoken_brief and "user@okicici" not in ins_scam.spoken_brief
        print("9_SCAM_PII_OK:", ins_scam.spoken_brief)

        # 10. Active call suppresses non-critical notification
        await engine.process_event(
            OSEvent(event_type="call_state", source="telephony", timestamp=daytime_ts + 80, metadata={"state": "offhook"}),
            now_ts=daytime_ts + 80,
        )
        ins_call_sup = await engine.process_event(
            OSEvent(event_type="notification", source="org.telegram.messenger", title="Group", body="Check this meme", timestamp=daytime_ts + 85),
            now_ts=daytime_ts + 85,
        )
        assert ins_call_sup and ins_call_sup.suppressed and ins_call_sup.suppression_reason == "active_call"
        print("10_ACTIVE_CALL_SUPPRESS_OK:", ins_call_sup.suppression_reason)

        # 11. Quiet hours suppresses non-critical notification
        await engine.process_event(
            OSEvent(event_type="call_state", source="telephony", timestamp=night_ts + 30, metadata={"state": "idle"}),
            now_ts=night_ts + 30,
        )
        ins_quiet = await engine.process_event(
            OSEvent(event_type="notification", source="com.instagram.android", title="Insta", body="New like", timestamp=night_ts + 35),
            now_ts=night_ts + 35,
        )
        assert ins_quiet and ins_quiet.suppressed and ins_quiet.suppression_reason == "quiet_hours"
        print("11_QUIET_HOURS_OK:", ins_quiet.suppression_reason)

        store.close()

    # 12. FastAPI endpoint smoke test: payment gate + incoming call dismiss action
    from fastapi.testclient import TestClient
    import src.api.server as srv

    orig_use_llm = srv.insight_engine.use_llm
    srv.insight_engine.use_llm = False
    try:
        client = TestClient(srv.app)
        client.put("/preferences", json={"preferences": {"language": "Hinglish", "quiet_hours": "off"}})

        r_evt = client.post(
            "/events",
            json={
                "event_type": "sms",
                "source": "com.google.android.apps.messaging",
                "title": "Bank",
                "body": "Auto-debit of Rs 199 scheduled tomorrow for UPI user@ybl",
                "timestamp": time.time(),
            },
        )
        ins_data = r_evt.json()["insight"]
        assert ins_data["is_payment"] is True and ins_data["autonomy_level"] == "L3_gate"
        assert "user@ybl" not in ins_data["spoken_brief"]

        r_call = client.post(
            "/events",
            json={
                "event_type": "call_state",
                "source": "telephony",
                "timestamp": time.time(),
                "metadata": {"state": "ringing", "caller_name": "Dad"},
            },
        )
        call_ins = r_call.json()["insight"]
        assert call_ins["suggested_action"]["action_type"] == "answer_call"
        assert call_ins["suggested_action"]["dismiss_action_type"] == "reject_call"
        assert client.post(f"/insights/{call_ins['insight_id']}/dismiss").json()["status"] == "dismissed"
        print("12_API_ENDPOINTS_OK: payment_gate=L3_gate, call_answer_reject_wired")
    finally:
        srv.insight_engine.use_llm = orig_use_llm


if __name__ == "__main__":
    asyncio.run(main())
