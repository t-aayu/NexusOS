package com.nexus.prm.ui.export

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.DirectoryRepository
import com.nexus.prm.data.PersonProfile
import com.nexus.prm.data.export.AndroidContactsExporter
import com.nexus.prm.data.export.AndroidContactsGateway
import com.nexus.prm.data.export.AndroidContactsProviderGateway
import com.nexus.prm.data.export.AndroidExportEngine
import com.nexus.prm.data.export.AndroidExportHistoryStore
import com.nexus.prm.data.export.AndroidGroupInfo
import com.nexus.prm.data.export.AndroidNotesFormatter
import com.nexus.prm.data.export.ContactNamingFormatter
import com.nexus.prm.data.export.ExistingAndroidRawContact
import com.nexus.prm.data.export.ExportAccountDestination
import com.nexus.prm.data.export.ExportClassification
import com.nexus.prm.data.export.ExportConflictField
import com.nexus.prm.data.export.ExportExecutionSummary
import com.nexus.prm.data.export.ExportFieldChoice
import com.nexus.prm.data.export.ExportFieldSelection
import com.nexus.prm.data.export.ExportItemAction
import com.nexus.prm.data.export.ExportNamingPreset
import com.nexus.prm.data.export.ExportPreviewItem
import com.nexus.prm.data.export.UndoEligibilityPlan
import com.nexus.prm.data.export.UndoExecutionSummary
import com.nexus.prm.ui.components.ProfileAvatar
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ExportPreviewFilter(val label: String) {
  ALL("All"),
  NEW("New"),
  UPDATES("Updates"),
  SAVED("Saved"),
  CONFLICTS("Conflicts"),
  SKIPPED("Skipped"),
}

private enum class ExportScreenStage {
  PERMISSION_REQUIRED,
  LOADING,
  PREVIEW,
  RUNNING,
  COMPLETED,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AndroidContactsExportScreen(
  repository: DirectoryRepository,
  gateway: AndroidContactsGateway,
  exporter: AndroidContactsExporter,
  historyStore: AndroidExportHistoryStore,
  initialProfileIds: List<String>? = null,
  bulkExportEnabled: Boolean = true,
  onOpenOptionalFeatures: () -> Unit = {},
  onBack: () -> Unit,
  onOpenHistory: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val allProfiles by repository.profiles.collectAsStateWithLifecycle()
  val nexusGroups by repository.groups.collectAsStateWithLifecycle()
  val historyState by historyStore.state.collectAsStateWithLifecycle()

  val isSingleProfileMode = initialProfileIds != null && initialProfileIds.size == 1
  if (!isSingleProfileMode && !bulkExportEnabled) {
    Scaffold(
      topBar = {
        TopAppBar(
          title = { Text("Android Contacts Bulk Export") },
          navigationIcon = {
            IconButton(onClick = onBack) {
              Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
          },
        )
      },
    ) { innerPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(
          "Android Contacts Bulk Export is disabled. You can enable it in Settings \u2192 Optional Features. Individual 'Save to Android Contacts' and previous export history remain available.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onOpenOptionalFeatures, modifier = Modifier.fillMaxWidth()) {
          Text("Open Settings")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onOpenHistory, modifier = Modifier.fillMaxWidth()) {
          Text("View Export History")
        }
      }
    }
    return
  }
  val lockedProfileIdSet = remember(initialProfileIds) { initialProfileIds?.toSet() }

  var stage by remember {
    mutableStateOf(
      if (gateway.hasReadPermission() && gateway.hasWritePermission()) {
        ExportScreenStage.LOADING
      } else {
        ExportScreenStage.PERMISSION_REQUIRED
      },
    )
  }
  var showPermissionRationale by remember { mutableStateOf(false) }
  var permissionDeniedOnce by remember { mutableStateOf(false) }

  // Configuration state
  var availableAccounts by remember { mutableStateOf<List<ExportAccountDestination>>(emptyList()) }
  var selectedDestination by remember { mutableStateOf<ExportAccountDestination?>(null) }
  var accountGroups by remember { mutableStateOf<List<AndroidGroupInfo>>(emptyList()) }
  var selectedGroupTitle by remember { mutableStateOf("") }
  var showNewGroupDialog by remember { mutableStateOf(false) }

  val savedPrefs = historyState.preferences
  var namingPreset by remember {
    mutableStateOf(
      runCatching { ExportNamingPreset.valueOf(savedPrefs.namingPresetName) }
        .getOrDefault(ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS),
    )
  }
  var customTemplate by remember { mutableStateOf(savedPrefs.customNamingTemplate) }
  // Sensitive fields are ALWAYS reset to default OFF each session (Section 7)
  var fieldSelection by remember { mutableStateOf(ExportFieldSelection()) }

  // Source directory filters (when not locked to specific IDs)
  var filterService by remember { mutableStateOf<String?>(null) }
  var filterBatch by remember { mutableStateOf<String?>(null) }
  var filterCadre by remember { mutableStateOf<String?>(null) }
  var filterCategory by remember { mutableStateOf<String?>(null) }
  var filterTag by remember { mutableStateOf<String?>(null) }
  var filterGroupId by remember { mutableStateOf<String?>(null) }
  var filterFavouritesOnly by remember { mutableStateOf(false) }
  var filterOnlyInNexus by remember { mutableStateOf(false) }
  var filterPreviouslyExportedChanged by remember { mutableStateOf(false) }
  var showSourceFiltersSheet by remember { mutableStateOf(false) }

  // Config expanders
  var configExpanded by remember { mutableStateOf(true) }
  var fieldsExpanded by remember { mutableStateOf(false) }

  // Preview state
  var existingRawContacts by remember { mutableStateOf<List<ExistingAndroidRawContact>>(emptyList()) }
  var previewItems by remember { mutableStateOf<List<ExportPreviewItem>>(emptyList()) }
  var activeFilter by remember { mutableStateOf(ExportPreviewFilter.ALL) }
  var searchQuery by remember { mutableStateOf("") }
  var inspectingItemId by remember { mutableStateOf<String?>(null) }
  var statusMessage by remember { mutableStateOf("Checking existing contacts...") }

  // Execution state
  var cancelFlag by remember { mutableStateOf(AtomicBoolean(false)) }
  var progressMessage by remember { mutableStateOf("") }
  var progressDone by remember { mutableIntStateOf(0) }
  var progressTotal by remember { mutableIntStateOf(0) }
  var completionSummary by remember { mutableStateOf<ExportExecutionSummary?>(null) }
  var exportRunning by remember { mutableStateOf(false) }

  // Post-completion undo dialog state
  var undoPlan by remember { mutableStateOf<UndoEligibilityPlan?>(null) }
  var undoSummary by remember { mutableStateOf<UndoExecutionSummary?>(null) }

  // Determine source profiles after directory filters
  val sourceProfiles = remember(
    allProfiles,
    lockedProfileIdSet,
    filterService,
    filterBatch,
    filterCadre,
    filterCategory,
    filterTag,
    filterGroupId,
    filterFavouritesOnly,
  ) {
    val base = if (lockedProfileIdSet != null) {
      allProfiles.filter { it.id in lockedProfileIdSet }
    } else {
      allProfiles
    }
    base.filter { p ->
      val selectedGroup = filterGroupId?.let { gid -> nexusGroups.firstOrNull { it.id == gid } }
      (filterService == null || p.service.equals(filterService, ignoreCase = true)) &&
        (filterBatch == null || p.serviceBatch.equals(filterBatch, ignoreCase = true)) &&
        (filterCadre == null || p.cadre.equals(filterCadre, ignoreCase = true)) &&
        (filterCategory == null || p.categoryLabel().equals(filterCategory, ignoreCase = true)) &&
        (filterTag == null || p.tags.any { it.equals(filterTag, ignoreCase = true) }) &&
        (selectedGroup == null || p.id in selectedGroup.memberIds) &&
        (!filterFavouritesOnly || p.isFavourite)
    }
  }

  fun loadContactsAndBuildPreview(overrideProfileIds: Set<String>? = null) {
    scope.launch {
      stage = ExportScreenStage.LOADING
      statusMessage = "Checking existing contacts..."
      val loadResult = runCatching {
        val result = withContext(Dispatchers.IO) {
          val accounts = gateway.discoverWritableAccounts()
          val raws = gateway.readAllRawContacts()
          accounts to raws
        }
        availableAccounts = result.first
        existingRawContacts = result.second

        // Revalidate preferred account or fall back to first writable account
        val prefAcc = historyStore.state.value.preferences.preferredAccount
        val resolvedDest = selectedDestination?.takeIf { d -> availableAccounts.any { it.accountKey == d.accountKey } }
          ?: prefAcc?.takeIf { d -> availableAccounts.any { it.accountKey == d.accountKey } }
          ?: availableAccounts.firstOrNull()
        selectedDestination = resolvedDest

        if (resolvedDest != null) {
          accountGroups = withContext(Dispatchers.IO) {
            runCatching { gateway.readGroupsForAccount(resolvedDest) }.getOrDefault(emptyList())
          }
          val savedGroup = historyStore.state.value.preferences.preferredGroupByAccountKey[resolvedDest.accountKey]
          if (selectedGroupTitle.isBlank() && !savedGroup.isNullOrBlank()) {
            selectedGroupTitle = savedGroup
          }
        }

        val targetGroupId = accountGroups.firstOrNull {
          it.title.equals(selectedGroupTitle.trim(), ignoreCase = true)
        }?.groupId

        val profilesToPreview = if (overrideProfileIds != null) {
          allProfiles.filter { it.id in overrideProfileIds }
        } else {
          sourceProfiles
        }

        statusMessage = "Preparing ${profilesToPreview.size} profiles..."
        val links = historyStore.latestLinkByProfileId()
        withContext(Dispatchers.Default) {
          AndroidExportEngine.buildPreview(
            profiles = profilesToPreview,
            existingRawContacts = existingRawContacts,
            destination = resolvedDest,
            namingPreset = namingPreset,
            customTemplate = customTemplate,
            fieldSelection = fieldSelection,
            exportLinksByProfileId = links,
            targetGroupId = targetGroupId,
          )
        }
      }
      previewItems = loadResult.getOrDefault(emptyList())
      stage = ExportScreenStage.PREVIEW
    }
  }

  // Recalculate preview whenever configuration or source profiles change while in PREVIEW
  LaunchedEffect(
    stage,
    sourceProfiles,
    selectedDestination,
    namingPreset,
    customTemplate,
    fieldSelection,
    selectedGroupTitle,
    filterOnlyInNexus,
    filterPreviouslyExportedChanged,
  ) {
    if (stage != ExportScreenStage.PREVIEW) return@LaunchedEffect
    if (namingPreset == ExportNamingPreset.CUSTOM && ContactNamingFormatter.validateTemplate(customTemplate) != null) {
      return@LaunchedEffect
    }
    val links = historyStore.latestLinkByProfileId()
    val targetGroupId = accountGroups.firstOrNull {
      it.title.equals(selectedGroupTitle.trim(), ignoreCase = true)
    }?.groupId
    val rebuilt = withContext(Dispatchers.Default) {
      val all = AndroidExportEngine.buildPreview(
        profiles = sourceProfiles,
        existingRawContacts = existingRawContacts,
        destination = selectedDestination,
        namingPreset = namingPreset,
        customTemplate = customTemplate,
        fieldSelection = fieldSelection,
        exportLinksByProfileId = links,
        targetGroupId = targetGroupId,
      )
      all.filter { item ->
        val passOnlyNexus = !filterOnlyInNexus || item.classification == ExportClassification.NEW
        val passPrevChanged = !filterPreviouslyExportedChanged ||
          (item.profile.id in links && item.classification != ExportClassification.ALREADY_SAVED)
        passOnlyNexus && passPrevChanged
      }
    }
    previewItems = rebuilt
  }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions(),
  ) { grants ->
    val readOk = grants[Manifest.permission.READ_CONTACTS] == true || gateway.hasReadPermission()
    val writeOk = grants[Manifest.permission.WRITE_CONTACTS] == true || gateway.hasWritePermission()
    if (readOk && writeOk) {
      loadContactsAndBuildPreview()
    } else {
      permissionDeniedOnce = true
      stage = ExportScreenStage.PERMISSION_REQUIRED
    }
  }

