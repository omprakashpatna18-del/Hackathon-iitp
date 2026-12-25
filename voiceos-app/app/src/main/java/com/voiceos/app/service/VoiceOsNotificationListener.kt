package com.voiceos.app.service

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

class VoiceOsNotificationListener : NotificationListenerService() {

    companion object {
        private val replyActions = ConcurrentHashMap<String, Notification.Action>()

        fun sendInlineReply(notificationKey: String, text: String): Pair<Boolean, String?> {
            val action = replyActions[notificationKey]
                ?: return false to "No cached reply action for notification"
            val inputs = action.remoteInputs ?: return false to "No RemoteInput available"
            return runCatching {
                val intent = Intent()
                val bundle = Bundle()
                for (ri in inputs) {
                    bundle.putCharSequence(ri.resultKey, text)
                }
                RemoteInput.addResultsToIntent(inputs, intent, bundle)
                action.actionIntent.send(VoiceOsForegroundService.appContext, 0, intent)
                true to null
            }.getOrElse { false to (it.message ?: "RemoteInput send failed") }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.isOngoing || sbn.packageName == packageName) return
        val notif = sbn.notification ?: return
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notif.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && body.isBlank()) return

        var hasInlineReply = false
        notif.actions?.forEach { action ->
            if (!action.remoteInputs.isNullOrEmpty() && action.actionIntent != null) {
                replyActions[sbn.key] = action
                hasInlineReply = true
            }
        }

        val event = buildJsonObject {
            put("type", "os_event")
            put("event_type", "notification")
            put("source", sbn.packageName)
            put("title", title)
            put("body", body)
            put("timestamp", System.currentTimeMillis() / 1000.0)
            put("metadata", buildJsonObject {
                put("notification_key", sbn.key)
                put("has_inline_reply", hasInlineReply)
            })
        }
        VoiceOsForegroundService.sendDeviceJson(event.toString())
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        replyActions.remove(sbn.key)
    }
}
