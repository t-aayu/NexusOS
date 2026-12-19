package com.nexus.prm.ui.imports

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.AndroidContactImportRules
import com.nexus.prm.data.AndroidContactsReader
import com.nexus.prm.data.AutoImportCandidate
import com.nexus.prm.data.AutoImportIgnoreState
import com.nexus.prm.data.AutoImportIgnoreStore
import com.nexus.prm.data.AutoImportSelection
import com.nexus.prm.data.DeviceContact
import com.nexus.prm.data.DirectoryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoImportScreen(
  repository: DirectoryRepository,
  ignoreStore: AutoImportIgnoreStore,
  onBack: () -> Unit,
  onImported: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val existingProfiles by repository.profiles.collectAsStateWithLifecycle()
  val ignoreState by ignoreStore.state.collectAsStateWithLifecycle()

  var hasPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
        PackageManager.PERMISSION_GRANTED,
    )
  }
  var isLoading by remember { mutableStateOf(false) }
  var deviceContacts by remember { mutableStateOf<List<DeviceContact>>(emptyList()) }
  var isSaving by remember { mutableStateOf(false) }
  var saveError by remember { mutableStateOf<String?>(null) }
  var showIgnoredDialog by remember { mutableStateOf(false) }

  // Temporary per-session selections (not persisted if user cancels).
  // Keyed by contactId -> set of selected raw number values.
  val selectedNumbersByContact = remember { mutableStateMapOf<String, Set<String>>() }
  val chosenTargetByContact = remember { mutableStateMapOf<String, String>() }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasPermission = granted
  }

  LaunchedEffect(hasPermission) {
    if (hasPermission && deviceContacts.isEmpty()) {
      isLoading = true
      deviceContacts = withContext(Dispatchers.IO) {
        AndroidContactsReader.readContacts(context)
      }
      isLoading = false
    }
  }

  var baseCandidates by remember { mutableStateOf<List<AutoImportCandidate>>(emptyList()) }

  // Scan device contacts vs existing NexusOS profiles ONCE off the main thread
  LaunchedEffect(deviceContacts, existingProfiles) {
    if (deviceContacts.isEmpty()) {
      baseCandidates = emptyList()
    } else {
      baseCandidates = withContext(Dispatchers.Default) {
        AndroidContactImportRules.scanAutoImportCandidates(
          deviceContacts = deviceContacts,
          existingProfiles = existingProfiles,
          ignoreState = AutoImportIgnoreState(),
        )
      }
    }
  }

  // Applying "Don't suggest again" is now an instant O(K) filter with zero re-scanning
  val candidates = remember(baseCandidates, ignoreState) {
    AndroidContactImportRules.filterCandidatesByIgnoreState(
      baseCandidates = baseCandidates,
      ignoreState = ignoreState,
    )
  }

  // Initialize temporary selection for newly visible candidates (e.g. first scan or unignored item).
  LaunchedEffect(candidates) {
    candidates.forEach { candidate ->
      val cid = candidate.contact.contactId
      val eligibleValues = candidate.eligibleNewPhones.map { it.value }.toSet()
      val existing = selectedNumbersByContact[cid]
      if (existing == null) {
        selectedNumbersByContact[cid] = eligibleValues
      } else {
        selectedNumbersByContact[cid] = existing.intersect(eligibleValues)
      }
    }
  }

  val totalSelectedNumbers = candidates.sumOf { candidate ->
    selectedNumbersByContact[candidate.contact.contactId]?.size ?: 0
  }
  val unresolvedSelectedConflicts = candidates.count { candidate ->
    val selected = selectedNumbersByContact[candidate.contact.contactId].orEmpty()
    selected.isNotEmpty() &&
      candidate.isConflict &&
      chosenTargetByContact[candidate.contact.contactId] == null
  }

  BackHandler(enabled = !isSaving) {
    onBack()
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.background,
          titleContentColor = MaterialTheme.colorScheme.onBackground,
        ),
        title = { Text("Auto Import", fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
          IconButton(onClick = onBack, enabled = !isSaving) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          if (ignoreState.totalCount > 0) {
            TextButton(onClick = { showIgnoredDialog = true }, enabled = !isSaving) {
              Text("Ignored (${ignoreState.totalCount})")
            }
          }
        },
      )
    },
  ) { innerPadding ->
    if (!hasPermission) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(24.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            text = "Contacts permission needed",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Nexus scans Android Contacts in read-only mode to find new numbers and never modifies your Android contacts.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Button(onClick = { permissionLauncher.launch(Manifest.permission.READ_CONTACTS) }) {
            Text("Allow read-only access")
          }
        }
      }
      return@Scaffold
    }

    if (isLoading) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
        contentAlignment = Alignment.Center,
      ) {
        CircularProgressIndicator()
      }
      return@Scaffold
    }

    if (candidates.isEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(24.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            text = "No new numbers found",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Every eligible number in Android Contacts is either already saved in NexusOS or marked as ignored.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (ignoreState.totalCount > 0) {
            OutlinedButton(onClick = { showIgnoredDialog = true }) {
              Text("Review ignored (${ignoreState.totalCount})")
            }
          }
          Button(onClick = onBack) {
            Text("Back to People")
          }
        }
      }
      return@Scaffold
    }

    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      LazyColumn(
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        item {
          Text(
            text = "${candidates.size} contact(s) with new numbers · $totalSelectedNumbers number(s) selected",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        items(candidates, key = { it.contact.contactId }) { candidate ->
          val cid = candidate.contact.contactId
          val selectedForContact = selectedNumbersByContact[cid].orEmpty()
          val allEligibleSelected = candidate.eligibleNewPhones.isNotEmpty() &&
            candidate.eligibleNewPhones.all { it.value in selectedForContact }

          AutoImportCandidateCard(
            candidate = candidate,
            selectedNumbers = selectedForContact,
            allSelected = allEligibleSelected,
            chosenTargetProfileId = chosenTargetByContact[cid],
            enabled = !isSaving,
            onToggleSelectAll = {
              selectedNumbersByContact[cid] = if (allEligibleSelected) {
                emptySet()
              } else {
                candidate.eligibleNewPhones.map { it.value }.toSet()
              }
            },
            onToggleNumber = { numberValue ->
              val current = selectedNumbersByContact[cid].orEmpty()
              selectedNumbersByContact[cid] = if (numberValue in current) {
                current - numberValue
              } else {
                current + numberValue
              }
            },
            onSelectConflictTarget = { targetId ->
              chosenTargetByContact[cid] = targetId
            },
            onIgnoreContact = {
              selectedNumbersByContact.remove(cid)
              chosenTargetByContact.remove(cid)
              ignoreStore.ignoreContact(cid, candidate.contact.displayName)
            },
            onIgnoreNumber = { numberValue ->
              selectedNumbersByContact[cid] = selectedNumbersByContact[cid].orEmpty() - numberValue
              ignoreStore.ignoreNumber(numberValue, candidate.contact.displayName)
            },
          )
        }
      }

      saveError?.let { msg ->
        Text(
          text = msg,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodySmall,
          modifier = Modifier.padding(horizontal = 16.dp),
        )
      }

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        OutlinedButton(
          onClick = onBack,
          enabled = !isSaving,
          modifier = Modifier.weight(1f),
        ) {
          Text("Cancel")
        }
        Button(
          enabled = !isSaving && totalSelectedNumbers > 0 && unresolvedSelectedConflicts == 0,
          modifier = Modifier.weight(1f),
          onClick = {
            isSaving = true
            saveError = null
            scope.launch {
              try {
                val selections = candidates.mapNotNull { candidate ->
                  val cid = candidate.contact.contactId
                  val chosenValues = selectedNumbersByContact[cid].orEmpty()
                  val chosenPhones = candidate.eligibleNewPhones.filter { it.value in chosenValues }
                  if (chosenPhones.isEmpty()) return@mapNotNull null
                  AutoImportSelection(
                    contactId = cid,
                    selectedPhones = chosenPhones,
                    targetProfileId = chosenTargetByContact[cid],
                  )
                }
                val result = withContext(Dispatchers.IO) {
                  AndroidContactImportRules.saveAutoImportSelections(
                    candidates = candidates,
                    selections = selections,
                    repository = repository,
                    loadPhotoBytes = { uri -> AndroidContactsReader.loadPhotoBytes(context, uri) },
                  )
                }
                onImported("${result.addedCount} added, ${result.updatedCount} updated, ${result.skippedCount} skipped.")
              } catch (cancelled: CancellationException) {
                throw cancelled
              } catch (t: Exception) {
                saveError = t.message?.takeIf { it.isNotBlank() } ?: "Could not save selected numbers."
              } finally {
                isSaving = false
              }
            }
          },
        ) {
          Text(
            if (unresolvedSelectedConflicts > 0) {
              "Choose destination ($unresolvedSelectedConflicts)"
            } else {
              "Confirm ($totalSelectedNumbers)"
            },
          )
        }
      }
    }
  }

  if (showIgnoredDialog) {
    IgnoredEntriesDialog(
      ignoreState = ignoreState,
      onUndoContact = { ignoreStore.unignoreContact(it) },
      onUndoNumber = { ignoreStore.unignoreNumber(it) },
      onDismiss = { showIgnoredDialog = false },
    )
  }
}