  LaunchedEffect(Unit) {
    if (gateway.hasReadPermission() && gateway.hasWritePermission()) {
      loadContactsAndBuildPreview()
    } else {
      stage = ExportScreenStage.PERMISSION_REQUIRED
    }
  }

  val templateError = remember(namingPreset, customTemplate) {
    if (namingPreset == ExportNamingPreset.CUSTOM) {
      ContactNamingFormatter.validateTemplate(customTemplate)
    } else {
      null
    }
  }

  // Visible filtered items
  val filteredItems = remember(previewItems, activeFilter, searchQuery) {
    val q = searchQuery.trim().lowercase(Locale.ROOT)
    previewItems.filter { item ->
      val passFilter = when (activeFilter) {
        ExportPreviewFilter.ALL -> true
        ExportPreviewFilter.NEW -> item.classification == ExportClassification.NEW
        ExportPreviewFilter.UPDATES -> item.classification == ExportClassification.SAFE_UPDATE
        ExportPreviewFilter.SAVED -> item.classification == ExportClassification.ALREADY_SAVED
        ExportPreviewFilter.CONFLICTS -> item.classification == ExportClassification.CONFLICT ||
          item.classification == ExportClassification.AMBIGUOUS
        ExportPreviewFilter.SKIPPED -> !item.selected ||
          item.classification == ExportClassification.READ_ONLY ||
          item.classification == ExportClassification.INVALID
      }
      if (!passFilter) return@filter false
      if (q.isEmpty()) return@filter true
      item.proposedDisplayName.lowercase(Locale.ROOT).contains(q) ||
        item.profile.name.lowercase(Locale.ROOT).contains(q) ||
        item.profile.service.lowercase(Locale.ROOT).contains(q) ||
        item.profile.cadre.lowercase(Locale.ROOT).contains(q) ||
        item.profile.allPhoneValues().any { it.lowercase(Locale.ROOT).contains(q) }
    }
  }

