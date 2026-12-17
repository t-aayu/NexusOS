package com.nexus.prm.ui.imports

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.InputChip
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.ContactGroup
import com.nexus.prm.data.DirectoryRepository
import com.nexus.prm.data.DirectorySearch
import com.nexus.prm.data.PhotoUtils
import com.nexus.prm.data.roster.FieldChoice
import com.nexus.prm.data.roster.ParsedRosterSession
import com.nexus.prm.data.roster.RosterArchiveParser
import com.nexus.prm.data.roster.RosterBulkOptions
import com.nexus.prm.data.roster.RosterConflictField
import com.nexus.prm.data.roster.RosterContactClassification
import com.nexus.prm.data.roster.RosterImportEngine
import com.nexus.prm.data.roster.RosterImportSummary
import com.nexus.prm.data.roster.RosterItemAction
import com.nexus.prm.data.roster.RosterPhotoStatus
import com.nexus.prm.data.roster.RosterPreviewItem
import com.nexus.prm.data.roster.RosterRankStatus
import com.nexus.prm.ui.components.ProfileAvatar
import com.nexus.prm.ui.theme.NexusFrostedStyle
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class RosterFilterTab(val label: String) {
  ALL("All"),
  NEW("New"),
  UPDATES("Updates"),
  CONFLICTS("Conflicts"),
  UNCHANGED("Unchanged"),
  INVALID("Invalid"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RosterImportScreen(
  repository: DirectoryRepository,
  onBack: () -> Unit,
  onViewImportedContacts: (List<String>) -> Unit,
  rosterImportEnabled: Boolean = true,
  onOpenOptionalFeaturesSettings: () -> Unit = {},
  onDisableRosterImport: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val existingProfiles by repository.profiles.collectAsStateWithLifecycle()
  val existingGroups by repository.groups.collectAsStateWithLifecycle()
  val savedCustomCategories by repository.customCategories.collectAsStateWithLifecycle()

  val allCategories = remember(savedCustomCategories, existingProfiles) {
    DirectorySearch.allCategoryOptions(savedCustomCategories + existingProfiles.mapNotNull { it.customCategory })
  }
  val suggestedTags = remember(existingProfiles) { DirectorySearch.distinctTags(existingProfiles) }

  var session by remember { mutableStateOf<ParsedRosterSession?>(null) }
  var previewItems by remember { mutableStateOf<List<RosterPreviewItem>>(emptyList()) }
  var bulkOptions by remember { mutableStateOf(RosterBulkOptions()) }
  var selectedTab by remember { mutableStateOf(RosterFilterTab.ALL) }
  var selectedService by remember { mutableStateOf<String?>(null) }
  var searchQuery by remember { mutableStateOf("") }
  var bulkExpanded by remember { mutableStateOf(false) }

  var isWorking by remember { mutableStateOf(false) }
  var progressMessage by remember { mutableStateOf<String?>(null) }
  var progressFraction by remember { mutableStateOf<Float?>(null) }
  var activeParseJob by remember { mutableStateOf<Job?>(null) }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  var inspectingRowKey by remember { mutableStateOf<String?>(null) }
  var completionSummary by remember { mutableStateOf<RosterImportSummary?>(null) }
  var showIssuesDialog by remember { mutableStateOf(false) }
  var showSkippedDialog by remember { mutableStateOf(false) }
  var isCommitting by remember { mutableStateOf(false) }

  DisposableEffect(Unit) {
    onDispose {
      activeParseJob?.cancel()
      session?.cleanup()
    }
  }

  fun cancelAndExit() {
    activeParseJob?.cancel()
    session?.cleanup()
    session = null
    onBack()
  }

  fun recomputePreviewWithBulk(newOptions: RosterBulkOptions) {
    bulkOptions = newOptions
    val currentSession = session ?: return
    val previousByKey = previewItems.associateBy { it.incoming.rowKey }
    val rebuilt = RosterImportEngine.buildPreview(
      incomingContacts = currentSession.contacts,
      existingProfiles = existingProfiles,
      bulkOptions = newOptions,
    )
    previewItems = rebuilt.map { fresh ->
      val prev = previousByKey[fresh.incoming.rowKey]
      if (prev != null && prev.classification == fresh.classification) {
        fresh.copy(
          selected = prev.selected,
          action = prev.action,
          targetProfileId = prev.targetProfileId,
          fieldChoices = prev.fieldChoices,
          separateImportConfirmed = prev.separateImportConfirmed,
        )
      } else {
        fresh
      }
    }
  }

  val filePickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri: Uri? ->
    if (uri == null) return@rememberLauncherForActivityResult
    activeParseJob?.cancel()
    session?.cleanup()
    session = null
    previewItems = emptyList()
    completionSummary = null
    errorMessage = null
    selectedTab = RosterFilterTab.ALL
    selectedService = null
    searchQuery = ""

    activeParseJob = scope.launch {
      isWorking = true
      progressMessage = "Reading roster..."
      progressFraction = null
      try {
        val fileName = queryDisplayName(context, uri) ?: "roster"
        val parsed = withContext(Dispatchers.IO) {
          context.contentResolver.openInputStream(uri)?.use { stream ->
            RosterArchiveParser.parseStream(
              input = stream,
              sourceFileName = fileName,
              tempParentDir = context.cacheDir,
              onProgress = { msg -> progressMessage = msg },
            )
          } ?: error("Could not open the selected file.")
        }
        progressMessage = "Checking ${parsed.contacts.size} contacts..."
        val items = withContext(Dispatchers.Default) {
          RosterImportEngine.buildPreview(
            incomingContacts = parsed.contacts,
            existingProfiles = repository.profiles.value,
            bulkOptions = bulkOptions,
          )
        }
        session = parsed
        previewItems = items
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (t: Throwable) {
        errorMessage = t.message?.takeIf { it.isNotBlank() } ?: "Failed to read roster file."
      } finally {
        isWorking = false
        progressMessage = null
        progressFraction = null
      }
    }
  }

  fun startCommitImport() {
    if (isCommitting || isWorking) return
    val currentSession = session ?: return
    val selectedSnapshot = previewItems
    isCommitting = true
    isWorking = true
    errorMessage = null
    progressMessage = "Revalidating import plan..."
    progressFraction = null

    scope.launch {
      try {
        val latestProfiles = repository.profiles.value
        val operations = withContext(Dispatchers.Default) {
          RosterImportEngine.buildCommitOperations(
            previewItems = selectedSnapshot,
            latestProfiles = latestProfiles,
            bulkOptions = bulkOptions,
          )
        }

        if (operations.isEmpty()) {
          val upToDateCount = selectedSnapshot.count { it.classification == RosterContactClassification.UP_TO_DATE }
          val skippedConflicts = selectedSnapshot.count {
            it.classification == RosterContactClassification.CONFLICT ||
              it.classification == RosterContactClassification.AMBIGUOUS
          }
          completionSummary = RosterImportSummary(
            addedCount = 0,
            updatedCount = 0,
            alreadyUpToDateCount = upToDateCount,
            skippedConflictsCount = skippedConflicts,
            photosImportedCount = 0,
            existingPhotosPreservedCount = 0,
            photosUnavailableCount = currentSession.photosUnavailableCount,
            failedCount = selectedSnapshot.count { it.classification == RosterContactClassification.INVALID },
            importedProfileIds = emptyList(),
            skippedRowKeys = selectedSnapshot.filter { !it.selected }.map { it.incoming.rowKey },
            issueMessages = currentSession.photoIssues,
            safetyBackupPath = null,
          )
          return@launch
        }

        // Mandatory pre-import safety backup before committing any changes
        progressMessage = "Creating safety backup..."
        val safetyBackupFile = try {
          repository.createPreImportSafetyBackup()
        } catch (t: Throwable) {
          errorMessage = "Safety backup failed: ${t.message ?: "Unknown error"}. Import stopped to protect existing data. You can retry."
          return@launch
        }

        progressMessage = "Preparing photographs and importing ${operations.size} contacts..."
        val commitResult = repository.commitRosterImportBatch(
          operations = operations,
          addToGroupId = bulkOptions.existingGroupId,
          createGroupName = bulkOptions.newGroupName.takeIf { it.isNotBlank() },
          safetyBackupPath = safetyBackupFile.absolutePath,
          onProgress = { done, total ->
            progressMessage = "Importing $done of $total contacts..."
            progressFraction = if (total > 0) done.toFloat() / total.toFloat() else null
          },
        )

        val upToDateCount = selectedSnapshot.count { it.classification == RosterContactClassification.UP_TO_DATE }
        val committedKeys = operations.map { it.rowKey }.toSet()
        val skippedConflicts = selectedSnapshot.count {
          (it.classification == RosterContactClassification.CONFLICT ||
            it.classification == RosterContactClassification.AMBIGUOUS) &&
            it.incoming.rowKey !in committedKeys
        }
        val invalidCount = selectedSnapshot.count { it.classification == RosterContactClassification.INVALID }
        val skippedKeys = selectedSnapshot
          .filter { it.incoming.rowKey !in committedKeys && it.classification != RosterContactClassification.UP_TO_DATE }
          .map { it.incoming.rowKey }

        completionSummary = RosterImportSummary(
          addedCount = commitResult.addedCount,
          updatedCount = commitResult.updatedCount,
          alreadyUpToDateCount = upToDateCount,
          skippedConflictsCount = skippedConflicts,
          photosImportedCount = commitResult.photosImportedCount,
          existingPhotosPreservedCount = commitResult.existingPhotosPreservedCount,
          photosUnavailableCount = commitResult.photosUnavailableCount,
          failedCount = commitResult.failedCount + invalidCount,
          importedProfileIds = commitResult.importedProfileIds,
          skippedRowKeys = skippedKeys,
          issueMessages = currentSession.photoIssues + commitResult.issueMessages,
          safetyBackupPath = commitResult.safetyBackupPath,
        )
        currentSession.cleanup()
        session = null
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (t: Throwable) {
        errorMessage = "Import failed: ${t.message ?: "Unknown error"}. Existing data was preserved."
      } finally {
        isCommitting = false
        isWorking = false
        progressMessage = null
        progressFraction = null
      }
    }
  }

  BackHandler {
    if (!isCommitting) {
      cancelAndExit()
    }
  }

  val newCount = remember(previewItems) { previewItems.count { it.classification == RosterContactClassification.NEW } }
  val updateCount = remember(previewItems) { previewItems.count { it.classification == RosterContactClassification.SAFE_UPDATE } }
  val conflictCount = remember(previewItems) {
    previewItems.count {
      it.classification == RosterContactClassification.CONFLICT ||
        it.classification == RosterContactClassification.AMBIGUOUS
    }
  }
  val unchangedCount = remember(previewItems) { previewItems.count { it.classification == RosterContactClassification.UP_TO_DATE } }
  val invalidCount = remember(previewItems) { previewItems.count { it.classification == RosterContactClassification.INVALID } }

  val availableServices = remember(previewItems) {
    previewItems.mapNotNull { it.incoming.service.takeIf { s -> s.isNotBlank() } }
      .distinct()
      .sorted()
  }

  val filteredItems = remember(previewItems, selectedTab, selectedService, searchQuery) {
    val q = searchQuery.trim().lowercase()
    previewItems.filter { item ->
      val tabOk = when (selectedTab) {
        RosterFilterTab.ALL -> true
        RosterFilterTab.NEW -> item.classification == RosterContactClassification.NEW
        RosterFilterTab.UPDATES -> item.classification == RosterContactClassification.SAFE_UPDATE
        RosterFilterTab.CONFLICTS ->
          item.classification == RosterContactClassification.CONFLICT ||
            item.classification == RosterContactClassification.AMBIGUOUS
        RosterFilterTab.UNCHANGED -> item.classification == RosterContactClassification.UP_TO_DATE
        RosterFilterTab.INVALID -> item.classification == RosterContactClassification.INVALID
      }
      val serviceOk = selectedService == null || item.incoming.service.equals(selectedService, ignoreCase = true)
      val searchOk = q.isEmpty() ||
        item.incoming.name.lowercase().contains(q) ||
        item.incoming.phones.any { it.lowercase().contains(q) } ||
        item.incoming.service.lowercase().contains(q) ||
        item.incoming.cadre.lowercase().contains(q)
      tabOk && serviceOk && searchOk
    }
  }

  val selectedReadyCount = remember(previewItems) {
    previewItems.count { it.selected && it.isEligibleForImport && !it.hasUnresolvedConflict && it.action != RosterItemAction.SKIP }
  }
  val allAlreadyUpToDate = previewItems.isNotEmpty() &&
    unchangedCount == previewItems.size &&
    invalidCount == 0

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        colors = NexusFrostedStyle.topAppBarColors(),
        title = { Text("Import Roster", fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
          IconButton(onClick = ::cancelAndExit, enabled = !isCommitting) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          if (session != null && completionSummary == null && !isWorking) {
            TextButton(
              onClick = {
                filePickerLauncher.launch(arrayOf("application/zip", "application/json", "application/octet-stream", "*/*"))
              },
            ) {
              Text("Change file")
            }
          }
        },
      )
    },
  ) { innerPadding ->
    val summary = completionSummary
    if (!rosterImportEnabled && summary == null) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Icon(
          imageVector = Icons.Filled.Info,
          contentDescription = null,
          modifier = Modifier.size(52.dp),
          tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
          text = "Roster Import is disabled",
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
          text = "Roster Import is disabled. You can enable it in Settings \u2192 Optional Features.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onOpenOptionalFeaturesSettings, modifier = Modifier.fillMaxWidth()) {
          Text("Open Settings")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
          Text("Back")
        }
      }
    } else if (summary != null) {
      RosterCompletionContent(
        summary = summary,
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
        onViewImported = { onViewImportedContacts(summary.importedProfileIds) },
        onReviewSkipped = { showSkippedDialog = true },
        onViewIssues = { showIssuesDialog = true },
        onDisableRosterImport = onDisableRosterImport,
        onDone = onBack,
      )
    } else if (isWorking) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(24.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          CircularProgressIndicator()
          Text(
            text = progressMessage ?: "Working...",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
          )
          progressFraction?.let { frac ->
            LinearProgressIndicator(
              progress = { frac },
              modifier = Modifier.fillMaxWidth(0.75f),
            )
          }
          if (!isCommitting) {
            OutlinedButton(
              onClick = {
                activeParseJob?.cancel()
                isWorking = false
                progressMessage = null
              },
            ) {
              Text("Cancel")
            }
          }
        }
      }
    } else if (session == null) {
      // Initial file picker screen
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Icon(
          imageVector = Icons.Filled.FolderOpen,
          contentDescription = null,
          modifier = Modifier.size(56.dp),
          tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
          text = "Import a ZIP or JSON Roster",
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
          text = "Select a roster .zip archive (with roster.json and optional photos) or a standalone roster.json file. Existing contacts, notes, and photos are safely preserved.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        errorMessage?.let { msg ->
          Spacer(Modifier.height(16.dp))
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = msg,
              color = MaterialTheme.colorScheme.onErrorContainer,
              style = MaterialTheme.typography.bodyMedium,
              modifier = Modifier.padding(14.dp),
            )
          }
        }
        Spacer(Modifier.height(24.dp))
        Button(
          onClick = {
            filePickerLauncher.launch(arrayOf("application/zip", "application/json", "application/octet-stream", "*/*"))
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Choose ZIP or JSON file")
        }
      }
    } else {
      val activeSession = session!!
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
      ) {
        LazyColumn(
          modifier = Modifier.weight(1f),
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          item(key = "error-banner") {
            errorMessage?.let { msg ->
              Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = msg,
                  color = MaterialTheme.colorScheme.onErrorContainer,
                  style = MaterialTheme.typography.bodyMedium,
                  modifier = Modifier.padding(12.dp),
                )
              }
            }
          }

          item(key = "summary-card") {
            RosterSummaryCard(
              sourceFileName = activeSession.sourceFileName,
              totalCount = previewItems.size,
              newCount = newCount,
              updateCount = updateCount,
              conflictCount = conflictCount,
              unchangedCount = unchangedCount,
              invalidCount = invalidCount,
              photosAvailable = activeSession.photosAvailableCount,
              photosUnavailable = activeSession.photosUnavailableCount,
              allAlreadyUpToDate = allAlreadyUpToDate,
            )
          }

          if (!allAlreadyUpToDate) {
            item(key = "bulk-customisation") {
              BulkCustomisationCard(
                expanded = bulkExpanded,
                onToggleExpanded = { bulkExpanded = !bulkExpanded },
                options = bulkOptions,
                onOptionsChange = ::recomputePreviewWithBulk,
                allCategories = allCategories,
                suggestedTags = suggestedTags,
                existingGroups = existingGroups,
              )
            }

            if (conflictCount > 0) {
              item(key = "bulk-conflicts") {
                Card(
                  modifier = Modifier.fillMaxWidth(),
                  shape = RoundedCornerShape(16.dp),
                  border = NexusFrostedStyle.borderStroke(MaterialTheme.colorScheme),
                  colors = NexusFrostedStyle.cardColors(),
                ) {
                  Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Text(
                      text = "Bulk conflict actions ($conflictCount needing review)",
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                      verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      OutlinedButton(
                        onClick = {
                          previewItems = RosterImportEngine.applyBulkConflictAction(
                            items = previewItems,
                            keepExisting = true,
                            skipUnresolved = false,
                          )
                        },
                      ) {
                        Text("Keep existing & fill missing")
                      }
                      OutlinedButton(
                        onClick = {
                          previewItems = RosterImportEngine.applyBulkConflictAction(
                            items = previewItems,
                            keepExisting = false,
                            skipUnresolved = true,
                          )
                        },
                      ) {
                        Text("Skip unresolved")
                      }
                    }
                  }
                }
              }
            }

            item(key = "search-and-filters") {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Compact single-row search bar
                Surface(
                  modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                  shape = RoundedCornerShape(16.dp),
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Filled.Search,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(20.dp),
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                      if (searchQuery.isEmpty()) {
                        Text(
                          text = "Search name, phone, service, or cadre",
                          style = MaterialTheme.typography.bodyMedium,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                      BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                          color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                      )
                    }
                    if (searchQuery.isNotEmpty()) {
                      IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                      }
                    }
                  }
                }

                // Filter chips
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  RosterFilterTab.entries.forEach { tab ->
                    val count = when (tab) {
                      RosterFilterTab.ALL -> previewItems.size
                      RosterFilterTab.NEW -> newCount
                      RosterFilterTab.UPDATES -> updateCount
                      RosterFilterTab.CONFLICTS -> conflictCount
                      RosterFilterTab.UNCHANGED -> unchangedCount
                      RosterFilterTab.INVALID -> invalidCount
                    }
                    FilterChip(
                      selected = selectedTab == tab,
                      onClick = { selectedTab = tab },
                      label = { Text("${tab.label} ($count)") },
                    )
                  }
                }

                // Service filter + selection shortcuts
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  if (availableServices.isNotEmpty()) {
                    ServiceFilterDropdownChip(
                      selectedService = selectedService,
                      services = availableServices,
                      onSelect = { selectedService = it },
                    )
                  }
                  TextButton(
                    onClick = {
                      previewItems = previewItems.map { item ->
                        if (item.isEligibleForImport && !item.hasUnresolvedConflict && item.action != RosterItemAction.SKIP) {
                          item.copy(selected = true)
                        } else {
                          item
                        }
                      }
                    },
                  ) { Text("Select eligible") }
                  TextButton(
                    onClick = { previewItems = previewItems.map { it.copy(selected = false) } },
                  ) { Text("Deselect all") }
                  TextButton(
                    onClick = {
                      previewItems = previewItems.map {
                        it.copy(selected = it.classification == RosterContactClassification.NEW)
                      }
                    },
                  ) { Text("Only new") }
                  TextButton(
                    onClick = {
                      previewItems = previewItems.map {
                        it.copy(selected = it.classification == RosterContactClassification.SAFE_UPDATE)
                      }
                    },
                  ) { Text("Only updates") }
                  TextButton(
                    onClick = {
                      val visibleKeys = filteredItems
                        .filter { it.isEligibleForImport && !it.hasUnresolvedConflict && it.action != RosterItemAction.SKIP }
                        .map { it.incoming.rowKey }
                        .toSet()
                      previewItems = previewItems.map { item ->
                        if (item.incoming.rowKey in visibleKeys) item.copy(selected = true) else item
                      }
                    },
                  ) { Text("Select filtered") }
                }
              }
            }
          }

          items(filteredItems, key = { it.incoming.rowKey }) { item ->
            RosterPreviewRowCard(
              item = item,
              onToggleSelect = { checked ->
                if (!item.isEligibleForImport) return@RosterPreviewRowCard
                if (item.hasUnresolvedConflict || item.action == RosterItemAction.SKIP) {
                  inspectingRowKey = item.incoming.rowKey
                } else {
                  previewItems = previewItems.map {
                    if (it.incoming.rowKey == item.incoming.rowKey) it.copy(selected = checked) else it
                  }
                }
              },
              onInspect = { inspectingRowKey = item.incoming.rowKey },
            )
          }
        }

        // Bottom action bar
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          OutlinedButton(
            onClick = ::cancelAndExit,
            enabled = !isCommitting,
            modifier = Modifier.weight(1f),
          ) {
            Text("Cancel")
          }
          Button(
            onClick = {
              if (allAlreadyUpToDate) {
                cancelAndExit()
              } else {
                startCommitImport()
              }
            },
            enabled = !isCommitting && (allAlreadyUpToDate || selectedReadyCount > 0),
            modifier = Modifier.weight(1.4f),
          ) {
            Text(
              if (allAlreadyUpToDate) {
                "Done"
              } else {
                "Import $selectedReadyCount contacts"
              },
            )
          }
        }
      }
    }
  }

  // Detailed comparison & conflict resolution dialog
  val inspectedItem = inspectingRowKey?.let { key -> previewItems.firstOrNull { it.incoming.rowKey == key } }
  if (inspectedItem != null) {
    RosterContactComparisonDialog(
      item = inspectedItem,
      repository = repository,
      onDismiss = { inspectingRowKey = null },
      onUpdateItem = { updated ->
        previewItems = previewItems.map {
          if (it.incoming.rowKey == updated.incoming.rowKey) updated else it
        }
        inspectingRowKey = null
      },
    )
  }

  if (showIssuesDialog && completionSummary != null) {
    val issues = completionSummary!!.issueMessages
    AlertDialog(
      onDismissRequest = { showIssuesDialog = false },
      title = { Text("Import issues (${issues.size})") },
      text = {
        if (issues.isEmpty()) {
          Text("No import issues recorded.")
        } else {
          LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(issues) { msg ->
              Text(msg, style = MaterialTheme.typography.bodySmall)
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showIssuesDialog = false }) { Text("Close") }
      },
    )
  }

  if (showSkippedDialog && completionSummary != null) {
    val skippedKeys = completionSummary!!.skippedRowKeys.toSet()
    val skippedItems = previewItems.filter { it.incoming.rowKey in skippedKeys }
    AlertDialog(
      onDismissRequest = { showSkippedDialog = false },
      title = { Text("Skipped contacts (${skippedItems.size})") },
      text = {
        if (skippedItems.isEmpty()) {
          Text("No contacts were skipped.")
        } else {
          LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(skippedItems, key = { it.incoming.rowKey }) { item ->
              Column {
                Text(item.incoming.name.ifBlank { "Row ${item.incoming.index + 1}" }, fontWeight = FontWeight.Medium)
                Text(
                  text = item.issueMessage ?: item.matchReason.ifBlank { item.classification.name },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showSkippedDialog = false }) { Text("Close") }
      },
    )
  }
}

@Composable
private fun RosterSummaryCard(
  sourceFileName: String,
  totalCount: Int,
  newCount: Int,
  updateCount: Int,
  conflictCount: Int,
  unchangedCount: Int,
  invalidCount: Int,
  photosAvailable: Int,
  photosUnavailable: Int,
  allAlreadyUpToDate: Boolean,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    border = NexusFrostedStyle.borderStroke(MaterialTheme.colorScheme),
    colors = NexusFrostedStyle.cardColors(),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Text(
        text = sourceFileName,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = if (allAlreadyUpToDate) {
          "Your directory is already up to date."
        } else {
          "$totalCount contacts found"
        },
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
      )
      SummaryMetricRow("New contacts", newCount)
      SummaryMetricRow("Existing contacts to update", updateCount)
      SummaryMetricRow("Needs review", conflictCount)
      SummaryMetricRow("Already up to date", unchangedCount)
      if (invalidCount > 0) {
        SummaryMetricRow("Invalid records", invalidCount)
      }
      HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
      SummaryMetricRow("Photos available", photosAvailable)
      SummaryMetricRow("Photos unavailable", photosUnavailable)
    }
  }
}

