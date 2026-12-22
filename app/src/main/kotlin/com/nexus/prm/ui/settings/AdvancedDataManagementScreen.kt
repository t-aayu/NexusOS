package com.nexus.prm.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.DiagnosticsReportBuilder
import com.nexus.prm.data.DirectoryRepository
import com.nexus.prm.data.DuplicateMatcher
import com.nexus.prm.data.OptionalFeatureStore
import com.nexus.prm.data.PersonProfile
import com.nexus.prm.data.roster.RosterImportEngine
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class DataAuditFilter(val label: String) {
  ALL("All"),
  DUPLICATES("Possible duplicates"),
  MISSING_PHONE("Missing mobile"),
  MISSING_PHOTO("Missing photo"),
  INCOMPLETE_PRO("Incomplete details"),
}

@Composable
internal fun AdvancedDataManagementScreen(
  repository: DirectoryRepository,
  optionalFeatureStore: OptionalFeatureStore,
  onBack: () -> Unit,
  onOpenProfile: (String) -> Unit,
  onOpenOptionalFeatures: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val optionalState by optionalFeatureStore.state.collectAsStateWithLifecycle()
  val profiles by repository.profiles.collectAsStateWithLifecycle()
  val trashedProfiles by repository.trashedProfiles.collectAsStateWithLifecycle()
  val groups by repository.groups.collectAsStateWithLifecycle()

  if (!optionalState.advancedDataManagementEnabled) {
    DisabledOptionalFeaturePage(
      title = "Advanced Data Management",
      message = "Advanced Data Management is disabled. You can enable it in Settings \u2192 Optional Features.",
      onBack = onBack,
      onOpenOptionalFeatures = onOpenOptionalFeatures,
    )
    return
  }

  var activeFilter by remember { mutableStateOf(DataAuditFilter.ALL) }
  var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
  var showBulkEditDialog by remember { mutableStateOf(false) }
  var showOrphanedDialog by remember { mutableStateOf(false) }
  var statusMsg by remember { mutableStateOf<String?>(null) }
  var errorMsg by remember { mutableStateOf<String?>(null) }
  var busy by remember { mutableStateOf(false) }

  // Audit metrics
  val duplicateIds = remember(profiles) {
    val phoneOwners = hashMapOf<String, MutableSet<String>>()
    val emailOwners = hashMapOf<String, MutableSet<String>>()
    for (p in profiles) {
      for (phone in p.allPhoneValues()) {
        val key = RosterImportEngine.canonicalPhoneVariants(phone).minByOrNull { it.length }
        if (key != null) phoneOwners.getOrPut(key) { linkedSetOf() }.add(p.id)
      }
      for (email in p.allEmailValues()) {
        val norm = DuplicateMatcher.normalizeEmail(email)
        if (norm.isNotEmpty()) emailOwners.getOrPut(norm) { linkedSetOf() }.add(p.id)
      }
    }
    buildSet {
      phoneOwners.values.filter { it.size > 1 }.forEach { addAll(it) }
      emailOwners.values.filter { it.size > 1 }.forEach { addAll(it) }
    }
  }

  val missingPhoneCount = remember(profiles) { profiles.count { it.allPhoneValues().isEmpty() } }
  val missingPhotoCount = remember(profiles) { profiles.count { it.photoFileName.isNullOrBlank() } }
  val incompleteProCount = remember(profiles) {
    profiles.count { it.service.isBlank() && it.organisation.isBlank() && it.designation.isBlank() }
  }

  val storageStats = remember(profiles, trashedProfiles) {
    val dirFile = File(context.filesDir, "nexus_directory.enc")
    val photosDir = File(context.filesDir, "photos")
    val photoFiles = photosDir.listFiles()?.filter { it.isFile }.orEmpty()
    val referenced = (
      profiles.mapNotNull { it.photoFileName?.takeIf { n -> n.isNotBlank() } } +
        trashedProfiles.mapNotNull { it.profile.photoFileName?.takeIf { n -> n.isNotBlank() } }
      ).toSet()
    val orphaned = photoFiles.filter { it.name !in referenced }
    Triple(
      if (dirFile.exists()) dirFile.length() else 0L,
      photoFiles.sumOf { it.length() },
      orphaned,
    )
  }

  val visibleProfiles = remember(profiles, activeFilter, duplicateIds) {
    when (activeFilter) {
      DataAuditFilter.ALL -> profiles
      DataAuditFilter.DUPLICATES -> profiles.filter { it.id in duplicateIds }
      DataAuditFilter.MISSING_PHONE -> profiles.filter { it.allPhoneValues().isEmpty() }
      DataAuditFilter.MISSING_PHOTO -> profiles.filter { it.photoFileName.isNullOrBlank() }
      DataAuditFilter.INCOMPLETE_PRO -> profiles.filter {
        it.service.isBlank() && it.organisation.isBlank() && it.designation.isBlank()
      }
    }
  }

  SettingsPage(
    title = "Advanced Data Management",
    onBack = onBack,
    busy = busy,
    statusMessage = statusMsg,
    errorMessage = errorMsg,
  ) {
    // Summary & integrity card
    Card(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(18.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Directory Statistics & Integrity", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        AuditRow("Total contacts", "${profiles.size}")
        AuditRow("Possible duplicates", "${duplicateIds.size}")
        AuditRow("Missing mobile numbers", "$missingPhoneCount")
        AuditRow("Missing photographs", "$missingPhotoCount")
        AuditRow("Incomplete professional details", "$incompleteProCount")
        AuditRow("Groups", "${groups.size}")
        AuditRow("Directory storage", DiagnosticsReportBuilder.formatBytes(storageStats.first))
        AuditRow("Photograph storage", DiagnosticsReportBuilder.formatBytes(storageStats.second))
        AuditRow("Unreferenced photo files", "${storageStats.third.size}")
        if (storageStats.third.isNotEmpty()) {
          OutlinedButton(
            onClick = { showOrphanedDialog = true },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
          ) {
            Text("Review ${storageStats.third.size} unreferenced photo file(s)")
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
      DataAuditFilter.entries.forEach { f ->
        FilterChip(
          selected = activeFilter == f,
          onClick = { activeFilter = f },
          label = { Text(f.label) },
        )
      }
    }

    // Selection & Bulk edit bar
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text("${selectedIds.size} selected (of ${visibleProfiles.size})", style = MaterialTheme.typography.bodySmall)
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { selectedIds = visibleProfiles.map { it.id }.toSet() }) { Text("Select visible") }
        TextButton(onClick = { selectedIds = emptySet() }, enabled = selectedIds.isNotEmpty()) { Text("Clear") }
      }
    }

    Button(
      onClick = { showBulkEditDialog = true },
      enabled = selectedIds.isNotEmpty() && !busy,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Bulk edit ${selectedIds.size} selected contact(s)")
    }

    // Preview list (capped to keep SettingsPage scroll snappy, tap to open profile or check to select)
    Card(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(16.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
      Column(modifier = Modifier.padding(8.dp)) {
        if (visibleProfiles.isEmpty()) {
          Text(
            "No contacts match this audit filter.",
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          visibleProfiles.take(100).forEachIndexed { index, profile ->
            if (index > 0) HorizontalDivider()
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenProfile(profile.id) }
                .padding(horizontal = 6.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Checkbox(
                checked = profile.id in selectedIds,
                onCheckedChange = { checked ->
                  selectedIds = if (checked) selectedIds + profile.id else selectedIds - profile.id
                },
              )
              Spacer(Modifier.width(4.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(profile.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(
                  profile.primaryPhone().takeIf { it.isNotBlank() },
                  listOf(profile.service, profile.serviceBatch).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() },
                ).joinToString(" \u00B7 ")
                if (sub.isNotBlank()) {
                  Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
              }
            }
          }
          if (visibleProfiles.size > 100) {
            Text(
              "Showing first 100 of ${visibleProfiles.size} contacts. Use 'Select visible' to bulk-edit all ${visibleProfiles.size}.",
              modifier = Modifier.padding(10.dp),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }

  // Bulk Edit Dialog (preserves populated values by default; requires explicit confirmation to overwrite)
  if (showBulkEditDialog) {
    var categoryInput by remember { mutableStateOf("") }
    var addTagInput by remember { mutableStateOf("") }
    var removeTagInput by remember { mutableStateOf("") }
    var serviceInput by remember { mutableStateOf("") }
    var batchInput by remember { mutableStateOf("") }
    var selectedGroupId by remember { mutableStateOf<String?>(null) }
    var allowOverwrite by remember { mutableStateOf(false) }

    AlertDialog(
      onDismissRequest = { showBulkEditDialog = false },
      title = { Text("Bulk edit ${selectedIds.size} contact(s)") },
      text = {
        Column(
          modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            "Only filled fields below are applied. Existing populated values are preserved unless you explicitly allow overwriting.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedTextField(value = categoryInput, onValueChange = { categoryInput = it }, label = { Text("Set category (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = addTagInput, onValueChange = { addTagInput = it }, label = { Text("Add tag (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = removeTagInput, onValueChange = { removeTagInput = it }, label = { Text("Remove tag (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = serviceInput, onValueChange = { serviceInput = it }, label = { Text("Set service (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = batchInput, onValueChange = { batchInput = it }, label = { Text("Set service batch (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          if (groups.isNotEmpty()) {
            val chosenName = groups.firstOrNull { it.id == selectedGroupId }?.name ?: "None"
            Text("Add to group: $chosenName", style = MaterialTheme.typography.labelSmall)
            Row(
              modifier = Modifier.horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              groups.forEach { g ->
                FilterChip(
                  selected = selectedGroupId == g.id,
                  onClick = { selectedGroupId = if (selectedGroupId == g.id) null else g.id },
                  label = { Text(g.name) },
                )
              }
            }
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = allowOverwrite, onCheckedChange = { allowOverwrite = it })
            Text("Overwrite already-populated fields", style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            val targets = profiles.filter { it.id in selectedIds }
            showBulkEditDialog = false
            busy = true
            errorMsg = null
            scope.launch {
              runCatching {
                withContext(Dispatchers.IO) {
                  val cat = categoryInput.trim()
                  val addTag = addTagInput.trim()
                  val remTag = removeTagInput.trim()
                  val svc = serviceInput.trim()
                  val batch = batchInput.trim()
                  if (targets.size > 5 || allowOverwrite) {
                    repository.createPreImportSafetyBackup()
                  }
                  val updatedProfiles = mutableListOf<PersonProfile>()
                  for (p in targets) {
                    val nextCategory = if (cat.isNotEmpty() && (allowOverwrite || p.categoryLabel().isNullOrBlank())) cat else p.customCategory
                    val nextService = if (svc.isNotEmpty() && (allowOverwrite || p.service.isBlank())) svc else p.service
                    val nextBatch = if (batch.isNotEmpty() && (allowOverwrite || p.serviceBatch.isBlank())) batch else p.serviceBatch
                    var nextTags = p.tags
                    if (addTag.isNotEmpty() && nextTags.none { it.equals(addTag, ignoreCase = true) }) {
                      nextTags = nextTags + addTag
                    }
                    if (remTag.isNotEmpty()) {
                      nextTags = nextTags.filterNot { it.equals(remTag, ignoreCase = true) }
                    }
                    val changed = nextCategory != p.customCategory ||
                      nextService != p.service ||
                      nextBatch != p.serviceBatch ||
                      nextTags != p.tags
                    if (changed) {
                      updatedProfiles += p.copy(
                        customCategory = nextCategory,
                        service = nextService,
                        serviceBatch = nextBatch,
                        tags = nextTags,
                        updatedAtEpochMs = System.currentTimeMillis(),
                      )
                    }
                  }
                  if (updatedProfiles.isNotEmpty()) {
                    repository.saveProfilesBatch(updatedProfiles)
                  }
                  selectedGroupId?.let { gid ->
                    val grp = groups.firstOrNull { it.id == gid }
                    if (grp != null) {
                      val mergedMembers = (grp.memberIds + targets.map { it.id }).distinct()
                      repository.setGroupMembers(gid, mergedMembers)
                    }
                  }
                  updatedProfiles.size
                }
              }.onSuccess { count ->
                busy = false
                selectedIds = emptySet()
                statusMsg = "Bulk edit completed: updated $count contact(s)."
              }.onFailure {
                busy = false
                errorMsg = it.message ?: "Bulk edit failed."
              }
            }
          },
        ) {
          Text("Apply")
        }
      },
      dismissButton = {
        TextButton(onClick = { showBulkEditDialog = false }) { Text("Cancel") }
      },
    )
  }

  // Verified orphaned photo review dialog (never deletes automatically)
  if (showOrphanedDialog) {
    val orphaned = storageStats.third
    AlertDialog(
      onDismissRequest = { showOrphanedDialog = false },
      title = { Text("Unreferenced photo files (${orphaned.size})") },
      text = {
        Text(
          "These ${orphaned.size} file(s) in NexusOS's photo folder (${DiagnosticsReportBuilder.formatBytes(orphaned.sumOf { it.length() })}) are not referenced by any current contact profile. Removing them only cleans unreferenced files and never touches active contact photographs.",
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showOrphanedDialog = false
            scope.launch {
              val deleted = withContext(Dispatchers.IO) {
                val liveRefs = (
                  repository.profiles.value.mapNotNull { it.photoFileName } +
                    repository.trashedProfiles.value.mapNotNull { it.profile.photoFileName }
                  ).toSet()
                orphaned.count { file ->
                  // Re-verify right before deletion that it is genuinely unreferenced
                  file.name !in liveRefs && runCatching { file.delete() }.getOrDefault(false)
                }
              }
              statusMsg = "Removed $deleted verified unreferenced photo file(s)."
            }
          },
        ) {
          Text("Remove unreferenced")
        }
      },
      dismissButton = {
        TextButton(onClick = { showOrphanedDialog = false }) { Text("Keep all") }
      },
    )
  }
}

@Composable
private fun AuditRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
  }
}
