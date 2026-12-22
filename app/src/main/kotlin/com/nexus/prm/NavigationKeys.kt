package com.nexus.prm

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object People : NavKey

@Serializable data class PersonDetail(val profileId: String) : NavKey

@Serializable data class PersonEdit(
  val profileId: String? = null,
  val focusNameOnOpen: Boolean = false,
) : NavKey

@Serializable data object Settings : NavKey

@Serializable data object BackupSettings : NavKey

@Serializable data object AppearanceSettings : NavKey

@Serializable data object CallerIdSettings : NavKey

@Serializable data object ContactImport : NavKey

@Serializable data object AutoImportRoute : NavKey

@Serializable data object RosterImportRoute : NavKey

@Serializable data object CsvImport : NavKey

@Serializable data class QuickImportReview(
  val initialText: String? = null,
  val vCardUriString: String? = null,
  val openFilePickerOnStart: Boolean = false,
) : NavKey

@Serializable data object Groups : NavKey

@Serializable data object OwnerCardRoute : NavKey

@Serializable data object OwnerCardEditRoute : NavKey

@Serializable data class GroupMembers(val groupId: String) : NavKey

@Serializable data class AndroidContactsExportRoute(val profileIds: List<String>? = null) : NavKey

@Serializable data object ExportHistoryRoute : NavKey

@Serializable data object OptionalFeaturesRoute : NavKey

@Serializable data object RosterImportSettingsRoute : NavKey

@Serializable data object CreateRosterAiRoute : NavKey

@Serializable data object CsvToRosterCreatorRoute : NavKey

@Serializable data object ValidateRosterRoute : NavKey

@Serializable data object AndroidContactsBulkExportConfigRoute : NavKey

@Serializable data object AdvancedDataManagementRoute : NavKey

@Serializable data object DeveloperDiagnosticsRoute : NavKey

@Serializable data object CallerIdPlacementEditorRoute : NavKey

@Serializable data object CallerIdTestSimulationRoute : NavKey

@Serializable data object RecycleBinRoute : NavKey