@Composable
private fun SummaryMetricRow(label: String, count: Int) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(count.toString(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BulkCustomisationCard(
  expanded: Boolean,
  onToggleExpanded: () -> Unit,
  options: RosterBulkOptions,
  onOptionsChange: (RosterBulkOptions) -> Unit,
  allCategories: List<String>,
  suggestedTags: List<String>,
  existingGroups: List<ContactGroup>,
) {
  var tagInput by remember { mutableStateOf("") }
  var showCategoryMenu by remember { mutableStateOf(false) }
  var showGroupMenu by remember { mutableStateOf(false) }

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    border = NexusFrostedStyle.borderStroke(MaterialTheme.colorScheme),
    colors = NexusFrostedStyle.cardColors(),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clickable(onClick = onToggleExpanded)
          .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Bulk options & defaults", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          Text(
            text = "Optional category, tags, group, batch, and merge toggles",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Icon(
          imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
          contentDescription = if (expanded) "Collapse bulk options" else "Expand bulk options",
        )
      }

      AnimatedVisibility(visible = expanded) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          // Category selector
          Box {
            OutlinedTextField(
              value = options.category,
              onValueChange = { onOptionsChange(options.copy(category = it)) },
              label = { Text("Common category (missing fields)") },
              singleLine = true,
              trailingIcon = {
                TextButton(onClick = { showCategoryMenu = true }) { Text("Pick") }
              },
              modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(expanded = showCategoryMenu, onDismissRequest = { showCategoryMenu = false }) {
              DropdownMenuItem(
                text = { Text("None") },
                onClick = {
                  onOptionsChange(options.copy(category = ""))
                  showCategoryMenu = false
                },
              )
              allCategories.forEach { cat ->
                DropdownMenuItem(
                  text = { Text(cat) },
                  onClick = {
                    onOptionsChange(options.copy(category = cat))
                    showCategoryMenu = false
                  },
                )
              }
            }
          }

          // Tags
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = tagInput,
              onValueChange = { tagInput = it },
              label = { Text("Add common tag") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedButton(
              enabled = tagInput.isNotBlank(),
              onClick = {
                val cleaned = tagInput.trim()
                if (cleaned.isNotEmpty() && options.tags.none { it.equals(cleaned, ignoreCase = true) }) {
                  onOptionsChange(options.copy(tags = options.tags + cleaned))
                }
                tagInput = ""
              },
            ) {
              Icon(Icons.Filled.Add, contentDescription = null)
              Text("Add")
            }
          }
          if (options.tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              options.tags.forEach { tag ->
                InputChip(
                  selected = true,
                  onClick = { onOptionsChange(options.copy(tags = options.tags.filterNot { it == tag })) },
                  label = { Text(tag) },
                  trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Remove $tag") },
                )
              }
            }
          }
          if (suggestedTags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              suggestedTags.filter { s -> options.tags.none { it.equals(s, ignoreCase = true) } }
                .take(6)
                .forEach { suggestion ->
                  FilterChip(
                    selected = false,
                    onClick = { onOptionsChange(options.copy(tags = options.tags + suggestion)) },
                    label = { Text("+ $suggestion") },
                  )
                }
            }
          }

          // Group selector or new group name
          Box {
            val selectedGroupName = existingGroups.firstOrNull { it.id == options.existingGroupId }?.name.orEmpty()
            OutlinedTextField(
              value = if (options.newGroupName.isNotBlank()) options.newGroupName else selectedGroupName,
              onValueChange = { onOptionsChange(options.copy(existingGroupId = null, newGroupName = it)) },
              label = { Text("Add to group (existing or new)") },
              singleLine = true,
              trailingIcon = {
                if (existingGroups.isNotEmpty()) {
                  TextButton(onClick = { showGroupMenu = true }) { Text("Pick") }
                }
              },
              modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(expanded = showGroupMenu, onDismissRequest = { showGroupMenu = false }) {
              DropdownMenuItem(
                text = { Text("None") },
                onClick = {
                  onOptionsChange(options.copy(existingGroupId = null, newGroupName = ""))
                  showGroupMenu = false
                },
              )
              existingGroups.forEach { g ->
                DropdownMenuItem(
                  text = { Text(g.name) },
                  onClick = {
                    onOptionsChange(options.copy(existingGroupId = g.id, newGroupName = ""))
                    showGroupMenu = false
                  },
                )
              }
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
              value = options.serviceBatch,
              onValueChange = { onOptionsChange(options.copy(serviceBatch = it)) },
              label = { Text("Service batch") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = options.fcBatch,
              onValueChange = { onOptionsChange(options.copy(fcBatch = it)) },
              label = { Text("FC batch") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }

          BulkToggleRow(
            label = "Import profile photographs",
            checked = options.importPhotos,
            onCheckedChange = { onOptionsChange(options.copy(importPhotos = it)) },
          )
          BulkToggleRow(
            label = "Fill missing information",
            checked = options.fillMissingInfo,
            onCheckedChange = { onOptionsChange(options.copy(fillMissingInfo = it)) },
          )
          BulkToggleRow(
            label = "Preserve existing photographs",
            checked = options.preserveExistingPhotos,
            onCheckedChange = { onOptionsChange(options.copy(preserveExistingPhotos = it)) },
          )
          BulkToggleRow(
            label = "Preserve existing populated fields",
            checked = options.preserveExistingFields,
            onCheckedChange = { onOptionsChange(options.copy(preserveExistingFields = it)) },
          )
        }
      }
    }
  }
}

