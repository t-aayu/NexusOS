package com.nexus.prm.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.DirectoryRepository
import com.nexus.prm.data.OptionalFeatureStore
import com.nexus.prm.data.roster.AiPromptOptions
import com.nexus.prm.data.roster.CsvCommonDefaults
import com.nexus.prm.data.roster.CsvPhotoSource
import com.nexus.prm.data.roster.CsvToZipDraftResult
import com.nexus.prm.data.roster.RosterAiPromptGenerator
import com.nexus.prm.data.roster.RosterCsvToZipCreator
import com.nexus.prm.data.roster.RosterStandaloneValidator
import com.nexus.prm.data.roster.RosterValidationReport
import java.io.File
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ==================== 1. CREATE A ROSTER USING AI ====================

@Composable
internal fun CreateRosterAiScreen(
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current

  var options by remember { mutableStateOf(AiPromptOptions()) }
  var showPreview by remember { mutableStateOf(false) }
  var statusMsg by remember { mutableStateOf<String?>(null) }

  val prompt = remember(options) { RosterAiPromptGenerator.generatePrompt(options) }

  SettingsPage(
    title = "Create a Roster Using AI",
    onBack = onBack,
    statusMessage = statusMsg,
  ) {
    Text(
      text = "You can upload a directory document to a suitable external AI assistant capable of document processing and ZIP file generation. NexusOS itself never uploads any document or contact data.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // Privacy reminder
    Surface(
      color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
      shape = RoundedCornerShape(14.dp),
    ) {
      Row(
        modifier = Modifier.padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
        Text(
          text = "Only share directories with a service you trust and are authorised to use. These documents may contain personal information and photographs.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
        )
      }
    }

    Card(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(18.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Optional defaults (leave blank if not needed)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
          value = options.serviceBatch,
          onValueChange = { options = options.copy(serviceBatch = it) },
          label = { Text("Service batch (e.g. 2026)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = options.fcBatch,
          onValueChange = { options = options.copy(fcBatch = it) },
          label = { Text("Foundation Course batch") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = options.examinationYear,
          onValueChange = { options = options.copy(examinationYear = it) },
          label = { Text("Examination year (kept separate from service batch)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = options.defaultCategory,
          onValueChange = { options = options.copy(defaultCategory = it) },
          label = { Text("Default category") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = options.defaultOrganisation,
          onValueChange = { options = options.copy(defaultOrganisation = it) },
          label = { Text("Default organisation") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = options.commonTags,
          onValueChange = { options = options.copy(commonTags = it) },
          label = { Text("Common tags (comma-separated)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Include photographs", style = MaterialTheme.typography.bodyMedium)
          Switch(
            checked = options.includePhotographs,
            onCheckedChange = { options = options.copy(includePhotographs = it) },
          )
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Include examination rank", style = MaterialTheme.typography.bodyMedium)
          Switch(
            checked = options.includeExamRank,
            onCheckedChange = { options = options.copy(includeExamRank = it) },
          )
        }
      }
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(
        onClick = {
          clipboard.setText(AnnotatedString(prompt))
          statusMsg = "AI extraction prompt copied to clipboard."
        },
        modifier = Modifier.weight(1f),
      ) {
        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Copy prompt")
      }
      OutlinedButton(
        onClick = {
          val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "NexusOS Roster Extraction Prompt")
            putExtra(Intent.EXTRA_TEXT, prompt)
          }
          runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share AI prompt")) }
        },
        modifier = Modifier.weight(1f),
      ) {
        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Share prompt")
      }
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedButton(
        onClick = { showPreview = !showPreview },
        modifier = Modifier.weight(1f),
      ) {
        Text(if (showPreview) "Hide preview" else "Preview prompt")
      }
      TextButton(
        onClick = {
          options = AiPromptOptions()
          statusMsg = "Reset prompt options to defaults."
        },
      ) {
        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Reset")
      }
    }

    if (showPreview) {
      Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
      ) {
        Text(
          text = prompt,
          modifier = Modifier.padding(12.dp),
          style = MaterialTheme.typography.bodySmall,
          fontFamily = FontFamily.Monospace,
        )
      }
    }
  }
}

// ==================== 2. OFFLINE CSV-TO-ROSTER CREATOR ====================

@Composable
internal fun CsvToRosterCreatorScreen(
  optionalFeatureStore: OptionalFeatureStore,
  onBack: () -> Unit,
  onOpenImportRoster: () -> Unit,
  onOpenOptionalFeatures: () -> Unit = {},
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val optionalState by optionalFeatureStore.state.collectAsStateWithLifecycle()

  if (!optionalState.csvDirectoryCreatorEnabled) {
    DisabledOptionalFeaturePage(
      title = "CSV Directory Creator",
      message = "CSV Directory Creator is disabled. You can enable it in Settings \u2192 Optional Features.",
      onBack = onBack,
      onOpenOptionalFeatures = onOpenOptionalFeatures,
    )
    return
  }

  var csvFileName by remember { mutableStateOf<String?>(null) }
  var csvText by remember { mutableStateOf<String?>(null) }
  var detectedHeaders by remember { mutableStateOf<List<String>>(emptyList()) }
  var columnMapping by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
  var photoFolderName by remember { mutableStateOf<String?>(null) }
  var photoSources by remember { mutableStateOf<List<CsvPhotoSource>>(emptyList()) }

  var defaultBatch by remember { mutableStateOf("") }
  var defaultFcBatch by remember { mutableStateOf("") }
  var defaultCategory by remember { mutableStateOf("") }
  var defaultOrg by remember { mutableStateOf("") }
  var defaultTags by remember { mutableStateOf("") }

  var draft by remember { mutableStateOf<CsvToZipDraftResult?>(null) }
  var busy by remember { mutableStateOf(false) }
  var statusMsg by remember { mutableStateOf<String?>(null) }
  var errorMsg by remember { mutableStateOf<String?>(null) }
  var savedZipSuccess by remember { mutableStateOf(false) }

  fun rebuildDraft() {
    val text = csvText ?: return
    scope.launch {
      busy = true
      val defaults = CsvCommonDefaults(
        serviceBatch = defaultBatch.trim(),
        fcBatch = defaultFcBatch.trim(),
        category = defaultCategory.trim(),
        organisation = defaultOrg.trim(),
        tags = defaultTags.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() },
      )
      draft = withContext(Dispatchers.IO) {
        RosterCsvToZipCreator.buildDraft(
          csvText = text,
          columnMapping = columnMapping,
          defaults = defaults,
          photoSources = photoSources,
        )
      }
      busy = false
    }
  }

  val pickCsvLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      busy = true
      errorMsg = null
      statusMsg = null
      savedZipSuccess = false
      runCatching {
        withContext(Dispatchers.IO) {
          val name = queryDisplayName(context, uri) ?: "roster.csv"
          val text = context.contentResolver.openInputStream(uri)?.use {
            it.readBytes().toString(StandardCharsets.UTF_8)
          } ?: error("Could not read CSV file.")
          val headers = RosterCsvToZipCreator.detectHeaders(text)
          val mapping = RosterCsvToZipCreator.defaultColumnMapping(headers)
          Triple(name, text, headers to mapping)
        }
      }.onSuccess { (name, text, pair) ->
        csvFileName = name
        csvText = text
        detectedHeaders = pair.first
        columnMapping = pair.second
        busy = false
        rebuildDraft()
      }.onFailure {
        busy = false
        errorMsg = it.message ?: "Could not open CSV file."
      }
    }
  }

  val pickPhotosFolderLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocumentTree(),
  ) { treeUri ->
    if (treeUri == null) return@rememberLauncherForActivityResult
    scope.launch {
      busy = true
      errorMsg = null
      runCatching {
        withContext(Dispatchers.IO) {
          listPhotosInDocumentTree(context, treeUri)
        }
      }.onSuccess { sources ->
        photoSources = sources
        photoFolderName = "${sources.size} file(s) found in selected folder"
        busy = false
        rebuildDraft()
      }.onFailure {
        busy = false
        errorMsg = it.message ?: "Could not read selected photographs folder."
      }
    }
  }

  val saveZipLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/zip"),
  ) { destUri ->
    val activeDraft = draft ?: return@rememberLauncherForActivityResult
    if (destUri == null) return@rememberLauncherForActivityResult
    scope.launch {
      busy = true
      errorMsg = null
      statusMsg = null
      runCatching {
        withContext(Dispatchers.IO) {
          val tempDir = File(context.cacheDir, "roster_csv_validate")
          tempDir.mkdirs()
          context.contentResolver.openOutputStream(destUri)?.use { out ->
            RosterCsvToZipCreator.writeAndValidateZip(
              draft = activeDraft,
              outputStream = out,
              tempValidationDir = tempDir,
            )
          } ?: error("Could not open destination ZIP file.")
        }
      }.onSuccess { validatedCount ->
        busy = false
        savedZipSuccess = true
        statusMsg = "Saved and validated NexusOS roster ZIP ($validatedCount contacts). No contacts were added to your directory yet."
      }.onFailure {
        busy = false
        errorMsg = it.message ?: "Failed to create or validate roster ZIP."
      }
    }
  }

  SettingsPage(
    title = "Create Roster from CSV",
    onBack = onBack,
    busy = busy,
    statusMessage = statusMsg,
    errorMessage = errorMsg,
  ) {
    Text(
      text = "Build a validated NexusOS ZIP roster offline from a CSV file and an optional folder of profile photographs. Separate multiple phones, emails, or tags with ';' inside a CSV cell.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // Step 1: Select CSV & Optional Photo Folder
    Card(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(18.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("1. Source files", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        OutlinedButton(
          onClick = { pickCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*")) },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text(csvFileName ?: "Select CSV file", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        OutlinedButton(
          onClick = { pickPhotosFolderLauncher.launch(null) },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text(photoFolderName ?: "Select photographs folder (optional)", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }
    }

    // Step 2: Column mapping
    if (detectedHeaders.isNotEmpty()) {
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("2. Column mapping (${detectedHeaders.size} columns detected)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          RosterCsvToZipCreator.SUPPORTED_FIELDS.forEach { field ->
            var open by remember(field) { mutableStateOf(false) }
            val mappedIdx = columnMapping[field]
            val mappedName = mappedIdx?.let { detectedHeaders.getOrNull(it) } ?: "Not mapped"
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(field, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.45f))
              Box(modifier = Modifier.weight(0.55f)) {
                TextButton(onClick = { open = true }) {
                  Text(mappedName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                  DropdownMenuItem(
                    text = { Text("Not mapped") },
                    onClick = {
                      columnMapping = columnMapping - field
                      open = false
                      rebuildDraft()
                    },
                  )
                  detectedHeaders.forEachIndexed { idx, hdr ->
                    DropdownMenuItem(
                      text = { Text(hdr) },
                      onClick = {
                        columnMapping = columnMapping + (field to idx)
                        open = false
                        rebuildDraft()
                      },
                    )
                  }
                }
              }
            }
          }
        }
      }

      // Step 3: Optional common defaults
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("3. Optional common defaults", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          OutlinedTextField(value = defaultBatch, onValueChange = { defaultBatch = it }, label = { Text("Service batch") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = defaultFcBatch, onValueChange = { defaultFcBatch = it }, label = { Text("Foundation Course batch") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = defaultCategory, onValueChange = { defaultCategory = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = defaultOrg, onValueChange = { defaultOrg = it }, label = { Text("Organisation") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = defaultTags, onValueChange = { defaultTags = it }, label = { Text("Common tags (comma or semicolon)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedButton(onClick = { rebuildDraft() }, modifier = Modifier.fillMaxWidth()) {
            Text("Refresh preview")
          }
        }
      }
    }

    // Step 4: Preview & Save
    draft?.let { d ->
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("4. Preview & validation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          d.fatalError?.let { fatal ->
            Text(fatal, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          } ?: run {
            val matchedPhotos = d.contacts.count { it.archivePhotoPath != null }
            Text("Valid contacts: ${d.contacts.size}", style = MaterialTheme.typography.bodyMedium)
            Text("Matched photographs: $matchedPhotos", style = MaterialTheme.typography.bodySmall)
            if (d.errors.isNotEmpty()) {
              Text("Row errors: ${d.errors.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
              d.errors.take(5).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            if (d.warnings.isNotEmpty()) {
              Text("Warnings: ${d.warnings.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
              d.warnings.take(6).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
            Spacer(Modifier.size(4.dp))
            Button(
              onClick = { saveZipLauncher.launch("NexusOS_Roster.zip") },
              enabled = d.contacts.isNotEmpty() && !busy,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Save validated ZIP (${d.contacts.size} contacts)")
            }
            if (savedZipSuccess) {
              if (optionalState.rosterImportEnabled) {
                OutlinedButton(
                  onClick = onOpenImportRoster,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text("Open Roster Import to import ZIP")
                }
              } else {
                OutlinedButton(
                  onClick = {
                    optionalFeatureStore.setRosterImportEnabled(true)
                  },
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text("Enable Roster Import to import this ZIP")
                }
              }
            }
          }
        }
      }
    }
  }
}

// ==================== 3. STANDALONE ROSTER VALIDATOR ====================

@Composable
internal fun ValidateRosterScreen(
  repository: DirectoryRepository,
  optionalFeatureStore: OptionalFeatureStore,
  onBack: () -> Unit,
  onContinueToImport: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val existingProfiles by repository.profiles.collectAsStateWithLifecycle()
  val optionalState by optionalFeatureStore.state.collectAsStateWithLifecycle()

  var report by remember { mutableStateOf<RosterValidationReport?>(null) }
  var busy by remember { mutableStateOf(false) }

  val pickFileLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      busy = true
      val res = withContext(Dispatchers.IO) {
        val name = queryDisplayName(context, uri) ?: "roster"
        val tempDir = File(context.cacheDir, "roster_standalone_validate")
        tempDir.mkdirs()
        context.contentResolver.openInputStream(uri)?.use { stream ->
          RosterStandaloneValidator.validateStream(
            input = stream,
            sourceFileName = name,
            tempParentDir = tempDir,
            existingProfiles = existingProfiles,
          )
        } ?: RosterValidationReport(
          sourceFileName = name,
          schemaVersion = null,
          errors = listOf("Could not open the selected file."),
        )
      }
      report = res
      busy = false
    }
  }

  SettingsPage(
    title = "Validate Roster",
    onBack = onBack,
    busy = busy,
  ) {
    Text(
      text = "Inspect a ZIP or JSON roster archive using NexusOS's parser and safety checks without making any changes to your directory.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Button(
      onClick = {
        pickFileLauncher.launch(arrayOf("application/zip", "application/json", "application/octet-stream", "*/*"))
      },
      modifier = Modifier.fillMaxWidth(),
    ) {
      Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text(if (report == null) "Select ZIP or JSON file" else "Select another file")
    }

    report?.let { r ->
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(r.sourceFileName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          HorizontalDivider()
          StatRow("Schema version", r.schemaVersion?.toString() ?: "Invalid / unsupported")
          StatRow("Total contacts", "${r.totalContacts}")
          StatRow("Valid contacts", "${r.validContacts}")
          StatRow("Invalid contacts", "${r.invalidContacts}")
          StatRow("Available photographs", "${r.availablePhotos}")
          StatRow("Missing photographs", "${r.missingPhotos}")
          if (r.corruptPhotos > 0) StatRow("Corrupt photographs", "${r.corruptPhotos}")
          StatRow("Missing mobile numbers", "${r.missingPhones}")
          StatRow("Duplicate mobile numbers", "${r.duplicatePhonesCount}")
          StatRow("Duplicate email addresses", "${r.duplicateEmailsCount}")
          StatRow("UPSC rank entries", "${r.rankEntriesCount}")
          StatRow("Possible conflicts with directory", "${r.possibleConflictsCount}")
        }
      }

      if (r.errors.isNotEmpty()) {
        IssueGroupCard(
          title = "Errors preventing import",
          icon = Icons.Outlined.ErrorOutline,
          items = r.errors,
          isError = true,
        )
      }
      if (r.warnings.isNotEmpty()) {
        IssueGroupCard(
          title = "Warnings requiring review",
          icon = Icons.Outlined.WarningAmber,
          items = r.warnings,
          isError = false,
        )
      }
      if (r.observations.isNotEmpty()) {
        IssueGroupCard(
          title = "Observations",
          icon = Icons.Outlined.Info,
          items = r.observations,
          isError = false,
        )
      }

      if (r.canContinueToImport) {
        if (optionalState.rosterImportEnabled) {
          Button(onClick = onContinueToImport, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Continue to Roster Import")
          }
        } else {
          Text(
            text = "Validation passed. Enable Roster Import in Settings → Optional Features → Roster Import to import this file.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
        Text("Close")
      }
    }
  }
}

@Composable
private fun StatRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
  }
}

@Composable
private fun IssueGroupCard(
  title: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  items: List<String>,
  isError: Boolean,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(
      containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
      } else {
        MaterialTheme.colorScheme.surfaceContainerLow
      },
    ),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
      }
      items.forEach { msg ->
        Text("• $msg", style = MaterialTheme.typography.bodySmall)
      }
    }
  }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? =
  runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
      if (c.moveToFirst()) c.getString(0) else null
    }
  }.getOrNull()

private fun listPhotosInDocumentTree(
  context: android.content.Context,
  treeUri: Uri,
): List<CsvPhotoSource> {
  val docId = DocumentsContract.getTreeDocumentId(treeUri)
  val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
  val sources = mutableListOf<CsvPhotoSource>()
  context.contentResolver.query(
    childrenUri,
    arrayOf(
      DocumentsContract.Document.COLUMN_DOCUMENT_ID,
      DocumentsContract.Document.COLUMN_DISPLAY_NAME,
      DocumentsContract.Document.COLUMN_MIME_TYPE,
    ),
    null,
    null,
    null,
  )?.use { cursor ->
    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
    while (cursor.moveToNext()) {
      val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
      if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
      val childId = if (idCol >= 0) cursor.getString(idCol) else continue
      val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else continue
      if (name.isBlank()) continue
      val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
      sources += CsvPhotoSource(
        fileName = name,
        readBytes = {
          context.contentResolver.openInputStream(fileUri)?.use { it.readBytes() }
        },
      )
    }
  }
  return sources
}
