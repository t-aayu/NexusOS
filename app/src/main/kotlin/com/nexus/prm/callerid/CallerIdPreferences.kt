package com.nexus.prm.callerid

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

enum class CallerIdStatus(val label: String) {
  OFF("Off"),
  SETUP_REQUIRED("Setup required"),
  ACTIVE("Active"),
}

object CallerIdPreferences {
  private const val PREFS_NAME = "nexus_caller_id_prefs"
  private const val KEY_ENABLED = "caller_id_enabled"
  private const val KEY_VOIP_ENABLED = "voip_caller_id_enabled"
  private const val KEY_DISMISS_DELAY_SECONDS = "caller_id_dismiss_delay_seconds"

  val DISMISS_DELAY_OPTIONS_SECONDS: List<Int> = listOf(0, 3, 5, 10, 15, 30)

  fun resolveStatus(enabled: Boolean, roleHeld: Boolean): CallerIdStatus = when {
    !enabled -> CallerIdStatus.OFF
    !roleHeld -> CallerIdStatus.SETUP_REQUIRED
    else -> CallerIdStatus.ACTIVE
  }

  fun getDismissDelaySeconds(context: Context): Int =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .getInt(KEY_DISMISS_DELAY_SECONDS, 0)
      .coerceIn(0, 60)

  fun setDismissDelaySeconds(context: Context, seconds: Int) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putInt(KEY_DISMISS_DELAY_SECONDS, seconds.coerceIn(0, 60))
      .apply()
  }

  fun isEnabled(context: Context): Boolean =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .getBoolean(KEY_ENABLED, false)

  fun setEnabled(context: Context, enabled: Boolean) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(KEY_ENABLED, enabled)
      .apply()
  }

  fun isVoipEnabled(context: Context): Boolean =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .getBoolean(KEY_VOIP_ENABLED, false)

  fun setVoipEnabled(context: Context, enabled: Boolean) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(KEY_VOIP_ENABLED, enabled)
      .apply()
  }

  fun isNotificationListenerEnabled(context: Context): Boolean {
    val enabledListeners = Settings.Secure.getString(
      context.contentResolver,
      "enabled_notification_listeners",
    ).orEmpty()
    if (enabledListeners.isBlank()) return false
    val expected = ComponentName(context, NexusVoipNotificationListener::class.java).flattenToString()
    return enabledListeners.split(':').any { it.equals(expected, ignoreCase = true) }
  }

  fun createNotificationListenerSettingsIntent(): Intent =
    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

  fun isRoleAvailable(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val roleManager = context.getSystemService(RoleManager::class.java) ?: return false
    return roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)
  }

  fun isRoleHeld(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val roleManager = context.getSystemService(RoleManager::class.java) ?: return false
    return roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
  }

  fun createRequestRoleIntent(context: Context): Intent? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    val roleManager = context.getSystemService(RoleManager::class.java) ?: return null
    if (!roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) return null
    return roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
  }
}