  val readyToExportCount = remember(previewItems) {
    previewItems.count {
      it.selected && it.isEligibleForExport && !it.hasUnresolvedConflict && it.action != ExportItemAction.SKIP
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = if (isSingleProfileMode) "Save to Android Contacts" else "Export to Android Contacts",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        },
        navigationIcon = {
          IconButton(onClick = onBack, enabled = stage != ExportScreenStage.RUNNING) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          if (stage == ExportScreenStage.PREVIEW && lockedProfileIdSet == null) {
            IconButton(onClick = { showSourceFiltersSheet = true }) {
              Icon(Icons.Outlined.FilterList, contentDescription = "Filter directory")
            }
          }
          if (stage != ExportScreenStage.RUNNING) {
            IconButton(onClick = onOpenHistory) {
              Icon(Icons.Outlined.History, contentDescription = "Export history")
            }
          }
        },
      )
    },
    bottomBar = {
      if (stage == ExportScreenStage.PREVIEW) {
        Surface(
          tonalElevation = 3.dp,
          shadowElevation = 6.dp,
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .navigationBarsPadding()
              .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedButton(
              onClick = onBack,
              modifier = Modifier.weight(0.35f),
            ) {
              Text("Cancel")
            }
            Button(
              onClick = {
                val dest = selectedDestination ?: return@Button
                if (exportRunning || readyToExportCount == 0 || templateError != null) return@Button
                exportRunning = true
                // Save only non-sensitive preferences (account, naming, group per account)
                val currentPrefs = historyStore.state.value.preferences
                val updatedGroups = currentPrefs.preferredGroupByAccountKey.toMutableMap()
                if (selectedGroupTitle.isNotBlank()) {
                  updatedGroups[dest.accountKey] = selectedGroupTitle.trim()
                } else {
                  updatedGroups.remove(dest.accountKey)
                }
                historyStore.savePreferences(
                  currentPrefs.copy(
                    preferredAccount = dest,
                    namingPresetName = namingPreset.name,
                    customNamingTemplate = customTemplate,
                    preferredGroupByAccountKey = updatedGroups,
                  ),
                )

                val flag = AtomicBoolean(false)
                cancelFlag = flag
                stage = ExportScreenStage.RUNNING
                progressMessage = "Starting export..."
                progressDone = 0
                progressTotal = readyToExportCount

                scope.launch {
                  val summary = exporter.executeExport(
                    previewItems = previewItems,
                    destination = dest,
                    fieldSelection = fieldSelection,
                    groupTitle = selectedGroupTitle.trim().takeIf { it.isNotEmpty() },
                    cancelFlag = flag,
                    onProgress = { msg, done, total ->
                      progressMessage = msg
                      progressDone = done
                      progressTotal = total
                    },
                  )
                  completionSummary = summary
                  exportRunning = false
                  stage = ExportScreenStage.COMPLETED
                }
              },
              enabled = !exportRunning && readyToExportCount > 0 && selectedDestination != null && templateError == null,
              modifier = Modifier.weight(0.65f),
            ) {
              Text(
                text = if (readyToExportCount == 1) "Export 1 contact" else "Export $readyToExportCount contacts",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    },
  ) { innerPadding ->
    when (stage) {
      ExportScreenStage.PERMISSION_REQUIRED -> {
        PermissionRequiredContent(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .padding(20.dp),
          permissionDeniedOnce = permissionDeniedOnce,
          singleProfile = if (isSingleProfileMode) sourceProfiles.firstOrNull() else null,
          namingPreset = namingPreset,
          customTemplate = customTemplate,
          fieldSelection = fieldSelection,
          onRequestPermission = { showPermissionRationale = true },
          onOpenAppSettings = {
            val intent = Intent(
              Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
              Uri.fromParts("package", context.packageName, null),
            )
            runCatching { context.startActivity(intent) }
          },
          onFallbackSystemInsert = { profile ->
            val displayName = ContactNamingFormatter.formatDisplayName(profile, namingPreset, customTemplate)
            val notes = AndroidNotesFormatter.buildNexusNotesSection(profile, fieldSelection)
            val intent = AndroidContactsProviderGateway.buildNativeInsertContactIntent(profile, displayName, notes)
            runCatching { context.startActivity(intent) }
          },
        )
      }

      ExportScreenStage.LOADING -> {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
          contentAlignment = Alignment.Center,
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            CircularProgressIndicator()
            Text(statusMessage, style = MaterialTheme.typography.bodyMedium)
          }
        }
      }

      ExportScreenStage.RUNNING -> {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .padding(24.dp),
          contentAlignment = Alignment.Center,
        ) {
          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
          ) {
            Column(
              modifier = Modifier.padding(20.dp),
              verticalArrangement = Arrangement.spacedBy(14.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Text("Exporting to Android Contacts", style = MaterialTheme.typography.titleMedium)
              if (progressTotal > 0) {
                LinearProgressIndicator(
                  progress = { (progressDone.toFloat() / progressTotal.toFloat()).coerceIn(0f, 1f) },
                  modifier = Modifier.fillMaxWidth(),
                )
              } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
              }
              Text(progressMessage, style = MaterialTheme.typography.bodyMedium)
              Text(
                "Contacts already saved before cancellation will remain in Android Contacts.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              OutlinedButton(
                onClick = { cancelFlag.set(true) },
              ) {
                Text("Cancel remaining")
              }
            }
          }
        }
      }

      ExportScreenStage.COMPLETED -> {
        val summary = completionSummary
        if (summary != null) {
          ExportCompletionContent(
            modifier = Modifier
              .fillMaxSize()
              .padding(innerPadding),
            summary = summary,
            onOpenAndroidContacts = { AndroidContactsProviderGateway.openAndroidContactsApp(context) },
            onOpenHistory = onOpenHistory,
            onReviewSkipped = {
              if (summary.skippedProfileIds.isNotEmpty()) {
                loadContactsAndBuildPreview(overrideProfileIds = summary.skippedProfileIds.toSet())
              }
            },
            onRetryFailed = {
              if (summary.failedProfileIds.isNotEmpty()) {
                loadContactsAndBuildPreview(overrideProfileIds = summary.failedProfileIds.toSet())
              }
            },
            onRequestUndo = {
              val op = historyStore.state.value.operations.firstOrNull { it.operationId == summary.operationId }
              if (op != null) {
                scope.launch {
                  val raws = withContext(Dispatchers.IO) { gateway.readAllRawContacts() }
                  undoPlan = AndroidExportEngine.evaluateUndoEligibility(op, raws)
                }
              }
            },
            onDone = onBack,
          )
        }
      }

      ExportScreenStage.PREVIEW -> {
        val newCount = previewItems.count { it.classification == ExportClassification.NEW }
        val updateCount = previewItems.count { it.classification == ExportClassification.SAFE_UPDATE }
        val savedCount = previewItems.count { it.classification == ExportClassification.ALREADY_SAVED }
        val conflictCount = previewItems.count {
          it.classification == ExportClassification.CONFLICT || it.classification == ExportClassification.AMBIGUOUS
        }
        val photosToAdd = previewItems.count { it.selected && it.willAddPhoto }
        val allUpToDate = previewItems.isNotEmpty() && savedCount == previewItems.size

        LazyColumn(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          // Summary card
          item(key = "summary_card") {
            ExportSummaryCard(
              destination = selectedDestination,
              sampleProfile = sourceProfiles.firstOrNull(),
              namingPreset = namingPreset,
              customTemplate = customTemplate,
              selectedCount = readyToExportCount,
              totalCount = previewItems.size,
              newCount = newCount,
              updateCount = updateCount,
              savedCount = savedCount,
              conflictCount = conflictCount,
              photosToAdd = photosToAdd,
              allUpToDate = allUpToDate,
            )
          }

          // Configuration card (Account, Group, Naming)
          item(key = "config_card") {
            ExportConfigurationCard(
              expanded = configExpanded,
              onToggleExpand = { configExpanded = !configExpanded },
              availableAccounts = availableAccounts,
              selectedDestination = selectedDestination,
              onSelectDestination = { dest ->
                selectedDestination = dest
                scope.launch {
                  accountGroups = withContext(Dispatchers.IO) { gateway.readGroupsForAccount(dest) }
                  selectedGroupTitle = historyStore.state.value.preferences.preferredGroupByAccountKey[dest.accountKey].orEmpty()
                }
              },
              accountGroups = accountGroups,
              nexusGroupNames = nexusGroups.map { it.name },
              selectedGroupTitle = selectedGroupTitle,
              onSelectGroupTitle = { selectedGroupTitle = it },
              onRequestNewGroup = { showNewGroupDialog = true },
              namingPreset = namingPreset,
              onSelectPreset = { namingPreset = it },
              customTemplate = customTemplate,
              onCustomTemplateChange = { customTemplate = it },
              templateError = templateError,
              sampleProfile = sourceProfiles.firstOrNull(),
            )
          }

          // Information Selection card
          item(key = "fields_card") {
            ExportFieldsCard(
              expanded = fieldsExpanded,
              onToggleExpand = { fieldsExpanded = !fieldsExpanded },
              selection = fieldSelection,
              onChange = { fieldSelection = it },
            )
          }

          // Compact search bar & filter chips (skip clutter for 1-contact mode)
          if (!isSingleProfileMode) {
            item(key = "search_and_filters") {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                  value = searchQuery,
                  onValueChange = { searchQuery = it },
                  modifier = Modifier.fillMaxWidth(),
                  singleLine = true,
                  placeholder = { Text("Search name, phone, service, cadre") },
                  leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                  trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                      IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                      }
                    }
                  },
                  shape = RoundedCornerShape(14.dp),
                )

                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  ExportPreviewFilter.entries.forEach { f ->
                    FilterChip(
                      selected = activeFilter == f,
                      onClick = { activeFilter = f },
                      label = { Text(f.label) },
                    )
                  }
                }

                // Quick selection & bulk conflict actions
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  AssistChip(
                    onClick = {
                      previewItems = previewItems.map {
                        if (it.isEligibleForExport && !it.hasUnresolvedConflict && it.action != ExportItemAction.SKIP) {
                          it.copy(selected = true)
                        } else it
                      }
                    },
                    label = { Text("Select eligible") },
                  )
                  AssistChip(
                    onClick = { previewItems = previewItems.map { it.copy(selected = false) } },
                    label = { Text("Deselect all") },
                  )
                  AssistChip(
                    onClick = {
                      previewItems = previewItems.map {
                        it.copy(selected = it.classification == ExportClassification.NEW)
                      }
                    },
                    label = { Text("New only") },
                  )
                  AssistChip(
                    onClick = {
                      previewItems = previewItems.map {
                        it.copy(selected = it.classification == ExportClassification.SAFE_UPDATE)
                      }
                    },
                    label = { Text("Updates only") },
                  )
                  AssistChip(
                    onClick = {
                      val visibleIds = filteredItems.map { it.profile.id }.toSet()
                      previewItems = previewItems.map {
                        if (it.profile.id in visibleIds && it.isEligibleForExport && !it.hasUnresolvedConflict) {
                          it.copy(selected = true)
                        } else it
                      }
                    },
                    label = { Text("Select visible") },
                  )
                  if (conflictCount > 0) {
                    AssistChip(
                      onClick = {
                        previewItems = AndroidExportEngine.applyBulkConflictAction(
                          items = previewItems,
                          keepExistingAndAddMissing = true,
                          skipAll = false,
                        )
                      },
                      label = { Text("Conflicts: keep existing & add missing") },
                    )
                    AssistChip(
                      onClick = {
                        previewItems = previewItems.map { item ->
                          if (item.classification == ExportClassification.CONFLICT && item.matchedRawContact != null) {
                            item.copy(
                              fieldChoices = item.fieldChoices + (ExportConflictField.NAME to ExportFieldChoice.USE_NEXUS),
                              customDisplayName = null,
                              action = ExportItemAction.UPDATE_EXISTING,
                              selected = !item.copy(fieldChoices = item.fieldChoices + (ExportConflictField.NAME to ExportFieldChoice.USE_NEXUS)).hasUnresolvedConflict,
                            )
                          } else item
                        }
                      },
                      label = { Text("Use NexusOS names") },
                    )
                    AssistChip(
                      onClick = {
                        previewItems = AndroidExportEngine.applyBulkConflictAction(
                          items = previewItems,
                          keepExistingAndAddMissing = false,
                          skipAll = true,
                        )
                      },
                      label = { Text("Skip conflicts") },
                    )
                  }
                }
              }
            }
          }

          if (filteredItems.isEmpty()) {
            item(key = "empty_preview") {
              Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
              ) {
                Text(
                  text = if (previewItems.isEmpty()) {
                    "No NexusOS contacts match the current filters."
                  } else {
                    "No contacts match this filter or search query."
                  },
                  modifier = Modifier.padding(20.dp),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          } else {
            items(filteredItems, key = { it.profile.id }) { item ->
              ExportPreviewRowCard(
                item = item,
                loadPhotoBytes = repository::loadPhotoBytes,
                onToggleSelect = { checked ->
                  previewItems = previewItems.map {
                    if (it.profile.id == item.profile.id) it.copy(selected = checked) else it
                  }
                },
                onInspect = { inspectingItemId = item.profile.id },
              )
            }
          }
        }
      }
    }
  }

  // Permission rationale dialog
  if (showPermissionRationale) {
    AlertDialog(
      onDismissRequest = { showPermissionRationale = false },
      icon = { Icon(Icons.Outlined.AccountCircle, contentDescription = null) },
      title = { Text("Contacts permission needed") },
      text = {
        Text(
          "NexusOS needs Contacts permission to save selected profiles to your phone and check for existing contacts. Your contacts will only be modified when you confirm an export.",
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showPermissionRationale = false
            permissionLauncher.launch(
              arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS),
            )
          },
        ) {
          Text("Continue")
        }
      },
      dismissButton = {
        TextButton(onClick = { showPermissionRationale = false }) {
          Text("Cancel")
        }
      },
    )
  }

  // Create new Android Contact group dialog
  if (showNewGroupDialog) {
    var draftGroupName by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showNewGroupDialog = false },
      title = { Text("Create Android Contacts group") },
      text = {
        OutlinedTextField(
          value = draftGroupName,
          onValueChange = { draftGroupName = it },
          label = { Text("Group name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        Button(
          onClick = {
            selectedGroupTitle = draftGroupName.trim()
            showNewGroupDialog = false
          },
          enabled = draftGroupName.trim().isNotEmpty(),
        ) {
          Text("Use group")
        }
      },
      dismissButton = {
        TextButton(onClick = { showNewGroupDialog = false }) { Text("Cancel") }
      },
    )
  }

  // Directory source filters dialog
  if (showSourceFiltersSheet) {
    SourceFiltersDialog(
      allProfiles = allProfiles,
      nexusGroups = nexusGroups,
      filterService = filterService,
      filterBatch = filterBatch,
      filterCadre = filterCadre,
      filterCategory = filterCategory,
      filterTag = filterTag,
      filterGroupId = filterGroupId,
      filterFavouritesOnly = filterFavouritesOnly,
      filterOnlyInNexus = filterOnlyInNexus,
      filterPreviouslyExportedChanged = filterPreviouslyExportedChanged,
      onApply = { svc, batch, cadre, cat, tag, grp, fav, onlyNex, prevChanged ->
        filterService = svc
        filterBatch = batch
        filterCadre = cadre
        filterCategory = cat
        filterTag = tag
        filterGroupId = grp
        filterFavouritesOnly = fav
        filterOnlyInNexus = onlyNex
        filterPreviouslyExportedChanged = prevChanged
        showSourceFiltersSheet = false
      },
      onDismiss = { showSourceFiltersSheet = false },
    )
  }

  // Per-contact comparison & conflict resolution dialog with Previous / Next conflict navigation
  val conflictIds = remember(previewItems) {
    previewItems.filter {
      it.classification == ExportClassification.CONFLICT || it.classification == ExportClassification.AMBIGUOUS
    }.map { it.profile.id }
  }
  val inspectingItem = remember(inspectingItemId, previewItems) {
    previewItems.firstOrNull { it.profile.id == inspectingItemId }
  }
  if (inspectingItem != null) {
    val cIdx = conflictIds.indexOf(inspectingItem.profile.id)
    ContactExportComparisonDialog(
      item = inspectingItem,
      loadPhotoBytes = repository::loadPhotoBytes,
      conflictNavLabel = if (cIdx >= 0 && conflictIds.size > 1) "Conflict ${cIdx + 1} of ${conflictIds.size}" else null,
      onPreviousConflict = if (cIdx > 0) {
        { inspectingItemId = conflictIds[cIdx - 1] }
      } else null,
      onNextConflict = if (cIdx >= 0 && cIdx < conflictIds.lastIndex) {
        { inspectingItemId = conflictIds[cIdx + 1] }
      } else null,
      onSaveItem = { updated ->
        previewItems = previewItems.map {
          if (it.profile.id == updated.profile.id) updated else it
        }
        inspectingItemId = null
      },
      onDismiss = { inspectingItemId = null },
    )
  }

  // Undo confirmation dialog from completion screen
  val activeUndoPlan = undoPlan
  val summaryForUndo = completionSummary
  if (activeUndoPlan != null && summaryForUndo != null) {
    val op = historyState.operations.firstOrNull { it.operationId == summaryForUndo.operationId }
    AlertDialog(
      onDismissRequest = { undoPlan = null },
      title = { Text("Undo Export") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          if (activeUndoPlan.isExpired) {
            Text("The 7-day undo window for this export has expired.")
          } else if (activeUndoPlan.eligibleRecords.isEmpty()) {
            Text("No unmodified newly created contacts are eligible for safe removal.")
          } else {
            Text("Remove ${activeUndoPlan.eligibleRecords.size} unchanged contacts created by this export?")
            if (activeUndoPlan.modifiedOrPreservedCount > 0) {
              Text(
                "${activeUndoPlan.modifiedOrPreservedCount} contacts have been modified or linked and will be preserved.",
                style = MaterialTheme.typography.bodySmall,
              )
            }
            if (activeUndoPlan.updatedNotRevertedCount > 0) {
              Text(
                "Existing contacts updated during export (${activeUndoPlan.updatedNotRevertedCount}) will not be reverted.",
                style = MaterialTheme.typography.bodySmall,
              )
            }
            if (op?.isSyncableAccount == true) {
              Text(
                "Note: Deleting contacts from a synchronised account may propagate to other devices.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            }
          }
        }
      },
      confirmButton = {
        if (!activeUndoPlan.isExpired && activeUndoPlan.eligibleRecords.isNotEmpty() && op != null) {
          Button(
            onClick = {
              undoPlan = null
              scope.launch {
                undoSummary = exporter.executeSafeUndo(op)
              }
            },
          ) {
            Text("Remove ${activeUndoPlan.eligibleRecords.size}")
          }
        }
      },
      dismissButton = {
        TextButton(onClick = { undoPlan = null }) { Text("Close") }
      },
    )
  }

  val activeUndoSummary = undoSummary
  if (activeUndoSummary != null) {
    AlertDialog(
      onDismissRequest = { undoSummary = null },
      title = { Text("Undo completed") },
      text = {
        Text(
          "Removed: ${activeUndoSummary.removedCount}\nPreserved: ${activeUndoSummary.preservedCount}\nFailed: ${activeUndoSummary.failedCount}",
        )
      },
      confirmButton = {
        Button(onClick = { undoSummary = null }) { Text("OK") }
      },
    )
  }
}

