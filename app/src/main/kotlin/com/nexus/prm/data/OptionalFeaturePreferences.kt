package com.nexus.prm.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class OptionalFeature(
  val title: String,
  val description: String,
  val prefKey: String,
) {
  ROSTER_IMPORT(
    title = "Roster Import",
    description = "Import professional directories from ZIP and JSON files, including photographs and service details.",
    prefKey = "roster_import_enabled",
  ),
  CSV_DIRECTORY_CREATOR(
    title = "CSV Directory Creator",
    description = "Create reusable contact rosters from spreadsheets and photographs.",
    prefKey = "csv_directory_creator_enabled",
  ),
  ANDROID_CONTACTS_BULK_EXPORT(
    title = "Android Contacts Bulk Export",
    description = "Export multiple NexusOS profiles to Android Contacts with custom naming, photographs and duplicate handling.",
    prefKey = "android_contacts_bulk_export_enabled",
  ),
  ADVANCED_DATA_MANAGEMENT(
    title = "Advanced Data Management",
    description = "Review and organise directory data using advanced maintenance and bulk editing tools.",
    prefKey = "advanced_data_management_enabled",
  ),
  DEVELOPER_DIAGNOSTICS(
    title = "Developer Diagnostics",
    description = "View technical information and troubleshoot application issues.",
    prefKey = "developer_diagnostics_enabled",
  ),
}

data class OptionalFeatureState(
  val rosterImportEnabled: Boolean = false,
  val csvDirectoryCreatorEnabled: Boolean = false,
  val androidContactsBulkExportEnabled: Boolean = false,
  val advancedDataManagementEnabled: Boolean = false,
  val developerDiagnosticsEnabled: Boolean = false,
) {
  fun isEnabled(feature: OptionalFeature): Boolean = when (feature) {
    OptionalFeature.ROSTER_IMPORT -> rosterImportEnabled
    OptionalFeature.CSV_DIRECTORY_CREATOR -> csvDirectoryCreatorEnabled
    OptionalFeature.ANDROID_CONTACTS_BULK_EXPORT -> androidContactsBulkExportEnabled
    OptionalFeature.ADVANCED_DATA_MANAGEMENT -> advancedDataManagementEnabled
    OptionalFeature.DEVELOPER_DIAGNOSTICS -> developerDiagnosticsEnabled
  }

  val enabledCount: Int
    get() = OptionalFeature.entries.count { isEnabled(it) }

  val totalCount: Int
    get() = OptionalFeature.entries.size
}

interface OptionalFeatureStore {
  val state: StateFlow<OptionalFeatureState>
  fun setFeatureEnabled(feature: OptionalFeature, enabled: Boolean)
  fun setRosterImportEnabled(enabled: Boolean) = setFeatureEnabled(OptionalFeature.ROSTER_IMPORT, enabled)
  fun disableAll()
}

class SharedPreferencesOptionalFeatureStore(context: Context) : OptionalFeatureStore {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val _state = MutableStateFlow(load())
  override val state: StateFlow<OptionalFeatureState> = _state.asStateFlow()

  private fun load(): OptionalFeatureState = OptionalFeatureState(
    // All 5 features are disabled by default on fresh installs and upgrades without a saved preference
    rosterImportEnabled = prefs.getBoolean(OptionalFeature.ROSTER_IMPORT.prefKey, false),
    csvDirectoryCreatorEnabled = prefs.getBoolean(OptionalFeature.CSV_DIRECTORY_CREATOR.prefKey, false),
    androidContactsBulkExportEnabled = prefs.getBoolean(OptionalFeature.ANDROID_CONTACTS_BULK_EXPORT.prefKey, false),
    advancedDataManagementEnabled = prefs.getBoolean(OptionalFeature.ADVANCED_DATA_MANAGEMENT.prefKey, false),
    developerDiagnosticsEnabled = prefs.getBoolean(OptionalFeature.DEVELOPER_DIAGNOSTICS.prefKey, false),
  )

  override fun setFeatureEnabled(feature: OptionalFeature, enabled: Boolean) {
    prefs.edit().putBoolean(feature.prefKey, enabled).apply()
    val cur = _state.value
    _state.value = when (feature) {
      OptionalFeature.ROSTER_IMPORT -> cur.copy(rosterImportEnabled = enabled)
      OptionalFeature.CSV_DIRECTORY_CREATOR -> cur.copy(csvDirectoryCreatorEnabled = enabled)
      OptionalFeature.ANDROID_CONTACTS_BULK_EXPORT -> cur.copy(androidContactsBulkExportEnabled = enabled)
      OptionalFeature.ADVANCED_DATA_MANAGEMENT -> cur.copy(advancedDataManagementEnabled = enabled)
      OptionalFeature.DEVELOPER_DIAGNOSTICS -> cur.copy(developerDiagnosticsEnabled = enabled)
    }
  }

  override fun disableAll() {
    val editor = prefs.edit()
    OptionalFeature.entries.forEach { editor.putBoolean(it.prefKey, false) }
    editor.apply()
    _state.value = OptionalFeatureState()
  }

  companion object {
    const val PREFS_NAME = "nexus_optional_features_prefs"
  }
}