@Composable
private fun BulkToggleRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}

@Composable
private fun ServiceFilterDropdownChip(
  selectedService: String?,
  services: List<String>,
  onSelect: (String?) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  Box {
    FilterChip(
      selected = selectedService != null,
      onClick = { expanded = true },
      label = { Text(selectedService ?: "Service: All") },
    )
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      DropdownMenuItem(
        text = { Text("All services") },
        onClick = {
          onSelect(null)
          expanded = false
        },
      )
      services.forEach { service ->
        DropdownMenuItem(
          text = { Text(service) },
          trailingIcon = if (selectedService == service) {
            { Icon(Icons.Filled.Check, contentDescription = null) }
          } else null,
          onClick = {
            onSelect(service)
            expanded = false
          },
        )
      }
    }
  }
}

@Composable
private fun RosterPreviewRowCard(
  item: RosterPreviewItem,
  onToggleSelect: (Boolean) -> Unit,
  onInspect: () -> Unit,
) {
  val statusText = when (item.classification) {
    RosterContactClassification.NEW -> "New"
    RosterContactClassification.SAFE_UPDATE -> "Safe update"
    RosterContactClassification.UP_TO_DATE -> "Up to date"
    RosterContactClassification.CONFLICT ->
      if (item.hasUnresolvedConflict) "Conflict · review" else "Conflict · resolved"
    RosterContactClassification.AMBIGUOUS ->
      if (item.targetProfileId == null) "Ambiguous · review" else "Target selected"
    RosterContactClassification.INVALID -> "Invalid"
  }
  val statusIcon = when (item.classification) {
    RosterContactClassification.NEW -> Icons.Filled.Add
    RosterContactClassification.SAFE_UPDATE, RosterContactClassification.UP_TO_DATE -> Icons.Filled.CheckCircle
    RosterContactClassification.CONFLICT, RosterContactClassification.AMBIGUOUS -> Icons.Filled.Warning
    RosterContactClassification.INVALID -> Icons.Filled.ErrorOutline
  }
  val statusColor = when (item.classification) {
    RosterContactClassification.NEW, RosterContactClassification.SAFE_UPDATE -> MaterialTheme.colorScheme.primary
    RosterContactClassification.UP_TO_DATE -> MaterialTheme.colorScheme.onSurfaceVariant
    RosterContactClassification.CONFLICT, RosterContactClassification.AMBIGUOUS, RosterContactClassification.INVALID ->
      MaterialTheme.colorScheme.error
  }

  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onInspect),
    shape = RoundedCornerShape(16.dp),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Checkbox(
        checked = item.selected,
        enabled = item.isEligibleForImport,
        onCheckedChange = onToggleSelect,
      )
      RosterThumbnailAvatar(
        name = item.incoming.name.ifBlank { "?" },
        photoFile = item.incoming.photoFile,
        size = 44.dp,
      )
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = item.incoming.name.ifBlank { "Row ${item.incoming.index + 1} (Unnamed)" },
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val details = listOfNotNull(
          item.incoming.phones.firstOrNull(),
          listOf(item.incoming.service, item.incoming.serviceBatch).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        if (details.isNotEmpty()) {
          Text(
            text = details,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        item.rankPreviewLine?.let { rankLine ->
          val rankLabel = if (item.matchedProfile != null && item.rankStatus != null) {
            "$rankLine · ${item.rankStatus.label}"
          } else {
            rankLine
          }
          Text(
            text = rankLabel,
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
          Icon(statusIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(14.dp))
          Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            color = statusColor,
            fontWeight = FontWeight.Medium,
          )
        }
      }
    }
  }
}