@Composable
private fun PermissionRequiredContent(
  modifier: Modifier,
  permissionDeniedOnce: Boolean,
  singleProfile: PersonProfile?,
  namingPreset: ExportNamingPreset,
  customTemplate: String,
  fieldSelection: ExportFieldSelection,
  onRequestPermission: () -> Unit,
  onOpenAppSettings: () -> Unit,
  onFallbackSystemInsert: (PersonProfile) -> Unit,
) {
  Column(
    modifier = modifier.verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Spacer(Modifier.height(24.dp))
    Icon(
      Icons.Outlined.AccountCircle,
      contentDescription = null,
      modifier = Modifier.size(56.dp),
      tint = MaterialTheme.colorScheme.primary,
    )
    Text(
      "Contacts Permission Required",
      style = MaterialTheme.typography.titleLarge,
      fontWeight = FontWeight.SemiBold,
    )
    Text(
      "NexusOS needs Contacts permission to save selected profiles to your phone and check for existing contacts. Your contacts will only be modified when you confirm an export.",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(
      onClick = onRequestPermission,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Grant Contacts Permission")
    }
    if (permissionDeniedOnce) {
      OutlinedButton(
        onClick = onOpenAppSettings,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Open App Settings")
      }
    }
    if (singleProfile != null) {
      HorizontalDivider()
      Text(
        "Or save this single profile without granting Contacts permission:",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      OutlinedButton(
        onClick = { onFallbackSystemInsert(singleProfile) },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Save via system Contacts app")
      }
    }
  }
}

@Composable
private fun ExportSummaryCard(
  destination: ExportAccountDestination?,
  sampleProfile: PersonProfile?,
  namingPreset: ExportNamingPreset,
  customTemplate: String,
  selectedCount: Int,
  totalCount: Int,
  newCount: Int,
  updateCount: Int,
  savedCount: Int,
  conflictCount: Int,
  photosToAdd: Int,
  allUpToDate: Boolean,
) {
  val sampleName = remember(sampleProfile, namingPreset, customTemplate) {
    val p = sampleProfile ?: PersonProfile(
      id = "sample",
      name = "Rahul Kumar",
      service = "IAS",
      serviceBatch = "2026",
      cadre = "Bihar",
    )
    ContactNamingFormatter.formatDisplayName(p, namingPreset, customTemplate)
  }

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text("Export Summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
      SummaryRow("Destination", destination?.displayLabel ?: "No writable account found")
      SummaryRow("Naming format", sampleName)
      HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
      if (allUpToDate) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text(
            "All selected contacts are already up to date.",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
          )
        }
      } else {
        SummaryRow("Selected contacts", "$selectedCount of $totalCount")
        SummaryRow("New contacts", "$newCount")
        SummaryRow("Safe updates", "$updateCount")
        SummaryRow("Already saved", "$savedCount")
        SummaryRow("Conflicts / review", "$conflictCount")
        SummaryRow("Photos to add", "$photosToAdd")
      }
    }
  }
}

