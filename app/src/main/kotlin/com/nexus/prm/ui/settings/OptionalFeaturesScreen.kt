package com.nexus.prm.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.OptionalFeature
import com.nexus.prm.data.OptionalFeatureStore

@Composable
internal fun OptionalFeaturesScreen(
  optionalFeatureStore: OptionalFeatureStore,
  onBack: () -> Unit,
  onOpenRosterImportSettings: () -> Unit,
  onOpenCsvCreator: () -> Unit,
  onOpenBulkExportConfig: () -> Unit,
  onOpenAdvancedData: () -> Unit,
  onOpenDiagnostics: () -> Unit,
) {
  val state by optionalFeatureStore.state.collectAsStateWithLifecycle()
  var showDisableAllConfirm by remember { mutableStateOf(false) }

  SettingsPage(title = "Optional Features", onBack = onBack) {
    // Compact top summary + Disable all
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "${state.enabledCount} of ${state.totalCount} enabled",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = "Enable additional tools and advanced capabilities when you need them. Disabling never removes existing data.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (state.enabledCount > 0) {
        TextButton(onClick = { showDisableAllConfirm = true }) {
          Text("Disable all")
        }
      }
    }

    OptionalFeatureCard(
      icon = Icons.Outlined.FolderZip,
      feature = OptionalFeature.ROSTER_IMPORT,
      enabled = state.rosterImportEnabled,
      actionLabel = "Configure & guide",
      onToggle = { optionalFeatureStore.setFeatureEnabled(OptionalFeature.ROSTER_IMPORT, it) },
      onOpen = onOpenRosterImportSettings,
    )

    OptionalFeatureCard(
      icon = Icons.Outlined.TableChart,
      feature = OptionalFeature.CSV_DIRECTORY_CREATOR,
      enabled = state.csvDirectoryCreatorEnabled,
      actionLabel = if (state.csvDirectoryCreatorEnabled) "Open creator" else "Details",
      onToggle = { optionalFeatureStore.setFeatureEnabled(OptionalFeature.CSV_DIRECTORY_CREATOR, it) },
      onOpen = onOpenCsvCreator,
    )

    OptionalFeatureCard(
      icon = Icons.Outlined.Contacts,
      feature = OptionalFeature.ANDROID_CONTACTS_BULK_EXPORT,
      enabled = state.androidContactsBulkExportEnabled,
      actionLabel = "Configure & history",
      onToggle = { optionalFeatureStore.setFeatureEnabled(OptionalFeature.ANDROID_CONTACTS_BULK_EXPORT, it) },
      onOpen = onOpenBulkExportConfig,
    )

    OptionalFeatureCard(
      icon = Icons.Outlined.Storage,
      feature = OptionalFeature.ADVANCED_DATA_MANAGEMENT,
      enabled = state.advancedDataManagementEnabled,
      actionLabel = if (state.advancedDataManagementEnabled) "Open tools" else "Details",
      onToggle = { optionalFeatureStore.setFeatureEnabled(OptionalFeature.ADVANCED_DATA_MANAGEMENT, it) },
      onOpen = onOpenAdvancedData,
    )

    OptionalFeatureCard(
      icon = Icons.Outlined.BugReport,
      feature = OptionalFeature.DEVELOPER_DIAGNOSTICS,
      enabled = state.developerDiagnosticsEnabled,
      actionLabel = if (state.developerDiagnosticsEnabled) "Open diagnostics" else "Details",
      onToggle = { optionalFeatureStore.setFeatureEnabled(OptionalFeature.DEVELOPER_DIAGNOSTICS, it) },
      onOpen = onOpenDiagnostics,
    )
  }

  if (showDisableAllConfirm) {
    AlertDialog(
      onDismissRequest = { showDisableAllConfirm = false },
      title = { Text("Disable all optional features?") },
      text = {
        Text(
          "This hides all five optional tools from regular menus. Core features (contacts, search, Caller ID, backups, individual Android export) and all existing data remain completely intact.",
        )
      },
      confirmButton = {
        Button(
          onClick = {
            optionalFeatureStore.disableAll()
            showDisableAllConfirm = false
          },
        ) {
          Text("Disable all")
        }
      },
      dismissButton = {
        TextButton(onClick = { showDisableAllConfirm = false }) { Text("Cancel") }
      },
    )
  }
}

@Composable
private fun OptionalFeatureCard(
  icon: ImageVector,
  feature: OptionalFeature,
  enabled: Boolean,
  actionLabel: String,
  onToggle: (Boolean) -> Unit,
  onOpen: () -> Unit,
) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onOpen),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(feature.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          Text(
            text = if (enabled) "Enabled" else "Disabled",
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(checked = enabled, onCheckedChange = onToggle)
      }
      Text(
        text = feature.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onOpen) {
          Text(actionLabel)
        }
      }
    }
  }
}

@Composable
internal fun AndroidContactsBulkExportConfigScreen(
  optionalFeatureStore: OptionalFeatureStore,
  onBack: () -> Unit,
  onOpenBulkExport: () -> Unit,
  onOpenExportHistory: () -> Unit,
) {
  val state by optionalFeatureStore.state.collectAsStateWithLifecycle()
  val enabled = state.androidContactsBulkExportEnabled

  SettingsPage(title = "Android Contacts Bulk Export", onBack = onBack) {
    Card(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(16.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Enable Bulk Export", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
          Text(
            "Allows multi-select, filtered, and full-directory exports to Android Contacts. Individual 'Save to Android Contacts' always remains available.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
          checked = enabled,
          onCheckedChange = {
            optionalFeatureStore.setFeatureEnabled(OptionalFeature.ANDROID_CONTACTS_BULK_EXPORT, it)
          },
        )
      }
    }

    Button(
      onClick = onOpenBulkExport,
      enabled = enabled,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Icon(Icons.Outlined.Contacts, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text(if (enabled) "Export Directory to Android Contacts" else "Enable above to start bulk export")
    }

    // Export history & eligible undo remain accessible even when new bulk exports are disabled (Section 7)
    OutlinedButton(
      onClick = onOpenExportHistory,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text("View Export History & Safe Undo")
    }

    Text(
      text = "Disabling bulk export never deletes previously exported Android contacts or export history.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
