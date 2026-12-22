package com.nexus.prm.callerid

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.nexus.prm.NexusApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal object VoipCallNotificationParser {
  val SUPPORTED_PACKAGES: Set<String> = setOf(
    "com.whatsapp",
    "com.whatsapp.w4b",
    "org.thoughtcrime.securesms",
    "org.telegram.messenger",
    "org.telegram.messenger.web",
    "com.google.android.apps.tachyon",
  )

  private val INCOMING_HINTS = listOf(
    "incoming",
    "voice call",
    "video call",
    "ringing",
  )

  private val NON_INCOMING_HINTS = listOf(
    "missed",
    "ended",
    "declined",
    "outgoing",
    "calling",
    "dialing",
    "reconnecting",
    "on hold",
  )

  fun extractCallerQuery(
    packageName: String,
    category: String?,
    flags: Int,
    title: String?,
    text: String?,
    subText: String?,
  ): String? {
    if (packageName !in SUPPORTED_PACKAGES) return null
    if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return null

    val caller = title?.trim().orEmpty()
    if (caller.isEmpty()) return null

    val body = listOfNotNull(text, subText).joinToString(" ").lowercase()
    val hasIncomingHint = INCOMING_HINTS.any { it in body }
    val isCallCategory = category == Notification.CATEGORY_CALL
    val isOngoingCall = (flags and Notification.FLAG_ONGOING_EVENT) != 0 && hasIncomingHint
    if (!isCallCategory && !isOngoingCall) return null

    if (!body.contains("incoming") && NON_INCOMING_HINTS.any { it in body }) {
      return null
    }

    return caller
  }
}

class NexusVoipNotificationListener : NotificationListenerService() {
  @Volatile
  private var activeVoipNotificationKey: String? = null

  @Volatile
  private var activeCellularNotificationKey: String? = null

  override fun onNotificationPosted(sbn: StatusBarNotification?) {
    if (sbn == null) return
    val notification = sbn.notification ?: return

    // Track non-VoIP dialer CATEGORY_CALL notifications so cellular calls also persist and
    // auto-dismiss when the call ends via Notification Access without requiring READ_PHONE_STATE.
    if (sbn.packageName !in VoipCallNotificationParser.SUPPORTED_PACKAGES) {
      if (CallerIdPreferences.isEnabled(this) &&
        notification.category == Notification.CATEGORY_CALL &&
        (notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
      ) {
        activeCellularNotificationKey = sbn.key
        CallerIdOverlayManager.onActiveCallNotificationObserved()
      }
      return
    }

    if (!CallerIdPreferences.isVoipEnabled(this)) return

    val extras = notification.extras
    val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
      ?: extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
    val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
    val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()

    val callerQuery = VoipCallNotificationParser.extractCallerQuery(
      packageName = sbn.packageName,
      category = notification.category,
      flags = notification.flags,
      title = title,
      text = text,
      subText = subText,
    ) ?: return

    val app = applicationContext as? NexusApp ?: return
    val key = sbn.key
    app.appScope.launch(Dispatchers.IO) {
      runCatching {
        val profiles = app.directoryRepository.profiles.value
        val match = CallerIdMatcher.findUnambiguousVoipMatch(callerQuery, profiles) ?: return@runCatching
        activeVoipNotificationKey = key
        CallerIdOverlayManager.showCallerCard(app, match, isVoip = true)
      }
    }
  }

  override fun onNotificationRemoved(sbn: StatusBarNotification?) {
    if (sbn == null) return
    if (sbn.key == activeVoipNotificationKey) {
      activeVoipNotificationKey = null
      CallerIdOverlayManager.onCallEnded(applicationContext)
    } else if (sbn.key == activeCellularNotificationKey) {
      activeCellularNotificationKey = null
      CallerIdOverlayManager.onCallEnded(applicationContext)
    }
  }
}
