package com.nexus.prm.ui.export

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.export.AndroidContactsExporter
import com.nexus.prm.data.export.AndroidContactsGateway
import com.nexus.prm.data.export.AndroidExportEngine
import com.nexus.prm.data.export.AndroidExportHistoryStore
import com.nexus.prm.data.export.ExportHistoryOperation
import com.nexus.prm.data.export.UndoEligibilityPlan
import com.nexus.prm.data.export.UndoExecutionSummary
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportHistoryScreen(
  gateway: AndroidContactsGateway,
  exporter: AndroidContactsExporter,
  historyStore: AndroidExportHistoryStore,
  onBack: () -> Unit,
) {
  val scope = rememberCoroutineScope()
  val historyState by historyStore.state.collectAsStateWithLifecycle()
  val operations = historyState.operations

  var pendingUndoOp by remember { mutableStateOf<ExportHistoryOperation?>(null) }
  var pendingUndoPlan by remember { mutableStateOf<UndoEligibilityPlan?>(null) }
  var undoResult by remember { mutableStateOf<UndoExecutionSummary?>(null) }
  var showClearConfirm by remember { mutableStateOf(false) }

  val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Export History") },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          if (operations.isNotEmpty()) {
            IconButton(onClick = { showClearConfirm = true }) {
              Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear history")
            }
          }
        },
      )
    },
  ) { innerPadding ->
    if (operations.isEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(24.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            Icons.Outlined.History,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text("No exports recorded yet", style = MaterialTheme.typography.titleMedium)
          Text(
            "When you export contacts to Android Contacts, a lightweight local summary appears here so you can review or safely undo newly created contacts within 7 days.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      LazyColumn(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        items(operations, key = { it.operationId }) { op ->
          val now = System.currentTimeMillis()
          val withinWindow = (now - op.timestampEpochMs) <= AndroidExportEngine.UNDO_WINDOW_MS
          val canAttemptUndo = op.createdCount > 0 && op.undoneAtEpochMs == null && withinWindow

          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = dateFormat.format(Date(op.timestampEpochMs)),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = op.destinationLabel,
                style = MaterialTheme.typography.bodyMedium,
              )
              op.groupName?.let { g ->
                Text(
                  text = "Group: $g",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text("Created: ${op.createdCount}", style = MaterialTheme.typography.bodySmall)
                Text("Updated: ${op.updatedCount}", style = MaterialTheme.typography.bodySmall)
                Text("Skipped: ${op.skippedCount}", style = MaterialTheme.typography.bodySmall)
                if (op.failedCount > 0) {
                  Text(
                    "Failed: ${op.failedCount}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                  )
                }
              }
              if (op.cancelled) {
                Text(
                  "Cancelled before completion",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.error,
                )
              }
              if (op.undoneAtEpochMs != null) {
                Text(
                  "Undone on ${dateFormat.format(Date(op.undoneAtEpochMs))}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              } else if (canAttemptUndo) {
                OutlinedButton(
                  onClick = {
                    scope.launch {
                      val raws = withContext(Dispatchers.IO) { gateway.readAllRawContacts() }
                      pendingUndoOp = op
                      pendingUndoPlan = AndroidExportEngine.evaluateUndoEligibility(op, raws)
                    }
                  },
                  modifier = Modifier.padding(top = 6.dp),
                ) {
                  Icon(Icons.Outlined.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Undo eligible new contacts")
                }
              }
            }
          }
        }
      }
    }
  }

  val activeOp = pendingUndoOp
  val activePlan = pendingUndoPlan
  if (activeOp != null && activePlan != null) {
    AlertDialog(
      onDismissRequest = {
        pendingUndoOp = null
        pendingUndoPlan = null
      },
      title = { Text("Undo Export") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          if (activePlan.isExpired) {
            Text("The 7-day undo window for this export has expired.")
          } else if (activePlan.eligibleRecords.isEmpty()) {
            Text("No unmodified newly created contacts are eligible for safe removal.")
          } else {
            Text("Remove ${activePlan.eligibleRecords.size} unchanged contacts created by this export?")
            if (activePlan.modifiedOrPreservedCount > 0) {
              Text(
                "${activePlan.modifiedOrPreservedCount} contacts have been modified or linked and will be preserved.",
                style = MaterialTheme.typography.bodySmall,
              )
            }
            if (activePlan.updatedNotRevertedCount > 0) {
              Text(
                "Existing contacts updated during export (${activePlan.updatedNotRevertedCount}) will not be reverted.",
                style = MaterialTheme.typography.bodySmall,
              )
            }
            if (activeOp.isSyncableAccount) {
              Text(
                "Warning: Removing contacts from a synchronised account may propagate to other devices.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            }
          }
        }
      },
      confirmButton = {
        if (!activePlan.isExpired && activePlan.eligibleRecords.isNotEmpty()) {
          Button(
            onClick = {
              val opToUndo = activeOp
              pendingUndoOp = null
              pendingUndoPlan = null
              scope.launch {
                undoResult = exporter.executeSafeUndo(opToUndo)
              }
            },
          ) {
            Text("Remove ${activePlan.eligibleRecords.size}")
          }
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            pendingUndoOp = null
            pendingUndoPlan = null
          },
        ) {
          Text("Cancel")
        }
      },
    )
  }

  val summary = undoResult
  if (summary != null) {
    AlertDialog(
      onDismissRequest = { undoResult = null },
      title = { Text("Undo summary") },
      text = {
        Text(
          "Removed: ${summary.removedCount}\nPreserved: ${summary.preservedCount}\nFailed: ${summary.failedCount}",
        )
      },
      confirmButton = {
        Button(onClick = { undoResult = null }) { Text("OK") }
      },
    )
  }

  if (showClearConfirm) {
    AlertDialog(
      onDismissRequest = { showClearConfirm = false },
      title = { Text("Clear export history?") },
      text = {
        Text("This removes NexusOS's local export history log. It will NOT delete or modify any contacts in Android Contacts.")
      },
      confirmButton = {
        Button(
          onClick = {
            historyStore.clearHistory()
            showClearConfirm = false
          },
        ) {
          Text("Clear history")
        }
      },
      dismissButton = {
        TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
      },
    )
  }
}
