package com.nexus.prm.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.OptionalFeatureStore
import com.nexus.prm.data.roster.RosterTemplatesAndSamples
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun RosterImportSettingsScreen(
  optionalFeatureStore: OptionalFeatureStore,
  onBack: () -> Unit,
  onOpenImportRoster: () -> Unit,
  onOpenValidateRoster: () -> Unit,
  onOpenCreateUsingAi: () -> Unit,
  onOpenCreateFromCsv: () -> Unit,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val scope = rememberCoroutineScope()
  val state by optionalFeatureStore.state.collectAsStateWithLifecycle()
  val enabled = state.rosterImportEnabled
  var statusMsg by remember { mutableStateOf<String?>(null) }
  var errorMsg by remember { mutableStateOf<String?>(null) }

  val saveJsonTemplateLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      runCatching {
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(RosterTemplatesAndSamples.buildJsonTemplate().toByteArray(StandardCharsets.UTF_8))
          } ?: error("Could not open destination file.")
        }
      }.onSuccess {
        statusMsg = "Saved ${RosterTemplatesAndSamples.JSON_TEMPLATE_FILENAME}."
        errorMsg = null
      }.onFailure {
        errorMsg = it.message ?: "Could not save JSON template."
      }
    }
  }

  val saveCsvTemplateLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("text/csv"),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      runCatching {
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(RosterTemplatesAndSamples.buildCsvTemplate().toByteArray(StandardCharsets.UTF_8))
          } ?: error("Could not open destination file.")
        }
      }.onSuccess {
        statusMsg = "Saved ${RosterTemplatesAndSamples.CSV_TEMPLATE_FILENAME}."
        errorMsg = null
      }.onFailure {
        errorMsg = it.message ?: "Could not save CSV template."
      }
    }
  }

  val saveSampleZipLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/zip"),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      runCatching {
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            RosterTemplatesAndSamples.writeSampleZip(out)
          } ?: error("Could not open destination file.")
        }
      }.onSuccess {
        statusMsg = "Saved ${RosterTemplatesAndSamples.SAMPLE_ZIP_FILENAME} (5 synthetic contacts, 3 sample photos)."
        errorMsg = null
      }.onFailure {
        errorMsg = it.message ?: "Could not save sample ZIP."
      }
    }
  }

  SettingsPage(
    title = "Roster Import",
    onBack = onBack,
    statusMessage = statusMsg,
    errorMessage = errorMsg,
  ) {
    // 1. Feature availability
    SectionCard(title = "Feature availability") {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Enable Roster Import", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
          Text(
            "Shows ZIP/JSON Roster Import in the main import menu and unlocks direct roster imports. Disabling never deletes existing data.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
          checked = enabled,
          onCheckedChange = { optionalFeatureStore.setRosterImportEnabled(it) },
        )
      }
    }

    // 2. Import
    SectionCard(title = "Import") {
      ListItem(
        headlineContent = { Text("Import ZIP or JSON") },
        supportingContent = {
          Text(
            if (enabled) {
              "Preview, merge, resolve conflicts, and import a roster archive"
            } else {
              "Enable Roster Import above to import a roster"
            },
          )
        },
        leadingContent = { Icon(Icons.Outlined.FolderZip, contentDescription = null) },
        modifier = Modifier.clickable {
          if (enabled) {
            onOpenImportRoster()
          } else {
            Toast.makeText(
              context,
              "Roster Import is disabled. Enable it above to import.",
              Toast.LENGTH_SHORT,
            ).show()
          }
        },
      )
      HorizontalDivider()
      ListItem(
        headlineContent = { Text("Validate roster without importing") },
        supportingContent = { Text("Check schema, photos, duplicates, and conflicts without modifying your directory") },
        leadingContent = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onOpenValidateRoster),
      )
    }

    // 3. Prepare a roster
    SectionCard(title = "Prepare a roster") {
      ListItem(
        headlineContent = { Text("Create using AI") },
        supportingContent = { Text("Generate a tailored offline prompt for an external AI assistant") },
        leadingContent = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onOpenCreateUsingAi),
      )
      HorizontalDivider()
      ListItem(
        headlineContent = { Text("Create from CSV and photographs") },
        supportingContent = { Text("Build a validated NexusOS ZIP archive locally from a CSV and photo folder") },
        leadingContent = { Icon(Icons.Outlined.TableChart, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onOpenCreateFromCsv),
      )
      HorizontalDivider()
      ListItem(
        headlineContent = { Text("Download JSON template") },
        supportingContent = { Text("Save ${RosterTemplatesAndSamples.JSON_TEMPLATE_FILENAME} (schema v1)") },
        leadingContent = { Icon(Icons.Outlined.Description, contentDescription = null) },
        trailingContent = {
          TextButton(
            onClick = {
              clipboard.setText(AnnotatedString(RosterTemplatesAndSamples.buildJsonTemplate()))
              statusMsg = "JSON template copied to clipboard."
            },
          ) {
            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy JSON template")
          }
        },
        modifier = Modifier.clickable {
          saveJsonTemplateLauncher.launch(RosterTemplatesAndSamples.JSON_TEMPLATE_FILENAME)
        },
      )
      HorizontalDivider()
      ListItem(
        headlineContent = { Text("Download CSV template") },
        supportingContent = { Text("Save ${RosterTemplatesAndSamples.CSV_TEMPLATE_FILENAME} with all supported columns") },
        leadingContent = { Icon(Icons.Outlined.Download, contentDescription = null) },
        modifier = Modifier.clickable {
          saveCsvTemplateLauncher.launch(RosterTemplatesAndSamples.CSV_TEMPLATE_FILENAME)
        },
      )
      HorizontalDivider()
      ListItem(
        headlineContent = { Text("Download sample ZIP") },
        supportingContent = { Text("Save ${RosterTemplatesAndSamples.SAMPLE_ZIP_FILENAME} (5 fictional contacts + 3 synthetic photos)") },
        leadingContent = { Icon(Icons.Outlined.FolderZip, contentDescription = null) },
        modifier = Modifier.clickable {
          saveSampleZipLauncher.launch(RosterTemplatesAndSamples.SAMPLE_ZIP_FILENAME)
        },
      )
    }

    // 4. Help (always accessible, expandable)
    SectionCard(title = "Help & Built-in Guide") {
      ExpandableHelpItem(
        title = "How to Import a Professional Directory",
        initiallyExpanded = false,
      ) {
        Text(
          text = """
Step 1 — Prepare the source
Obtain a professional directory containing names, mobile numbers, email addresses, services, service batches, cadres, designations, organisations, or photographs (PDF, spreadsheet, CSV, or structured document).

Step 2 — Create a compatible roster
Use the built-in AI extraction prompt, the offline CSV-to-Roster creator, or the downloadable JSON template.

Step 3 — Validate the archive
Use "Validate roster without importing" to verify schema version, photos, duplicates, and conflicts before touching your directory.

Step 4 — Preview and select
Review new contacts, existing contacts, safe updates, and conflicts.

Step 5 — Import
Confirm your selection. NexusOS creates an automatic pre-import safety backup before committing changes.

Step 6 — Verify
Check imported profiles and photographs, then disable Roster Import again if you want a minimal everyday menu.

Note: Importing a roster saves contacts into NexusOS only. It does not automatically save contacts into Android Contacts — Android Contacts Export is a separate, user-initiated action.
          """.trimIndent(),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      HorizontalDivider()
      ExpandableHelpItem(title = "Supported fields") {
        Text(
          text = "Schema version 1 supports: name, phones (JSON array), emails (JSON array), service, service_batch, cadre, fc_batch, designation, organisation, category, tags (JSON array), training_group, other_details (including formatted UPSC rank lines such as 'UPSC 2025 Rank 143'), and photo_path. Multiple phones, emails, and tags must be JSON arrays (or separated by ';' in CSV). Missing optional fields can be omitted.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      HorizontalDivider()
      ExpandableHelpItem(title = "Photograph requirements") {
        Text(
          text = "Place photos inside photos/ in the ZIP archive (JPEG, JPG, PNG, or WebP) and reference each one by its exact relative photo_path (e.g. photos/0001.jpg). Use photo_path: null when a photo is unavailable — missing photos never shift other contacts' photos. Existing NexusOS profile photos are preserved by default.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      HorizontalDivider()
      ExpandableHelpItem(title = "Duplicate and conflict handling") {
        Text(
          text = "NexusOS matches incoming numbers against all primary and secondary numbers using normalised formats (e.g. +91 and local 10-digit numbers match, while international/Bhutanese numbers are preserved). Missing fields are safely merged in place; conflicting fields (such as different services or UPSC ranks for the same year) require your review.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      HorizontalDivider()
      ExpandableHelpItem(title = "Privacy and data safety") {
        Text(
          text = "NexusOS is 100% offline with zero internet permissions or cloud uploads. Roster Import creates a verified safety backup before writing changes, preserves personal notes, favourites, relationships, and existing photos, and cleans up temporary staging files automatically.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun SectionCard(
  title: String,
  content: @Composable () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
      )
      content()
    }
  }
}

@Composable
private fun ExpandableHelpItem(
  title: String,
  initiallyExpanded: Boolean = false,
  content: @Composable () -> Unit,
) {
  var expanded by remember { mutableStateOf(initiallyExpanded) }
  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clickable { expanded = !expanded }
        .padding(vertical = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
      Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
    }
    AnimatedVisibility(visible = expanded) {
      Column(modifier = Modifier.padding(bottom = 8.dp)) {
        content()
      }
    }
  }
}
