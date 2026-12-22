package com.nexus.prm

import android.widget.Toast
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContactPage
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.nexus.prm.ui.export.AndroidContactsExportScreen
import com.nexus.prm.ui.export.ExportHistoryScreen
import com.nexus.prm.ui.groups.GroupsScreen
import com.nexus.prm.ui.groups.ManageGroupMembersDialog
import com.nexus.prm.ui.imports.AutoImportScreen
import com.nexus.prm.ui.imports.ContactImportScreen
import com.nexus.prm.ui.imports.CsvImportScreen
import com.nexus.prm.ui.imports.QuickImportReviewScreen
import com.nexus.prm.ui.imports.RosterImportScreen
import com.nexus.prm.ui.people.PeopleScreen
import com.nexus.prm.ui.people.PeopleViewModel
import com.nexus.prm.ui.profile.PersonDetailScreen
import com.nexus.prm.ui.profile.PersonEditScreen
import com.nexus.prm.ui.settings.AdvancedDataManagementScreen
import com.nexus.prm.ui.settings.AndroidContactsBulkExportConfigScreen
import com.nexus.prm.ui.settings.AppearanceScreen
import com.nexus.prm.ui.settings.BackupSettingsScreen
import com.nexus.prm.ui.settings.CallerIdPlacementEditorScreen
import com.nexus.prm.ui.settings.CallerIdSettingsScreen
import com.nexus.prm.ui.settings.CallerIdTestSimulationScreen
import com.nexus.prm.ui.settings.CreateRosterAiScreen
import com.nexus.prm.ui.settings.CsvToRosterCreatorScreen
import com.nexus.prm.ui.settings.DeveloperDiagnosticsScreen
import com.nexus.prm.ui.settings.OptionalFeaturesScreen
import com.nexus.prm.ui.settings.OwnerCardScreen
import com.nexus.prm.ui.settings.RecycleBinScreen
import com.nexus.prm.ui.settings.RosterImportSettingsScreen
import com.nexus.prm.ui.settings.SettingsScreen
import com.nexus.prm.ui.settings.ValidateRosterScreen