@Composable
private fun SummaryRow(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(
      value,
      style = MaterialTheme.typography.bodyMedium,
      fontWeight = FontWeight.Medium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportConfigurationCard(
  expanded: Boolean,
  onToggleExpand: () -> Unit,
  availableAccounts: List<ExportAccountDestination>,
  selectedDestination: ExportAccountDestination?,
  onSelectDestination: (ExportAccountDestination) -> Unit,
  accountGroups: List<AndroidGroupInfo>,
  nexusGroupNames: List<String>,
  selectedGroupTitle: String,
  onSelectGroupTitle: (String) -> Unit,
  onRequestNewGroup: () -> Unit,
  namingPreset: ExportNamingPreset,
  onSelectPreset: (ExportNamingPreset) -> Unit,
  customTemplate: String,
  onCustomTemplateChange: (String) -> Unit,
  templateError: String?,
  sampleProfile: PersonProfile?,
) {
  var accountMenuOpen by remember { mutableStateOf(false) }
  var groupMenuOpen by remember { mutableStateOf(false) }
  var presetMenuOpen by remember { mutableStateOf(false) }

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clickable { onToggleExpand() },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Outlined.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text("Destination, Group & Naming", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        Icon(
          if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
          contentDescription = null,
        )
      }

      if (expanded) {
        // Destination account picker
        Box {
          OutlinedButton(
            onClick = { accountMenuOpen = true },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = "Account: ${selectedDestination?.displayLabel ?: "Select destination"}",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          DropdownMenu(expanded = accountMenuOpen, onDismissRequest = { accountMenuOpen = false }) {
            availableAccounts.forEach { acc ->
              DropdownMenuItem(
                text = { Text(acc.displayLabel) },
                onClick = {
                  onSelectDestination(acc)
                  accountMenuOpen = false
                },
              )
            }
          }
        }

        if (selectedDestination?.isSyncable == true) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              Icons.Outlined.Info,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
              tint = MaterialTheme.colorScheme.primary,
            )
            Text(
              "Exported contacts may sync through this account according to Android's account settings. NexusOS remains offline.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        // Android Contact Group picker
        Box {
          OutlinedButton(
            onClick = { groupMenuOpen = true },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Outlined.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
              text = if (selectedGroupTitle.isBlank()) "Android Group: None (optional)" else "Android Group: $selectedGroupTitle",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          DropdownMenu(expanded = groupMenuOpen, onDismissRequest = { groupMenuOpen = false }) {
            DropdownMenuItem(
              text = { Text("No group") },
              onClick = {
                onSelectGroupTitle("")
                groupMenuOpen = false
              },
            )
            DropdownMenuItem(
              text = { Text("+ Create new group...") },
              onClick = {
                groupMenuOpen = false
                onRequestNewGroup()
              },
            )
            accountGroups.forEach { g ->
              DropdownMenuItem(
                text = { Text(g.title) },
                onClick = {
                  onSelectGroupTitle(g.title)
                  groupMenuOpen = false
                },
              )
            }
            nexusGroupNames.distinct().filter { ng ->
              accountGroups.none { it.title.equals(ng, ignoreCase = true) }
            }.forEach { ng ->
              DropdownMenuItem(
                text = { Text("$ng (NexusOS group)") },
                onClick = {
                  onSelectGroupTitle(ng)
                  groupMenuOpen = false
                },
              )
            }
          }
        }

        // Naming preset picker
        Box {
          OutlinedButton(
            onClick = { presetMenuOpen = true },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = "Naming: ${namingPreset.label}",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          DropdownMenu(expanded = presetMenuOpen, onDismissRequest = { presetMenuOpen = false }) {
            ExportNamingPreset.entries.forEach { preset ->
              DropdownMenuItem(
                text = { Text(preset.label) },
                onClick = {
                  onSelectPreset(preset)
                  presetMenuOpen = false
                },
              )
            }
          }
        }

        if (namingPreset == ExportNamingPreset.CUSTOM) {
          OutlinedTextField(
            value = customTemplate,
            onValueChange = onCustomTemplateChange,
            label = { Text("Custom naming template") },
            isError = templateError != null,
            supportingText = {
              if (templateError != null) {
                Text(templateError)
              } else {
                val p = sampleProfile ?: PersonProfile(
                  id = "preview",
                  name = "Rahul Kumar",
                  service = "IAS",
                  serviceBatch = "2026",
                  cadre = "Bihar",
                )
                Text("Preview: ${ContactNamingFormatter.formatDisplayName(p, ExportNamingPreset.CUSTOM, customTemplate)}")
              }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            ContactNamingFormatter.SUPPORTED_PLACEHOLDERS.forEach { token ->
              AssistChip(
                onClick = {
                  val sep = if (customTemplate.isBlank() || customTemplate.endsWith(" ") || customTemplate.endsWith("(")) "" else " "
                  onCustomTemplateChange("$customTemplate$sep$token")
                },
                label = { Text(token) },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ExportFieldsCard(
  expanded: Boolean,
  onToggleExpand: () -> Unit,
  selection: ExportFieldSelection,
  onChange: (ExportFieldSelection) -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clickable { onToggleExpand() },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Information to Export", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
      }

      if (selection.hasSensitiveFieldsEnabled) {
        Surface(
          color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
          shape = RoundedCornerShape(12.dp),
        ) {
          Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Text(
              "Sensitive fields are enabled for this session only. Android Contacts may be accessible to other apps and synced accounts.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onErrorContainer,
            )
          }
        }
      }

      if (expanded) {
        FieldToggleRow("Contact name (mandatory)", checked = true, enabled = false, onCheckedChange = {})
        FieldToggleRow("Mobile numbers", selection.includePhones) { onChange(selection.copy(includePhones = it)) }
        FieldToggleRow("Email addresses", selection.includeEmails) { onChange(selection.copy(includeEmails = it)) }
        FieldToggleRow("Profile photograph", selection.includePhoto) { onChange(selection.copy(includePhoto = it)) }
        FieldToggleRow("Service", selection.includeService) { onChange(selection.copy(includeService = it)) }
        FieldToggleRow("Service batch", selection.includeServiceBatch) { onChange(selection.copy(includeServiceBatch = it)) }
        FieldToggleRow("Cadre", selection.includeCadre) { onChange(selection.copy(includeCadre = it)) }
        FieldToggleRow("Designation", selection.includeDesignation) { onChange(selection.copy(includeDesignation = it)) }
        FieldToggleRow("Organisation", selection.includeOrganisation) { onChange(selection.copy(includeOrganisation = it)) }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
          "Optional & Sensitive (off by default, not remembered)",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FieldToggleRow("Foundation Course information", selection.includeFoundationCourse) {
          onChange(selection.copy(includeFoundationCourse = it))
        }
        FieldToggleRow("Other Details (excluding rank & FC)", selection.includeOtherDetails) {
          onChange(selection.copy(includeOtherDetails = it))
        }
        FieldToggleRow("UPSC rank", selection.includeUpscRank) { onChange(selection.copy(includeUpscRank = it)) }
        FieldToggleRow("Tags", selection.includeTags) { onChange(selection.copy(includeTags = it)) }
        FieldToggleRow("Category", selection.includeCategory) { onChange(selection.copy(includeCategory = it)) }
        FieldToggleRow("Personal notes", selection.includePersonalNotes) { onChange(selection.copy(includePersonalNotes = it)) }
        FieldToggleRow("Introduced by", selection.includeIntroducedBy) { onChange(selection.copy(includeIntroducedBy = it)) }
        FieldToggleRow("Posting history", selection.includePostingHistory) { onChange(selection.copy(includePostingHistory = it)) }
      }
    }
  }
}

@Composable
private fun FieldToggleRow(
  label: String,
  checked: Boolean,
  enabled: Boolean = true,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
  }
}

@Composable
private fun ExportPreviewRowCard(
  item: ExportPreviewItem,
  loadPhotoBytes: suspend (String) -> ByteArray?,
  onToggleSelect: (Boolean) -> Unit,
  onInspect: () -> Unit,
) {
  val (statusIcon, statusTint) = when (item.classification) {
    ExportClassification.NEW -> Icons.Outlined.PersonAdd to MaterialTheme.colorScheme.primary
    ExportClassification.SAFE_UPDATE -> Icons.Outlined.Update to MaterialTheme.colorScheme.tertiary
    ExportClassification.ALREADY_SAVED -> Icons.Outlined.CheckCircle to MaterialTheme.colorScheme.onSurfaceVariant
    ExportClassification.CONFLICT, ExportClassification.AMBIGUOUS -> Icons.Outlined.WarningAmber to MaterialTheme.colorScheme.error
    ExportClassification.READ_ONLY -> Icons.Outlined.Lock to MaterialTheme.colorScheme.onSurfaceVariant
    ExportClassification.INVALID -> Icons.Outlined.ErrorOutline to MaterialTheme.colorScheme.error
  }

  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clickable { onInspect() },
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    border = if (item.hasUnresolvedConflict) BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)) else null,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      ProfileAvatar(
        name = item.profile.name,
        photoFileName = item.profile.photoFileName,
        loadPhotoBytes = loadPhotoBytes,
        size = 44.dp,
      )
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = item.proposedDisplayName,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Medium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val subtitle = listOfNotNull(
          item.profile.primaryPhone().takeIf { it.isNotBlank() },
          listOf(item.profile.service, item.profile.serviceBatch).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        if (subtitle.isNotBlank()) {
          Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(statusIcon, contentDescription = null, modifier = Modifier.size(14.dp), tint = statusTint)
          Text(
            text = buildString {
              append(item.classification.label)
              if (item.hasUnresolvedConflict) append(" · Tap to resolve")
              else if (item.issueMessage != null) append(" · ${item.issueMessage}")
              else append(" · Tap to choose name & numbers")
            },
            style = MaterialTheme.typography.labelSmall,
            color = statusTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Checkbox(
        checked = item.selected,
        enabled = item.isEligibleForExport && !item.hasUnresolvedConflict,
        onCheckedChange = onToggleSelect,
      )
    }
  }
}

@Composable
private fun ContactExportComparisonDialog(
  item: ExportPreviewItem,
  loadPhotoBytes: suspend (String) -> ByteArray?,
  conflictNavLabel: String? = null,
  onPreviousConflict: (() -> Unit)? = null,
  onNextConflict: (() -> Unit)? = null,
  onSaveItem: (ExportPreviewItem) -> Unit,
  onDismiss: () -> Unit,
) {
  var choices by remember(item) { mutableStateOf(item.fieldChoices) }
  var useCustomName by remember(item) { mutableStateOf(!item.customDisplayName.isNullOrBlank()) }
  var customNameDraft by remember(item) { mutableStateOf(item.customDisplayName ?: item.proposedDisplayName) }
  var selectedPhones by remember(item) { mutableStateOf(item.selectedPhones) }
  var selectedEmails by remember(item) { mutableStateOf(item.selectedEmails) }
  var action by remember(item) { mutableStateOf(item.action) }
  var targetRawId by remember(item) { mutableStateOf(item.targetRawContactId ?: item.matchedRawContact?.rawContactId) }
  var confirmSeparate by remember(item) { mutableStateOf(item.separateExportConfirmed) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(item.profile.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
          conflictNavLabel?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
          }
        }
        if (onPreviousConflict != null || onNextConflict != null) {
          Row {
            TextButton(onClick = { onPreviousConflict?.invoke() }, enabled = onPreviousConflict != null) { Text("Prev") }
            TextButton(onClick = { onNextConflict?.invoke() }, enabled = onNextConflict != null) { Text("Next") }
          }
        }
      }
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 460.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = "Status: ${item.classification.label}" +
            (item.matchReason.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
        item.issueMessage?.let { msg ->
          Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        // Side-by-side photo comparison when both exist
        if (item.hasPhotoConflict && item.matchedRawContact != null) {
          Text("Photograph comparison", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              ProfileAvatar(
                name = item.matchedRawContact.displayName.ifBlank { item.profile.name },
                photoFileName = null,
                loadPhotoBytes = { null },
                overridePhotoBytes = item.matchedRawContact.photoBytes,
                size = 56.dp,
              )
              Text("Android", style = MaterialTheme.typography.labelSmall)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              ProfileAvatar(
                name = item.profile.name,
                photoFileName = item.profile.photoFileName,
                loadPhotoBytes = loadPhotoBytes,
                size = 56.dp,
              )
              Text("NexusOS", style = MaterialTheme.typography.labelSmall)
            }
          }
          val photoChoice = choices[ExportConflictField.PHOTO] ?: ExportFieldChoice.KEEP_EXISTING
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
              selected = photoChoice == ExportFieldChoice.KEEP_EXISTING,
              onClick = { choices = choices + (ExportConflictField.PHOTO to ExportFieldChoice.KEEP_EXISTING) },
              label = { Text("Keep Android photo") },
            )
            FilterChip(
              selected = photoChoice == ExportFieldChoice.USE_NEXUS,
              onClick = { choices = choices + (ExportConflictField.PHOTO to ExportFieldChoice.USE_NEXUS) },
              label = { Text("Replace photo") },
            )
          }
        }

        // Ambiguous candidate picker
        if (item.classification == ExportClassification.AMBIGUOUS && item.candidateRawContacts.isNotEmpty()) {
          Text("Choose matching Android contact", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          item.candidateRawContacts.forEach { cand ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  targetRawId = cand.rawContactId
                  action = ExportItemAction.UPDATE_EXISTING
                },
              verticalAlignment = Alignment.CenterVertically,
            ) {
              RadioButton(
                selected = targetRawId == cand.rawContactId && action == ExportItemAction.UPDATE_EXISTING,
                onClick = {
                  targetRawId = cand.rawContactId
                  action = ExportItemAction.UPDATE_EXISTING
                },
              )
              Column {
                Text(cand.displayName.ifBlank { "Unnamed contact" }, style = MaterialTheme.typography.bodyMedium)
                val acctLabel = cand.accountName ?: cand.accountType ?: "Device"
                val phoneSummary = cand.phones.joinToString(", ") { it.value }
                Text(
                  text = listOfNotNull(phoneSummary.takeIf { it.isNotBlank() }, acctLabel).joinToString(" · "),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }

        // ALWAYS show Contact Name chooser (Existing Android / Formatted / NexusOS / Custom)
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
          shape = RoundedCornerShape(14.dp),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Contact name to save in Android", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            val existingAndroidName = item.matchedRawContact?.displayName?.trim().orEmpty()
            if (existingAndroidName.isNotEmpty()) {
              Text("Android: $existingAndroidName", style = MaterialTheme.typography.bodySmall)
            }
            Text("NexusOS: ${item.profile.name}", style = MaterialTheme.typography.bodySmall)
            if (!item.proposedDisplayName.equals(item.profile.name, ignoreCase = true)) {
              Text("Formatted: ${item.proposedDisplayName}", style = MaterialTheme.typography.bodySmall)
            }
            val currentNameChoice = choices[ExportConflictField.NAME] ?: if (existingAndroidName.isNotEmpty()) {
              ExportFieldChoice.KEEP_EXISTING
            } else {
              ExportFieldChoice.USE_NEXUS
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              if (existingAndroidName.isNotEmpty()) {
                FilterChip(
                  selected = !useCustomName && currentNameChoice == ExportFieldChoice.KEEP_EXISTING,
                  onClick = {
                    useCustomName = false
                    choices = choices + (ExportConflictField.NAME to ExportFieldChoice.KEEP_EXISTING)
                  },
                  label = { Text("Keep Android") },
                )
              }
              FilterChip(
                selected = !useCustomName && currentNameChoice == ExportFieldChoice.USE_NEXUS && customNameDraft != item.profile.name,
                onClick = {
                  useCustomName = false
                  customNameDraft = item.proposedDisplayName
                  choices = choices + (ExportConflictField.NAME to ExportFieldChoice.USE_NEXUS)
                },
                label = { Text(if (!item.proposedDisplayName.equals(item.profile.name, ignoreCase = true)) "Formatted" else "NexusOS") },
              )
              if (!item.proposedDisplayName.equals(item.profile.name, ignoreCase = true)) {
                FilterChip(
                  selected = useCustomName && customNameDraft == item.profile.name,
                  onClick = {
                    useCustomName = true
                    customNameDraft = item.profile.name
                    choices = choices + (ExportConflictField.NAME to ExportFieldChoice.USE_NEXUS)
                  },
                  label = { Text("Original NexusOS") },
                )
              }
              FilterChip(
                selected = useCustomName && customNameDraft != item.profile.name,
                onClick = {
                  useCustomName = true
                  choices = choices + (ExportConflictField.NAME to ExportFieldChoice.USE_NEXUS)
                },
                label = { Text("Custom") },
              )
            }
            if (useCustomName) {
              OutlinedTextField(
                value = customNameDraft,
                onValueChange = { customNameDraft = it },
                label = { Text("Custom Android contact name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }

        // Conflicting non-name fields comparison
        val otherDifferences = item.differences.filterNot { it.field == ExportConflictField.NAME }
        if (otherDifferences.isNotEmpty()) {
          Text("Other field differences", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          otherDifferences.forEach { diff ->
            val currentChoice = choices[diff.field] ?: ExportFieldChoice.KEEP_EXISTING
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
              Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(diff.field.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Text("Android: ${diff.existingValue}", style = MaterialTheme.typography.bodySmall)
                Text("NexusOS: ${diff.incomingValue}", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  FilterChip(
                    selected = currentChoice == ExportFieldChoice.KEEP_EXISTING,
                    onClick = { choices = choices + (diff.field to ExportFieldChoice.KEEP_EXISTING) },
                    label = { Text("Keep existing") },
                  )
                  FilterChip(
                    selected = currentChoice == ExportFieldChoice.USE_NEXUS,
                    onClick = { choices = choices + (diff.field to ExportFieldChoice.USE_NEXUS) },
                    label = { Text("Use NexusOS") },
                  )
                }
              }
            }
          }
        }

        // Individual phone & email selection
        val phones = item.profile.resolvedPhones()
        if (phones.isNotEmpty()) {
          Text("Phone numbers to include", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          phones.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
              Checkbox(
                checked = p.value in selectedPhones,
                onCheckedChange = { checked ->
                  selectedPhones = if (checked) selectedPhones + p.value else selectedPhones - p.value
                },
              )
              Text("${p.value} (${p.label})", style = MaterialTheme.typography.bodySmall)
            }
          }
        }

        val emails = item.profile.resolvedEmails()
        if (emails.isNotEmpty()) {
          Text("Emails to include", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          emails.forEach { e ->
            Row(verticalAlignment = Alignment.CenterVertically) {
              Checkbox(
                checked = e.value in selectedEmails,
                onCheckedChange = { checked ->
                  selectedEmails = if (checked) selectedEmails + e.value else selectedEmails - e.value
                },
              )
              Text("${e.value} (${e.label})", style = MaterialTheme.typography.bodySmall)
            }
          }
        }

        // Exact Notes preview
        item.proposedNotesSection?.let { notes ->
          Text("NexusOS Notes preview", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(10.dp),
          ) {
            Text(
              notes,
              modifier = Modifier.padding(10.dp),
              style = MaterialTheme.typography.bodySmall,
            )
          }
        }

        // Contact-level action selector
        if (item.isEligibleForExport) {
          HorizontalDivider()
          Text("Action for this contact", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          val options = buildList {
            if (item.matchedRawContact != null || item.candidateRawContacts.isNotEmpty()) {
              add(ExportItemAction.UPDATE_EXISTING to "Merge / Update Android contact")
              add(ExportItemAction.CREATE_SEPARATE to "Create separate contact")
            } else {
              add(ExportItemAction.CREATE_NEW to "Create new Android contact")
            }
            add(ExportItemAction.SKIP to "Skip this contact")
          }
          options.forEach { (opt, label) ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { action = opt },
              verticalAlignment = Alignment.CenterVertically,
            ) {
              RadioButton(selected = action == opt, onClick = { action = opt })
              Text(label, style = MaterialTheme.typography.bodySmall)
            }
          }
          if (action == ExportItemAction.CREATE_SEPARATE) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Checkbox(checked = confirmSeparate, onCheckedChange = { confirmSeparate = it })
              Text(
                "Confirm creating a separate contact even if phone numbers overlap (may affect Caller ID).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val resolvedChoices = if (action == ExportItemAction.UPDATE_EXISTING) {
            item.differences.associate { it.field to (choices[it.field] ?: ExportFieldChoice.KEEP_EXISTING) } + choices
          } else {
            choices
          }
          val canSelect = action != ExportItemAction.SKIP &&
            (action != ExportItemAction.CREATE_SEPARATE || confirmSeparate) &&
            (action != ExportItemAction.UPDATE_EXISTING || targetRawId != null)
          onSaveItem(
            item.copy(
              fieldChoices = resolvedChoices,
              customDisplayName = if (useCustomName && customNameDraft.isNotBlank()) customNameDraft.trim() else null,
              selectedPhones = selectedPhones,
              selectedEmails = selectedEmails,
              action = action,
              targetRawContactId = targetRawId,
              separateExportConfirmed = confirmSeparate,
              selected = canSelect,
            ),
          )
        },
        enabled = action != ExportItemAction.CREATE_SEPARATE || confirmSeparate,
      ) {
        Text("Apply")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Close") }
    },
  )
}

@Composable
private fun ExportCompletionContent(
  modifier: Modifier,
  summary: ExportExecutionSummary,
  onOpenAndroidContacts: () -> Unit,
  onOpenHistory: () -> Unit,
  onReviewSkipped: () -> Unit,
  onRetryFailed: () -> Unit,
  onRequestUndo: () -> Unit,
  onDone: () -> Unit,
) {
  val headline = when {
    summary.cancelled -> "Export cancelled"
    summary.failedCount > 0 && (summary.createdCount + summary.updatedCount) > 0 -> "Export partially completed"
    summary.failedCount > 0 -> "Export failed"
    else -> "Export completed"
  }

  Column(
    modifier = modifier
      .verticalScroll(rememberScrollState())
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Card(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(20.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
      Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(headline, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        SummaryRow("Destination", summary.destinationLabel)
        summary.groupName?.let { SummaryRow("Group", it) }
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        SummaryRow("New contacts created", "${summary.createdCount}")
        SummaryRow("Existing contacts updated", "${summary.updatedCount}")
        SummaryRow("Already saved", "${summary.alreadySavedCount}")
        SummaryRow("Skipped conflicts", "${summary.skippedConflictsCount}")
        SummaryRow("Photos exported", "${summary.photosExportedCount}")
        SummaryRow("Photos preserved", "${summary.photosPreservedCount}")
        if (summary.photoFailuresCount > 0) {
          SummaryRow("Photo failures", "${summary.photoFailuresCount}")
        }
        SummaryRow("Failed contacts", "${summary.failedCount}")
      }
    }

    if (summary.issueMessages.isNotEmpty()) {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("Export notices", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          summary.issueMessages.take(8).forEach { msg ->
            Text("• $msg", style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    }

    Button(onClick = onOpenAndroidContacts, modifier = Modifier.fillMaxWidth()) {
      Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text("Open Android Contacts")
    }
    OutlinedButton(onClick = onOpenHistory, modifier = Modifier.fillMaxWidth()) {
      Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text("View Export History")
    }
    if (summary.failedProfileIds.isNotEmpty()) {
      OutlinedButton(onClick = onRetryFailed, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Retry ${summary.failedProfileIds.size} failed contacts")
      }
    }
    if (summary.skippedProfileIds.isNotEmpty()) {
      OutlinedButton(onClick = onReviewSkipped, modifier = Modifier.fillMaxWidth()) {
        Text("Review ${summary.skippedProfileIds.size} skipped contacts")
      }
    }
    if (summary.createdCount > 0) {
      OutlinedButton(onClick = onRequestUndo, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Undo eligible new contacts")
      }
    }
    TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
      Text("Done")
    }
  }
}

@Composable
private fun SourceFiltersDialog(
  allProfiles: List<PersonProfile>,
  nexusGroups: List<com.nexus.prm.data.ContactGroup>,
  filterService: String?,
  filterBatch: String?,
  filterCadre: String?,
  filterCategory: String?,
  filterTag: String?,
  filterGroupId: String?,
  filterFavouritesOnly: Boolean,
  filterOnlyInNexus: Boolean,
  filterPreviouslyExportedChanged: Boolean,
  onApply: (String?, String?, String?, String?, String?, String?, Boolean, Boolean, Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  var svc by remember { mutableStateOf(filterService) }
  var batch by remember { mutableStateOf(filterBatch) }
  var cadre by remember { mutableStateOf(filterCadre) }
  var cat by remember { mutableStateOf(filterCategory) }
  var tag by remember { mutableStateOf(filterTag) }
  var grp by remember { mutableStateOf(filterGroupId) }
  var fav by remember { mutableStateOf(filterFavouritesOnly) }
  var onlyNex by remember { mutableStateOf(filterOnlyInNexus) }
  var prevChanged by remember { mutableStateOf(filterPreviouslyExportedChanged) }

  val services = remember(allProfiles) { allProfiles.mapNotNull { it.service.trim().takeIf { s -> s.isNotEmpty() } }.distinct().sorted() }
  val batches = remember(allProfiles) { allProfiles.mapNotNull { it.serviceBatch.trim().takeIf { s -> s.isNotEmpty() } }.distinct().sortedDescending() }
  val cadres = remember(allProfiles) { allProfiles.mapNotNull { it.cadre.trim().takeIf { s -> s.isNotEmpty() } }.distinct().sorted() }
  val categories = remember(allProfiles) { allProfiles.mapNotNull { it.categoryLabel()?.trim()?.takeIf { c -> c.isNotEmpty() } }.distinct().sorted() }
  val tags = remember(allProfiles) { allProfiles.flatMap { it.tags }.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted() }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Filter contacts to export") },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 420.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        FilterDropdownField("Service", svc, services) { svc = it }
        FilterDropdownField("Service batch", batch, batches) { batch = it }
        FilterDropdownField("Cadre", cadre, cadres) { cadre = it }
        FilterDropdownField("Category", cat, categories) { cat = it }
        FilterDropdownField("Tag", tag, tags) { tag = it }
        FilterDropdownField(
          label = "Group",
          selected = nexusGroups.firstOrNull { it.id == grp }?.name,
          options = nexusGroups.map { it.name },
          onSelect = { name -> grp = nexusGroups.firstOrNull { it.name == name }?.id },
        )
        FieldToggleRow("Favourites only", fav) { fav = it }
        FieldToggleRow("Available only in NexusOS", onlyNex) { onlyNex = it }
        FieldToggleRow("Previously exported with changes", prevChanged) { prevChanged = it }
      }
    },
    confirmButton = {
      Button(onClick = { onApply(svc, batch, cadre, cat, tag, grp, fav, onlyNex, prevChanged) }) {
        Text("Apply")
      }
    },
    dismissButton = {
      Row {
        TextButton(onClick = { onApply(null, null, null, null, null, null, false, false, false) }) {
          Text("Reset")
        }
        TextButton(onClick = onDismiss) { Text("Cancel") }
      }
    },
  )
}

@Composable
private fun FilterDropdownField(
  label: String,
  selected: String?,
  options: List<String>,
  onSelect: (String?) -> Unit,
) {
  if (options.isEmpty()) return
  var open by remember { mutableStateOf(false) }
  Box {
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
      Text("$label: ${selected ?: "Any"}", maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
      DropdownMenuItem(text = { Text("Any") }, onClick = { onSelect(null); open = false })
      options.forEach { opt ->
        DropdownMenuItem(text = { Text(opt) }, onClick = { onSelect(opt); open = false })
      }
    }
  }
}
