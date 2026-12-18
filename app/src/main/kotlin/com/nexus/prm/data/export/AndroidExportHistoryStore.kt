package com.nexus.prm.data.export

import android.content.Context
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

interface AndroidExportHistoryStore {
  val state: StateFlow<ExportHistoryState>
  fun recordOperation(operation: ExportHistoryOperation)
  fun markOperationUndone(operationId: String, undoneAtEpochMs: Long)
  fun clearHistory()
  fun savePreferences(preferences: ExportPreferencesSnapshot)
  fun latestLinkByProfileId(): Map<String, ExportedContactRecord>
  fun invalidateForDeviceMigration(newDeviceInstallationId: String)
}

class SharedPreferencesExportHistoryStore(context: Context) : AndroidExportHistoryStore {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  private val _state = MutableStateFlow(loadOrInit())
  override val state: StateFlow<ExportHistoryState> = _state.asStateFlow()

  private fun loadOrInit(): ExportHistoryState {
    val raw = prefs.getString(KEY_STATE, null)
    val parsed = raw?.let {
      runCatching { json.decodeFromString<ExportHistoryState>(it) }.getOrNull()
    }
    return if (parsed != null && parsed.deviceInstallationId.isNotBlank()) {
      parsed
    } else {
      val fresh = ExportHistoryState(deviceInstallationId = UUID.randomUUID().toString())
      // Write directly to SharedPreferences — do NOT touch _state before its initializer finishes
      prefs.edit().putString(KEY_STATE, json.encodeToString(fresh)).apply()
      fresh
    }
  }

  private fun persist(next: ExportHistoryState) {
    prefs.edit().putString(KEY_STATE, json.encodeToString(next)).apply()
    _state.value = next
  }

  override fun recordOperation(operation: ExportHistoryOperation) {
    val current = _state.value
    // Keep latest 50 export operations for lightweight local storage
    val updatedOps = (listOf(operation) + current.operations.filterNot { it.operationId == operation.operationId }).take(50)
    persist(current.copy(operations = updatedOps))
  }

  override fun markOperationUndone(operationId: String, undoneAtEpochMs: Long) {
    val current = _state.value
    val updatedOps = current.operations.map { op ->
      if (op.operationId == operationId) op.copy(undoneAtEpochMs = undoneAtEpochMs) else op
    }
    persist(current.copy(operations = updatedOps))
  }

  override fun clearHistory() {
    val current = _state.value
    // Deleting export history NEVER deletes Android contacts
    persist(current.copy(operations = emptyList()))
  }

  override fun savePreferences(preferences: ExportPreferencesSnapshot) {
    val current = _state.value
    persist(current.copy(preferences = preferences))
  }

  override fun latestLinkByProfileId(): Map<String, ExportedContactRecord> {
    val map = linkedMapOf<String, ExportedContactRecord>()
    for (op in _state.value.operations) {
      if (op.undoneAtEpochMs != null) continue
      for (rec in op.records) {
        if ((rec.outcome == ExportRecordOutcome.CREATED || rec.outcome == ExportRecordOutcome.UPDATED) &&
          rec.rawContactId != null &&
          rec.profileId !in map
        ) {
          map[rec.profileId] = rec
        }
      }
    }
    return map
  }

  override fun invalidateForDeviceMigration(newDeviceInstallationId: String) {
    val current = _state.value
    if (current.deviceInstallationId != newDeviceInstallationId) {
      persist(
        ExportHistoryState(
          deviceInstallationId = newDeviceInstallationId,
          operations = emptyList(),
          preferences = current.preferences.copy(preferredAccount = null, preferredGroupByAccountKey = emptyMap()),
        ),
      )
    }
  }

  companion object {
    private const val PREFS_NAME = "nexus_android_export_history_prefs"
    private const val KEY_STATE = "export_history_state_json"
  }
}