@Composable
fun MainNavigation(
  quickCaptureToken: Int = 0,
  callerProfileEvent: Pair<Int, String>? = null,
  quickImportEvent: Triple<Int, String?, String?>? = null,
) {
  val context = LocalContext.current
  val app = context.applicationContext as NexusApp
  val repository = app.directoryRepository
  val autoBackupManager = app.autoBackupManager
  val autoImportIgnoreStore = app.autoImportIgnoreStore
  val optionalFeatureStore = app.optionalFeatureStore
  val optionalFeatures by optionalFeatureStore.state.collectAsStateWithLifecycle()
  val androidContactsGateway = app.androidContactsGateway
  val androidExportHistoryStore = app.androidExportHistoryStore
  val androidContactsExporter = app.androidContactsExporter
  val backStack = rememberNavBackStack(People)
  val peopleViewModel: PeopleViewModel = viewModel { PeopleViewModel(repository) }
  val peopleListState = rememberLazyListState()
  var handledQuickCaptureToken by rememberSaveable { mutableIntStateOf(0) }
  var handledCallerProfileToken by rememberSaveable { mutableIntStateOf(0) }
  var handledQuickImportToken by rememberSaveable { mutableIntStateOf(0) }

  LaunchedEffect(quickCaptureToken) {
    if (quickCaptureToken > handledQuickCaptureToken) {
      handledQuickCaptureToken = quickCaptureToken
      val top = backStack.lastOrNull()
      if (top !is PersonEdit || top.profileId != null) {
        backStack.add(PersonEdit(profileId = null, focusNameOnOpen = true))
      }
    }
  }

  LaunchedEffect(callerProfileEvent) {
    if (callerProfileEvent != null && callerProfileEvent.first > handledCallerProfileToken) {
      handledCallerProfileToken = callerProfileEvent.first
      val targetId = callerProfileEvent.second
      val top = backStack.lastOrNull()
      if (top !is PersonDetail || top.profileId != targetId) {
        backStack.add(PersonDetail(profileId = targetId))
      }
    }
  }

  LaunchedEffect(quickImportEvent) {
    if (quickImportEvent != null && quickImportEvent.first > handledQuickImportToken) {
      handledQuickImportToken = quickImportEvent.first
      backStack.add(
        QuickImportReview(
          initialText = quickImportEvent.second,
          vCardUriString = quickImportEvent.third,
        ),
      )
    }
  }

  val selectedTab = when {
    backStack.size == 1 -> DirectoryTab.PEOPLE
    backStack.size == 2 && backStack.lastOrNull() == Groups -> DirectoryTab.GROUPS
    backStack.size == 2 && backStack.lastOrNull() == OwnerCardRoute -> DirectoryTab.MY_CARD
    else -> null
  }

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    bottomBar = {
      if (selectedTab != null) {
        NavigationBar {
          DirectoryTab.entries.forEach { tab ->
            NavigationBarItem(
              selected = selectedTab == tab,
              onClick = {
                if (tab != selectedTab) {
                  if (backStack.size > 1) backStack.removeLastOrNull()
                  if (tab.route != People) backStack.add(tab.route)
                }
              },
              icon = { Icon(tab.icon, contentDescription = null) },
              label = { Text(tab.label) },
            )
          }
        }
      }
    },
  ) { padding ->
    NavDisplay(
      backStack = backStack,
      modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
      onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
      entryDecorators = listOf(
        rememberSaveableStateHolderNavEntryDecorator(),
        rememberViewModelStoreNavEntryDecorator(),
      ),
      entryProvider = entryProvider {
        entry<People> {
          PeopleScreen(
            viewModel = peopleViewModel,
            onAddClick = { backStack.add(PersonEdit(profileId = null)) },
            onPersonClick = { id -> backStack.add(PersonDetail(profileId = id)) },
            onEditClick = { id -> backStack.add(PersonEdit(profileId = id)) },
            onSettingsClick = { backStack.add(Settings) },
            onAutoImportClick = { backStack.add(AutoImportRoute) },
            onImportContactsClick = { backStack.add(ContactImport) },
            onImportCsvClick = { backStack.add(CsvImport) },
            onImportVCardClick = { backStack.add(QuickImportReview(openFilePickerOnStart = true)) },
            showRosterImport = optionalFeatures.rosterImportEnabled,
            onImportRosterClick = {
              if (optionalFeatures.rosterImportEnabled) {
                backStack.add(RosterImportRoute)
              }
            },
            bulkExportEnabled = optionalFeatures.androidContactsBulkExportEnabled,
            onExportToAndroidContacts = { ids -> backStack.add(AndroidContactsExportRoute(profileIds = ids)) },
            listState = peopleListState,
          )
        }
        entry<PersonDetail> { key ->
          PersonDetailScreen(
            profileId = key.profileId,
            repository = repository,
            gateway = androidContactsGateway,
            historyStore = androidExportHistoryStore,
            onBack = { backStack.removeLastOrNull() },
            onEdit = { id -> backStack.add(PersonEdit(profileId = id)) },
            onOpenProfile = { id -> backStack.add(PersonDetail(profileId = id)) },
            onExportToAndroidContacts = { id ->
              backStack.add(AndroidContactsExportRoute(profileIds = listOf(id)))
            },
          )
        }
        entry<PersonEdit> { key ->
          PersonEditScreen(
            profileId = key.profileId,
            focusNameOnOpen = key.focusNameOnOpen,
            repository = repository,
            onBack = { backStack.removeLastOrNull() },
            onSaved = { savedId ->
              backStack.removeLastOrNull()
              if (key.profileId == null) {
                backStack.add(PersonDetail(profileId = savedId))
              }
            },
          )
        }
        entry<Settings> {
          val trashedProfiles by repository.trashedProfiles.collectAsStateWithLifecycle()
          SettingsScreen(
            onBack = { backStack.removeLastOrNull() },
            onOpenBackups = { backStack.add(BackupSettings) },
            recycleBinCount = trashedProfiles.size,
            onOpenRecycleBin = { backStack.add(RecycleBinRoute) },
            bulkExportEnabled = optionalFeatures.androidContactsBulkExportEnabled,
            onOpenExportToAndroidContacts = { backStack.add(AndroidContactsExportRoute(profileIds = null)) },
            onOpenOptionalFeatures = { backStack.add(OptionalFeaturesRoute) },
            onOpenAppearance = { backStack.add(AppearanceSettings) },
            onOpenCallerId = { backStack.add(CallerIdSettings) },
            onOpenOwnerCard = { backStack.add(OwnerCardRoute) },
          )
        }
        entry<RecycleBinRoute> {
          RecycleBinScreen(
            repository = repository,
            onBack = { backStack.removeLastOrNull() },
          )
        }
        entry<BackupSettings> {
          BackupSettingsScreen(
            repository = repository,
            autoBackupManager = autoBackupManager,
            onBack = { backStack.removeLastOrNull() },
          )
        }
        entry<AppearanceSettings> {
          AppearanceScreen(onBack = { backStack.removeLastOrNull() })
        }
        entry<CallerIdSettings> {
          CallerIdSettingsScreen(
            onBack = { backStack.removeLastOrNull() },
            onOpenCardPlacement = { backStack.add(CallerIdPlacementEditorRoute) },
            onOpenTestCallerId = { backStack.add(CallerIdTestSimulationRoute) },
          )
        }
        entry<ContactImport> {
          ContactImportScreen(
            repository = repository,
            onBack = { backStack.removeLastOrNull() },
            onImported = { summary ->
              Toast.makeText(context, summary, Toast.LENGTH_LONG).show()
              backStack.removeLastOrNull()
            },
          )
        }
        entry<AutoImportRoute> {
          AutoImportScreen(
            repository = repository,
            ignoreStore = autoImportIgnoreStore,
            onBack = { backStack.removeLastOrNull() },
            onImported = { summary ->
              Toast.makeText(context, summary, Toast.LENGTH_LONG).show()
              backStack.removeLastOrNull()
            },
          )
        }
        entry<RosterImportRoute> {
          RosterImportScreen(
            repository = repository,
            rosterImportEnabled = optionalFeatures.rosterImportEnabled,
            onOpenOptionalFeaturesSettings = {
              backStack.removeLastOrNull()
              backStack.add(RosterImportSettingsRoute)
            },
            onDisableRosterImport = {
              optionalFeatureStore.setRosterImportEnabled(false)
            },
            onBack = { backStack.removeLastOrNull() },
            onViewImportedContacts = { ids ->
              peopleViewModel.setTemporaryProfileIdsFilter(ids)
              backStack.removeLastOrNull()
            },
          )
        }
        entry<CsvImport> {
          CsvImportScreen(
            repository = repository,
            onBack = { backStack.removeLastOrNull() },
            onImported = { summary ->
              Toast.makeText(context, summary, Toast.LENGTH_LONG).show()
              backStack.removeLastOrNull()
            },
          )
        }
        entry<QuickImportReview> { key ->
          QuickImportReviewScreen(
            repository = repository,
            initialText = key.initialText,
            vCardUriString = key.vCardUriString,
            openFilePickerOnStart = key.openFilePickerOnStart,
            onBack = { backStack.removeLastOrNull() },
            onSaved = { savedId ->
              backStack.removeLastOrNull()
              backStack.add(PersonDetail(profileId = savedId))
            },
          )
        }
        entry<Groups> {
          GroupsScreen(
            repository = repository,
            onOpenGroup = { id -> backStack.add(GroupMembers(id)) },
          )
        }
        entry<GroupMembers> { key ->
          val groups by repository.groups.collectAsStateWithLifecycle()
          val group = groups.firstOrNull { it.id == key.groupId }
          if (group == null) {
            LaunchedEffect(key) {
              if (backStack.lastOrNull() == key) backStack.removeLastOrNull()
            }
          } else {
            val groupViewModel: PeopleViewModel = viewModel {
              PeopleViewModel(repository, groupId = key.groupId)
            }
            var showMembersDialog by rememberSaveable { mutableStateOf(false) }
            PeopleScreen(
              viewModel = groupViewModel,
              onPersonClick = { id -> backStack.add(PersonDetail(profileId = id)) },
              onEditClick = { id -> backStack.add(PersonEdit(profileId = id)) },
              bulkExportEnabled = optionalFeatures.androidContactsBulkExportEnabled,
              onExportToAndroidContacts = { ids -> backStack.add(AndroidContactsExportRoute(profileIds = ids)) },
              group = group,
              onBack = { backStack.removeLastOrNull() },
              onManageMembers = { showMembersDialog = true },
            )
            if (showMembersDialog) {
              ManageGroupMembersDialog(
                repository = repository,
                group = group,
                onDismiss = { showMembersDialog = false },
              )
            }
          }
        }
        entry<OwnerCardRoute> {
          OwnerCardScreen(
            repository = repository,
            onBack = if (backStack.getOrNull(1) == OwnerCardRoute) null else {
              { backStack.removeLastOrNull() }
            },
            onEdit = { backStack.add(OwnerCardEditRoute) },
          )
        }
        entry<OwnerCardEditRoute> {
          OwnerCardScreen(
            repository = repository,
            editing = true,
            onBack = { backStack.removeLastOrNull() },
          )
        }
        entry<AndroidContactsExportRoute> { key ->
          AndroidContactsExportScreen(
            repository = repository,
            gateway = androidContactsGateway,
            exporter = androidContactsExporter,
            historyStore = androidExportHistoryStore,
            initialProfileIds = key.profileIds,
            bulkExportEnabled = optionalFeatures.androidContactsBulkExportEnabled,
            onOpenOptionalFeatures = {
              backStack.removeLastOrNull()
              backStack.add(OptionalFeaturesRoute)
            },
            onBack = { backStack.removeLastOrNull() },
            onOpenHistory = { backStack.add(ExportHistoryRoute) },
          )
        }
        entry<ExportHistoryRoute> {
          ExportHistoryScreen(
            gateway = androidContactsGateway,
            exporter = androidContactsExporter,
            historyStore = androidExportHistoryStore,
            onBack = { backStack.removeLastOrNull() },
          )
        }
        entry<OptionalFeaturesRoute> {
          OptionalFeaturesScreen(
            optionalFeatureStore = optionalFeatureStore,
            onBack = { backStack.removeLastOrNull() },
            onOpenRosterImportSettings = { backStack.add(RosterImportSettingsRoute) },
            onOpenCsvCreator = { backStack.add(CsvToRosterCreatorRoute) },
            onOpenBulkExportConfig = { backStack.add(AndroidContactsBulkExportConfigRoute) },
            onOpenAdvancedData = { backStack.add(AdvancedDataManagementRoute) },
            onOpenDiagnostics = { backStack.add(DeveloperDiagnosticsRoute) },
          )
        }
        entry<RosterImportSettingsRoute> {
          RosterImportSettingsScreen(
            optionalFeatureStore = optionalFeatureStore,
            onBack = { backStack.removeLastOrNull() },
            onOpenImportRoster = { backStack.add(RosterImportRoute) },
            onOpenValidateRoster = { backStack.add(ValidateRosterRoute) },
            onOpenCreateUsingAi = { backStack.add(CreateRosterAiRoute) },
            onOpenCreateFromCsv = { backStack.add(CsvToRosterCreatorRoute) },
          )
        }
        entry<CreateRosterAiRoute> {
          CreateRosterAiScreen(onBack = { backStack.removeLastOrNull() })
        }
        entry<CsvToRosterCreatorRoute> {
          CsvToRosterCreatorScreen(
            optionalFeatureStore = optionalFeatureStore,
            onBack = { backStack.removeLastOrNull() },
            onOpenImportRoster = { backStack.add(RosterImportRoute) },
            onOpenOptionalFeatures = {
              backStack.removeLastOrNull()
              backStack.add(OptionalFeaturesRoute)
            },
          )
        }
        entry<ValidateRosterRoute> {
          ValidateRosterScreen(
            repository = repository,
            optionalFeatureStore = optionalFeatureStore,
            onBack = { backStack.removeLastOrNull() },
            onContinueToImport = { backStack.add(RosterImportRoute) },
          )
        }
        entry<AndroidContactsBulkExportConfigRoute> {
          AndroidContactsBulkExportConfigScreen(
            optionalFeatureStore = optionalFeatureStore,
            onBack = { backStack.removeLastOrNull() },
            onOpenBulkExport = { backStack.add(AndroidContactsExportRoute(profileIds = null)) },
            onOpenExportHistory = { backStack.add(ExportHistoryRoute) },
          )
        }
        entry<AdvancedDataManagementRoute> {
          AdvancedDataManagementScreen(
            repository = repository,
            optionalFeatureStore = optionalFeatureStore,
            onBack = { backStack.removeLastOrNull() },
            onOpenProfile = { id -> backStack.add(PersonDetail(profileId = id)) },
            onOpenOptionalFeatures = {
              backStack.removeLastOrNull()
              backStack.add(OptionalFeaturesRoute)
            },
          )
        }
        entry<DeveloperDiagnosticsRoute> {
          DeveloperDiagnosticsScreen(
            repository = repository,
            autoBackupManager = autoBackupManager,
            optionalFeatureStore = optionalFeatureStore,
            onBack = { backStack.removeLastOrNull() },
            onOpenOptionalFeatures = {
              backStack.removeLastOrNull()
              backStack.add(OptionalFeaturesRoute)
            },
          )
        }
        entry<CallerIdPlacementEditorRoute> {
          CallerIdPlacementEditorScreen(
            onBack = { backStack.removeLastOrNull() },
          )
        }
        entry<CallerIdTestSimulationRoute> {
          CallerIdTestSimulationScreen(
            onBack = { backStack.removeLastOrNull() },
          )
        }
      },
    )
  }
}

private enum class DirectoryTab(
  val label: String,
  val route: NavKey,
  val icon: ImageVector,
) {
  PEOPLE("People", People, Icons.Outlined.Person),
  GROUPS("Groups", Groups, Icons.Outlined.Group),
  MY_CARD("My Card", OwnerCardRoute, Icons.Outlined.ContactPage),
}