@Composable
private fun AutoImportCandidateCard(
  candidate: AutoImportCandidate,
  selectedNumbers: Set<String>,
  allSelected: Boolean,
  chosenTargetProfileId: String?,
  enabled: Boolean,
  onToggleSelectAll: () -> Unit,
  onToggleNumber: (String) -> Unit,
  onSelectConflictTarget: (String) -> Unit,
  onIgnoreContact: () -> Unit,
  onIgnoreNumber: (String) -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = candidate.contact.displayName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          val targetLabel = when {
            candidate.singleTargetProfile != null ->
              "Add new numbers to ${candidate.singleTargetProfile!!.name}"
            candidate.isConflict ->
              "Existing numbers match multiple Nexus profiles — choose destination"
            else -> "New contact"
          }
          Text(
            text = targetLabel,
            style = MaterialTheme.typography.bodySmall,
            color = if (candidate.isConflict) {
              MaterialTheme.colorScheme.error
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
          )
        }
        TextButton(onClick = onIgnoreContact, enabled = enabled) {
          Text("Don't suggest again")
        }
      }

      if (candidate.eligibleNewPhones.size > 1) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggleSelectAll),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Checkbox(
            checked = allSelected,
            enabled = enabled,
            onCheckedChange = { onToggleSelectAll() },
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = if (allSelected) "Deselect all eligible numbers" else "Select all eligible numbers",
            style = MaterialTheme.typography.labelLarge,
          )
        }
      }

      candidate.eligibleNewPhones.forEach { phone ->
        val checked = phone.value in selectedNumbers
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onToggleNumber(phone.value) },
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Checkbox(
            checked = checked,
            enabled = enabled,
            onCheckedChange = { onToggleNumber(phone.value) },
          )
          Spacer(modifier = Modifier.width(4.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(phone.value, style = MaterialTheme.typography.bodyMedium)
            Text(
              text = phone.label,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(
            onClick = { onIgnoreNumber(phone.value) },
            enabled = enabled,
          ) {
            Icon(
              imageVector = Icons.Outlined.VisibilityOff,
              contentDescription = "Don't suggest ${phone.value} again",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      if (candidate.isConflict && selectedNumbers.isNotEmpty()) {
        HorizontalDivider()
        Text(
          text = "Destination profile:",
          style = MaterialTheme.typography.labelMedium,
        )
        candidate.matchedProfiles.forEach { target ->
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clickable(enabled = enabled) { onSelectConflictTarget(target.id) },
            verticalAlignment = Alignment.CenterVertically,
          ) {
            RadioButton(
              selected = chosenTargetProfileId == target.id,
              enabled = enabled,
              onClick = { onSelectConflictTarget(target.id) },
            )
            Column {
              Text(target.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
              if (target.primaryPhone().isNotBlank()) {
                Text(target.primaryPhone(), style = MaterialTheme.typography.bodySmall)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun IgnoredEntriesDialog(
  ignoreState: AutoImportIgnoreState,
  onUndoContact: (String) -> Unit,
  onUndoNumber: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Ignored contacts & numbers") },
    text = {
      if (ignoreState.totalCount == 0) {
        Text("No ignored contacts or numbers.")
      } else {
        LazyColumn(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 320.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(ignoreState.ignoredContacts, key = { "c-${it.contactId}" }) { entry ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(entry.displayName, fontWeight = FontWeight.Medium)
                Text("Entire contact ignored", style = MaterialTheme.typography.bodySmall)
              }
              TextButton(onClick = { onUndoContact(entry.contactId) }) {
                Text("Undo")
              }
            }
          }
          items(ignoreState.ignoredNumbers, key = { "n-${it.canonicalKey}" }) { entry ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(entry.rawNumber, fontWeight = FontWeight.Medium)
                Text("From ${entry.contactName}", style = MaterialTheme.typography.bodySmall)
              }
              TextButton(onClick = { onUndoNumber(entry.canonicalKey) }) {
                Text("Undo")
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text("Done")
      }
    },
  )
}