@Composable
private fun RosterThumbnailAvatar(
  name: String,
  photoFile: File?,
  size: Dp,
) {
  val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = photoFile?.absolutePath) {
    value = if (photoFile != null) {
      withContext(Dispatchers.IO) {
        PhotoUtils.decodeThumbnailFromFile(photoFile, maxDimensionPx = 128)?.asImageBitmap()
      }
    } else {
      null
    }
  }
  val bmp = bitmap
  if (bmp != null) {
    Image(
      bitmap = bmp,
      contentDescription = name,
      contentScale = ContentScale.Crop,
      modifier = Modifier
        .size(size)
        .clip(CircleShape),
    )
  } else {
    val initials = name.trim().split(Regex("\\s+")).take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")
      .ifEmpty { "?" }
    Box(
      modifier = Modifier
        .size(size)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.secondaryContainer),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = initials,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        fontWeight = FontWeight.SemiBold,
        fontSize = (size.value * 0.36f).sp,
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RosterContactComparisonDialog(
  item: RosterPreviewItem,
  repository: DirectoryRepository,
  onDismiss: () -> Unit,
  onUpdateItem: (RosterPreviewItem) -> Unit,
) {
  var action by remember(item) { mutableStateOf(item.action) }
  var targetProfileId by remember(item) { mutableStateOf(item.targetProfileId) }
  var fieldChoices by remember(item) { mutableStateOf(item.fieldChoices) }
  var showSeparateConfirm by remember { mutableStateOf(false) }

  val existing = item.candidateProfiles.firstOrNull { it.id == targetProfileId } ?: item.matchedProfile

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(item.incoming.name.ifBlank { "Row ${item.incoming.index + 1}" }, fontWeight = FontWeight.SemiBold)
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 460.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (item.matchReason.isNotBlank()) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Text(item.matchReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
          }
        }
        item.issueMessage?.let { msg ->
          Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        // Side-by-side photos when both exist or incoming photo exists
        if (existing != null && (existing.photoFileName != null || item.incoming.photoFile != null)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text("Existing photo", style = MaterialTheme.typography.labelSmall)
              ProfileAvatar(
                name = existing.name,
                photoFileName = existing.photoFileName,
                loadPhotoBytes = repository::loadPhotoBytes,
                size = 64.dp,
              )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text("Incoming photo", style = MaterialTheme.typography.labelSmall)
              RosterThumbnailAvatar(
                name = item.incoming.name,
                photoFile = item.incoming.photoFile,
                size = 64.dp,
              )
            }
          }
          if (item.hasPhotoConflict) {
            val photoChoice = fieldChoices[RosterConflictField.PHOTO] ?: FieldChoice.KEEP_EXISTING
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              FilterChip(
                selected = photoChoice == FieldChoice.KEEP_EXISTING,
                onClick = { fieldChoices = fieldChoices + (RosterConflictField.PHOTO to FieldChoice.KEEP_EXISTING) },
                label = { Text("Keep existing photo") },
              )
              FilterChip(
                selected = photoChoice == FieldChoice.USE_IMPORTED,
                onClick = { fieldChoices = fieldChoices + (RosterConflictField.PHOTO to FieldChoice.USE_IMPORTED) },
                label = { Text("Use imported photo") },
              )
            }
          }
        }

        // Ambiguous target chooser
        if (item.classification == RosterContactClassification.AMBIGUOUS && item.candidateProfiles.size > 1) {
          Text("Choose existing NexusOS contact:", style = MaterialTheme.typography.labelLarge)
          item.candidateProfiles.forEach { candidate ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  targetProfileId = candidate.id
                  action = RosterItemAction.MERGE
                },
              verticalAlignment = Alignment.CenterVertically,
            ) {
              RadioButton(
                selected = targetProfileId == candidate.id && action == RosterItemAction.MERGE,
                onClick = {
                  targetProfileId = candidate.id
                  action = RosterItemAction.MERGE
                },
              )
              Column {
                Text(candidate.name, fontWeight = FontWeight.Medium)
                val sub = listOfNotNull(
                  candidate.primaryPhone().takeIf { it.isNotBlank() },
                  candidate.service.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall)
              }
            }
          }
        }

        // Field-level conflict resolution
        if (item.differences.isNotEmpty()) {
          HorizontalDivider()
          Text("Conflicting fields", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
          item.differences.forEach { diff ->
            val currentChoice = fieldChoices[diff.field]
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(diff.field.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
              Text("Existing: ${diff.existingValue}", style = MaterialTheme.typography.bodySmall)
              Text("Incoming: ${diff.incomingValue}", style = MaterialTheme.typography.bodySmall)
              FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                  selected = currentChoice == FieldChoice.KEEP_EXISTING,
                  onClick = {
                    fieldChoices = fieldChoices + (diff.field to FieldChoice.KEEP_EXISTING)
                    if (action == RosterItemAction.SKIP) action = RosterItemAction.MERGE
                  },
                  label = { Text("Keep existing") },
                )
                FilterChip(
                  selected = currentChoice == FieldChoice.USE_IMPORTED,
                  onClick = {
                    fieldChoices = fieldChoices + (diff.field to FieldChoice.USE_IMPORTED)
                    if (action == RosterItemAction.SKIP) action = RosterItemAction.MERGE
                  },
                  label = { Text("Use imported") },
                )
              }
            }
          }
        }

        // Safe additions summary
        if (item.newPhonesToAdd.isNotEmpty() || item.newEmailsToAdd.isNotEmpty() ||
          item.newTagsToAdd.isNotEmpty() || item.otherDetailsLinesToAdd.isNotEmpty() || item.willAddPhoto
        ) {
          HorizontalDivider()
          Text("Information to add", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
          if (item.newPhonesToAdd.isNotEmpty()) {
            Text("Phones: ${item.newPhonesToAdd.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
          }
          if (item.newEmailsToAdd.isNotEmpty()) {
            Text("Emails: ${item.newEmailsToAdd.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
          }
          if (item.newTagsToAdd.isNotEmpty()) {
            Text("Tags: ${item.newTagsToAdd.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
          }
          if (item.otherDetailsLinesToAdd.isNotEmpty()) {
            Text("Other details: ${item.otherDetailsLinesToAdd.joinToString("; ")}", style = MaterialTheme.typography.bodySmall)
          }
          if (item.willAddPhoto) {
            Text("Photo: Incoming photograph will be added", style = MaterialTheme.typography.bodySmall)
          }
        }

        // Other details & rank preview for both existing and new contacts
        if (existing != null) {
          val liveRankStatus = when {
            action == RosterItemAction.SKIP && item.rankPreviewLine != null -> RosterRankStatus.SKIPPED
            item.differences.any { it.field == RosterConflictField.UPSC_RANK } -> when (fieldChoices[RosterConflictField.UPSC_RANK]) {
              FieldChoice.USE_IMPORTED -> RosterRankStatus.REPLACED
              FieldChoice.KEEP_EXISTING -> RosterRankStatus.PRESERVED
              null -> RosterRankStatus.CONFLICT
            }
            else -> item.rankStatus
          }
          if (item.rankPreviewLine != null || existing.otherDetails.isNotBlank() || item.incoming.otherDetails.isNotBlank()) {
            HorizontalDivider()
            Text("Other details & rank", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (item.rankPreviewLine != null && liveRankStatus != null) {
              Text(
                text = "Rank: ${item.rankPreviewLine} (${liveRankStatus.label})",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            if (existing.otherDetails.isNotBlank()) {
              Text("Existing other details:\n${existing.otherDetails}", style = MaterialTheme.typography.bodySmall)
            }
            if (item.incoming.otherDetails.isNotBlank()) {
              Text("Incoming other details:\n${item.incoming.otherDetails}", style = MaterialTheme.typography.bodySmall)
            }
          }
        } else {
          HorizontalDivider()
          Text("Incoming details", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
          if (item.incoming.phones.isNotEmpty()) Text("Phones: ${item.incoming.phones.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
          if (item.incoming.emails.isNotEmpty()) Text("Emails: ${item.incoming.emails.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
          if (item.incoming.service.isNotBlank()) Text("Service: ${item.incoming.service} ${item.incoming.serviceBatch}".trim(), style = MaterialTheme.typography.bodySmall)
          if (item.incoming.fcBatch.isNotBlank()) Text("Foundation Course: ${item.incoming.fcBatch}", style = MaterialTheme.typography.bodySmall)
          if (item.incoming.cadre.isNotBlank()) Text("Cadre: ${item.incoming.cadre}", style = MaterialTheme.typography.bodySmall)
          if (item.incoming.organisation.isNotBlank()) Text("Organisation: ${item.incoming.organisation}", style = MaterialTheme.typography.bodySmall)
          if (item.incoming.designation.isNotBlank()) Text("Designation: ${item.incoming.designation}", style = MaterialTheme.typography.bodySmall)
          if (item.incoming.otherDetails.isNotBlank()) {
            Text("Other details:\n${item.incoming.otherDetails}", style = MaterialTheme.typography.bodySmall)
          }
        }

        // Contact-level action chips
        if (item.isEligibleForImport) {
          HorizontalDivider()
          Text("Action", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (existing != null) {
              FilterChip(
                selected = action == RosterItemAction.MERGE,
                onClick = { action = RosterItemAction.MERGE },
                label = { Text("Merge selected fields") },
              )
              FilterChip(
                selected = action == RosterItemAction.SKIP,
                onClick = { action = RosterItemAction.SKIP },
                label = { Text("Keep existing / Skip") },
              )
              FilterChip(
                selected = action == RosterItemAction.IMPORT_SEPARATE,
                onClick = { showSeparateConfirm = true },
                label = { Text("Import separately") },
              )
            } else {
              FilterChip(
                selected = action == RosterItemAction.CREATE_NEW,
                onClick = { action = RosterItemAction.CREATE_NEW },
                label = { Text("Import new contact") },
              )
              FilterChip(
                selected = action == RosterItemAction.SKIP,
                onClick = { action = RosterItemAction.SKIP },
                label = { Text("Skip") },
              )
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val resolvedChoices = if (action == RosterItemAction.MERGE) {
            item.differences.associate { diff ->
              diff.field to (fieldChoices[diff.field] ?: FieldChoice.KEEP_EXISTING)
            } + fieldChoices
          } else {
            fieldChoices
          }
          val updatedRankStatus = when {
            action == RosterItemAction.SKIP && item.rankPreviewLine != null -> RosterRankStatus.SKIPPED
            item.differences.any { it.field == RosterConflictField.UPSC_RANK } -> when (resolvedChoices[RosterConflictField.UPSC_RANK]) {
              FieldChoice.USE_IMPORTED -> RosterRankStatus.REPLACED
              FieldChoice.KEEP_EXISTING -> RosterRankStatus.PRESERVED
              null -> RosterRankStatus.CONFLICT
            }
            else -> item.rankStatus
          }
          onUpdateItem(
            item.copy(
              action = action,
              targetProfileId = targetProfileId,
              fieldChoices = resolvedChoices,
              rankStatus = updatedRankStatus,
              selected = action != RosterItemAction.SKIP,
            ),
          )
        },
      ) {
        Text("Apply")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Close") }
    },
  )

  if (showSeparateConfirm) {
    AlertDialog(
      onDismissRequest = { showSeparateConfirm = false },
      title = { Text("Import as separate contact?") },
      text = {
        Text(
          "This contact has overlapping phone numbers with an existing NexusOS profile. Importing it separately may make Caller ID ambiguous for shared numbers.",
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showSeparateConfirm = false
            action = RosterItemAction.IMPORT_SEPARATE
            onUpdateItem(
              item.copy(
                action = RosterItemAction.IMPORT_SEPARATE,
                separateImportConfirmed = true,
                selected = true,
              ),
            )
          },
        ) {
          Text("Confirm separate import")
        }
      },
      dismissButton = {
        TextButton(onClick = { showSeparateConfirm = false }) { Text("Cancel") }
      },
    )
  }
}

@Composable
private fun RosterCompletionContent(
  summary: RosterImportSummary,
  modifier: Modifier = Modifier,
  onViewImported: () -> Unit,
  onReviewSkipped: () -> Unit,
  onViewIssues: () -> Unit,
  onDisableRosterImport: (() -> Unit)? = null,
  onDone: () -> Unit,
) {
  var disabledNow by remember { mutableStateOf(false) }
  Column(
    modifier = modifier
      .verticalScroll(rememberScrollState())
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Card(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(16.dp),
      border = NexusFrostedStyle.borderStroke(MaterialTheme.colorScheme),
      colors = NexusFrostedStyle.cardColors(),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text("Import successful", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        SummaryMetricRow("New contacts added", summary.addedCount)
        SummaryMetricRow("Existing contacts updated", summary.updatedCount)
        SummaryMetricRow("Already up to date", summary.alreadyUpToDateCount)
        SummaryMetricRow("Skipped conflicts", summary.skippedConflictsCount)
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        SummaryMetricRow("Photos imported", summary.photosImportedCount)
        SummaryMetricRow("Existing photos preserved", summary.existingPhotosPreservedCount)
        SummaryMetricRow("Photos unavailable", summary.photosUnavailableCount)
        SummaryMetricRow("Failed records", summary.failedCount)

        summary.safetyBackupPath?.let { path ->
          HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
          Text(
            text = "Safety backup saved at: $path",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    if (summary.importedProfileIds.isNotEmpty()) {
      Button(onClick = onViewImported, modifier = Modifier.fillMaxWidth()) {
        Text("View imported contacts (${summary.importedProfileIds.size})")
      }
    }
    if (summary.skippedRowKeys.isNotEmpty()) {
      OutlinedButton(onClick = onReviewSkipped, modifier = Modifier.fillMaxWidth()) {
        Text("Review skipped contacts (${summary.skippedRowKeys.size})")
      }
    }
    if (summary.issueMessages.isNotEmpty()) {
      OutlinedButton(onClick = onViewIssues, modifier = Modifier.fillMaxWidth()) {
        Text("View import issues (${summary.issueMessages.size})")
      }
    }
    if (onDisableRosterImport != null) {
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = if (disabledNow) {
              "Roster Import has been hidden from your regular import menu. Your imported contacts remain safely in NexusOS."
            } else {
              "Finished importing? You can hide Roster Import from your regular import menu in Settings."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (!disabledNow) {
            OutlinedButton(
              onClick = {
                onDisableRosterImport()
                disabledNow = true
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Disable Roster Import")
            }
          }
        }
      }
    }
    OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
      Text("Done")
    }
  }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? =
  runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
      if (cursor.moveToFirst()) cursor.getString(0) else null
    }
  }.getOrNull()
