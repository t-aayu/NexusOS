package com.nexus.prm.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NavigateBefore
import androidx.compose.material.icons.outlined.NavigateNext
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexus.prm.data.conflict.CollectionChoice
import com.nexus.prm.data.conflict.ConflictScalarField
import com.nexus.prm.data.conflict.ConflictSourceMode
import com.nexus.prm.data.conflict.ContactConflictResolutionEngine
import com.nexus.prm.data.conflict.FieldConflictDraft
import com.nexus.prm.data.conflict.PhotoChoice
import com.nexus.prm.data.conflict.ScalarChoice

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactConflictResolutionDialog(
  initialDraft: FieldConflictDraft,
  loadPhotoBytes: suspend (String) -> ByteArray?,
  conflictPositionLabel: String? = null,
  onPreviousConflict: (() -> Unit)? = null,
  onNextConflict: (() -> Unit)? = null,
  onApply: (FieldConflictDraft) -> Unit,
  onSkip: () -> Unit,
  onDismiss: () -> Unit,
) {
  var draft by remember(initialDraft.itemId) { mutableStateOf(initialDraft) }
  var showAllFields by remember(initialDraft.itemId) { mutableStateOf(false) }
  var enlargePhotoPair by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
  var confirmRemovalPending by remember { mutableStateOf(false) }
  var confirmNoPhotoPending by remember { mutableStateOf(false) }

  val mergedPreview = remember(draft) { draft.mergedPreview() }
  val fieldsToShow = remember(draft, showAllFields) {
    val ordered = ConflictScalarField.entries.filter { it in draft.supportedFields }
    if (showAllFields) {
      ordered.filter {
        draft.existing.scalarValue(it).isNotEmpty() || draft.incoming.scalarValue(it).isNotEmpty()
      }
    } else {
      ordered.filter { draft.hasAnyDifference(it) }
    }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Resolve conflict",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          conflictPositionLabel?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
          }
        }
        if (onPreviousConflict != null || onNextConflict != null) {
          Row {
            IconButton(onClick = { onPreviousConflict?.invoke() }, enabled = onPreviousConflict != null) {
              Icon(Icons.Outlined.NavigateBefore, contentDescription = "Previous conflict")
            }
            IconButton(onClick = { onNextConflict?.invoke() }, enabled = onNextConflict != null) {
              Icon(Icons.Outlined.NavigateNext, contentDescription = "Next conflict")
            }
          }
        }
      }
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 480.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // Source header + Show all fields toggle
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "${draft.mode.existingLabel} vs ${draft.mode.incomingLabel}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
          )
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text("All fields", style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.width(4.dp))
            Switch(checked = showAllFields, onCheckedChange = { showAllFields = it })
          }
        }

        // Quick preset buttons
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          OutlinedButton(
            onClick = {
              draft = ContactConflictResolutionEngine.createSafeDefaultDraft(
                itemId = draft.itemId,
                mode = draft.mode,
                existing = draft.existing,
                incoming = draft.incoming,
                supportedFields = draft.supportedFields,
                isAmbiguousIdentity = draft.isAmbiguousIdentity,
              )
            },
          ) { Text("Add missing only") }
          OutlinedButton(
            onClick = {
              draft = draft.copy(
                scalarChoices = draft.supportedFields.associateWith { ScalarChoice.KEEP_EXISTING },
                phones = draft.phones.map { it.copy(selected = it.fromExisting) },
                emails = draft.emails.map { it.copy(selected = it.fromExisting) },
                photoChoice = PhotoChoice.KEEP_EXISTING,
                tagsChoice = CollectionChoice.KEEP_EXISTING,
                groupsChoice = CollectionChoice.KEEP_EXISTING,
              )
            },
          ) { Text("Keep existing") }
        }

        // Photograph comparison (when either source has a photo)
        if (draft.existing.hasPhoto || draft.incoming.hasPhoto) {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            shape = RoundedCornerShape(14.dp),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("Photograph (tap to enlarge)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  modifier = Modifier.clickable(enabled = draft.existing.photoBytes != null) {
                    draft.existing.photoBytes?.let { enlargePhotoPair = draft.mode.existingPhotoLabel to it }
                  },
                ) {
                  ProfileAvatar(
                    name = draft.existing.name.ifBlank { "?" },
                    photoFileName = draft.existing.photoFileName,
                    loadPhotoBytes = loadPhotoBytes,
                    overridePhotoBytes = draft.existing.photoBytes,
                    size = 56.dp,
                  )
                  Text(draft.mode.existingPhotoLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  modifier = Modifier.clickable(enabled = draft.incoming.photoBytes != null) {
                    draft.incoming.photoBytes?.let { enlargePhotoPair = draft.mode.incomingPhotoLabel to it }
                  },
                ) {
                  ProfileAvatar(
                    name = draft.incoming.name.ifBlank { "?" },
                    photoFileName = draft.incoming.photoFileName,
                    loadPhotoBytes = loadPhotoBytes,
                    overridePhotoBytes = draft.incoming.photoBytes,
                    size = 56.dp,
                  )
                  Text(draft.mode.incomingPhotoLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
              }
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                  selected = draft.photoChoice == PhotoChoice.KEEP_EXISTING,
                  onClick = { draft = draft.copy(photoChoice = PhotoChoice.KEEP_EXISTING) },
                  label = { Text("Keep existing") },
                )
                if (draft.incoming.hasPhoto) {
                  FilterChip(
                    selected = draft.photoChoice == PhotoChoice.USE_INCOMING,
                    onClick = { draft = draft.copy(photoChoice = PhotoChoice.USE_INCOMING) },
                    label = { Text("Use incoming") },
                  )
                }
                FilterChip(
                  selected = draft.photoChoice == PhotoChoice.NO_PHOTO,
                  onClick = { confirmNoPhotoPending = true },
                  label = { Text("No photo") },
                )
              }
            }
          }
        }

        // Scalar field comparisons
        fieldsToShow.forEach { field ->
          val ex = draft.existing.scalarValue(field)
          val inc = draft.incoming.scalarValue(field)
          val choice = draft.scalarChoices[field] ?: ScalarChoice.KEEP_EXISTING
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            shape = RoundedCornerShape(14.dp),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(field.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
              if (ex.isNotEmpty()) Text("${draft.mode.existingLabel}: $ex", style = MaterialTheme.typography.bodySmall)
              if (inc.isNotEmpty()) Text("${draft.mode.incomingLabel}: $inc", style = MaterialTheme.typography.bodySmall)
              if (field == ConflictScalarField.NAME && !draft.incoming.formattedExportName.isNullOrBlank()) {
                Text("Formatted export name: ${draft.incoming.formattedExportName}", style = MaterialTheme.typography.bodySmall)
              }
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                  selected = choice == ScalarChoice.KEEP_EXISTING,
                  onClick = { draft = draft.copy(scalarChoices = draft.scalarChoices + (field to ScalarChoice.KEEP_EXISTING)) },
                  label = { Text("Existing") },
                )
                FilterChip(
                  selected = choice == ScalarChoice.USE_INCOMING,
                  onClick = { draft = draft.copy(scalarChoices = draft.scalarChoices + (field to ScalarChoice.USE_INCOMING)) },
                  label = { Text("Incoming") },
                )
                if (field == ConflictScalarField.NAME && draft.mode == ConflictSourceMode.EXPORT_TO_ANDROID && !draft.incoming.formattedExportName.isNullOrBlank()) {
                  FilterChip(
                    selected = choice == ScalarChoice.USE_FORMATTED_EXPORT,
                    onClick = { draft = draft.copy(scalarChoices = draft.scalarChoices + (field to ScalarChoice.USE_FORMATTED_EXPORT)) },
                    label = { Text("Formatted") },
                  )
                }
                if (field == ConflictScalarField.NAME) {
                  FilterChip(
                    selected = choice == ScalarChoice.CUSTOM,
                    onClick = { draft = draft.copy(scalarChoices = draft.scalarChoices + (field to ScalarChoice.CUSTOM)) },
                    label = { Text("Custom") },
                  )
                }
                if (field == ConflictScalarField.OTHER_DETAILS || field == ConflictScalarField.PERSONAL_NOTES) {
                  FilterChip(
                    selected = choice == ScalarChoice.COMBINE,
                    onClick = { draft = draft.copy(scalarChoices = draft.scalarChoices + (field to ScalarChoice.COMBINE)) },
                    label = { Text("Combine") },
                  )
                }
              }
              if (field == ConflictScalarField.NAME && choice == ScalarChoice.CUSTOM) {
                OutlinedTextField(
                  value = draft.customName,
                  onValueChange = { draft = draft.copy(customName = it) },
                  label = { Text("Custom name") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }
        }

        // Mobile numbers selection, primary picker, and label editing
        if (draft.phones.isNotEmpty()) {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            shape = RoundedCornerShape(14.dp),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("Mobile numbers (check to keep · radio for primary)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
              draft.phones.forEachIndexed { idx, entry ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                  Checkbox(
                    checked = entry.selected,
                    onCheckedChange = { checked ->
                      val updated = draft.phones.mapIndexed { i, p -> if (i == idx) p.copy(selected = checked) else p }
                      draft = draft.copy(phones = updated)
                    },
                  )
                  RadioButton(
                    selected = entry.isPrimary && entry.selected,
                    enabled = entry.selected,
                    onClick = {
                      val updated = draft.phones.mapIndexed { i, p -> p.copy(isPrimary = i == idx) }
                      draft = draft.copy(phones = updated)
                    },
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(entry.value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    val origin = when {
                      entry.fromExisting && entry.fromIncoming -> "Both"
                      entry.fromExisting -> "Existing"
                      else -> "Incoming"
                    }
                    Text("$origin · ${entry.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (entry.belongsToOtherProfile) {
                      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                        Text("Also saved on another contact", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                      }
                    }
                  }
                }
              }
            }
          }
        }

        // Email addresses selection
        if (draft.emails.isNotEmpty()) {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            shape = RoundedCornerShape(14.dp),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text("Email addresses", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
              draft.emails.forEachIndexed { idx, entry ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Checkbox(
                    checked = entry.selected,
                    onCheckedChange = { checked ->
                      val updated = draft.emails.mapIndexed { i, e -> if (i == idx) e.copy(selected = checked) else e }
                      draft = draft.copy(emails = updated)
                    },
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(entry.value, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(entry.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                }
              }
            }
          }
        }

        // Tags & Groups
        if (draft.existing.tags.isNotEmpty() || draft.incoming.tags.isNotEmpty()) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Tags:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            CollectionChoice.entries.forEach { ch ->
              FilterChip(
                selected = draft.tagsChoice == ch,
                onClick = { draft = draft.copy(tagsChoice = ch) },
                label = { Text(ch.label) },
              )
            }
          }
        }

        // Final merged contact preview
        HorizontalDivider()
        Surface(
          color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
          shape = RoundedCornerShape(14.dp),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Final merged preview", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Text("Name: ${mergedPreview.name}", style = MaterialTheme.typography.bodySmall)
            if (mergedPreview.phones.isNotEmpty()) {
              Text(
                "Phones: ${mergedPreview.phones.joinToString(", ") { if (it.isPrimary) "${it.value} (Primary)" else it.value }}",
                style = MaterialTheme.typography.bodySmall,
              )
            }
            if (mergedPreview.emails.isNotEmpty()) {
              Text("Emails: ${mergedPreview.emails.joinToString(", ") { it.value }}", style = MaterialTheme.typography.bodySmall)
            }
            val pro = listOf(mergedPreview.service, mergedPreview.serviceBatch, mergedPreview.cadre)
              .filter { it.isNotBlank() }.joinToString(" \u00B7 ")
            if (pro.isNotBlank()) Text("Service: $pro", style = MaterialTheme.typography.bodySmall)
            if (mergedPreview.upscRankLine.isNotBlank()) Text("Rank: ${mergedPreview.upscRankLine}", style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (draft.wouldRemoveExistingPhoneOrEmail()) {
            confirmRemovalPending = true
          } else {
            onApply(draft.copy(skipped = false))
          }
        },
      ) {
        Text("Apply selected")
      }
    },
    dismissButton = {
      Row {
        TextButton(onClick = onSkip) { Text("Skip") }
        TextButton(onClick = onDismiss) { Text("Cancel") }
      }
    },
  )

  if (confirmRemovalPending) {
    AlertDialog(
      onDismissRequest = { confirmRemovalPending = false },
      title = { Text("Remove existing number or email?") },
      text = { Text("You deselected one or more existing phone numbers or email addresses. Confirm removing them from the merged contact?") },
      confirmButton = {
        Button(onClick = {
          confirmRemovalPending = false
          onApply(draft.copy(skipped = false))
        }) { Text("Confirm") }
      },
      dismissButton = {
        TextButton(onClick = { confirmRemovalPending = false }) { Text("Cancel") }
      },
    )
  }

  if (confirmNoPhotoPending) {
    AlertDialog(
      onDismissRequest = { confirmNoPhotoPending = false },
      title = { Text("Remove contact photograph?") },
      text = { Text("Confirm proceeding with no photograph for this contact?") },
      confirmButton = {
        Button(onClick = {
          confirmNoPhotoPending = false
          draft = draft.copy(photoChoice = PhotoChoice.NO_PHOTO)
        }) { Text("Confirm") }
      },
      dismissButton = {
        TextButton(onClick = { confirmNoPhotoPending = false }) { Text("Cancel") }
      },
    )
  }

  enlargePhotoPair?.let { (label, bytes) ->
    val bmp = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
    AlertDialog(
      onDismissRequest = { enlargePhotoPair = null },
      title = { Text(label) },
      text = {
        if (bmp != null) {
          Image(
            bitmap = bmp,
            contentDescription = label,
            contentScale = ContentScale.Fit,
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 320.dp)
              .clip(RoundedCornerShape(14.dp)),
          )
        } else {
          Text("Unable to decode photograph preview.")
        }
      },
      confirmButton = {
        TextButton(onClick = { enlargePhotoPair = null }) { Text("Close") }
      },
    )
  }
}
