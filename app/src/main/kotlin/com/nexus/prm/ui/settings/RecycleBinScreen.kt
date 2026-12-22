package com.nexus.prm.ui.settings

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.DirectoryRepository
import com.nexus.prm.data.RecycleBinRetention
import com.nexus.prm.data.TrashedProfile
import com.nexus.prm.ui.components.ProfileAvatar
import com.nexus.prm.ui.theme.NexusFrostedStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecycleBinScreen(
  repository: DirectoryRepository,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val scope = rememberCoroutineScope()
  val trashedProfiles by repository.trashedProfiles.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  var pendingPermanentDelete by remember { mutableStateOf<TrashedProfile?>(null) }
  var showEmptyConfirm by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    repository.purgeExpiredRecycleBin()
  }

  val nowMs = System.currentTimeMillis()
  val sortedItems = remember(trashedProfiles) {
    trashedProfiles.sortedByDescending { it.deletedAtEpochMs }
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        colors = NexusFrostedStyle.topAppBarColors(),
        title = { Text("Recycle Bin", fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          if (sortedItems.isNotEmpty()) {
            TextButton(onClick = { showEmptyConfirm = true }) {
              Text("Empty bin", color = MaterialTheme.colorScheme.error)
            }
          }
        },
      )
    },
  ) { innerPadding ->
    if (sortedItems.isEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(32.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.DeleteOutline,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "Recycle Bin is empty",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Deleted contacts are kept here for 1 year (${RecycleBinRetention.RETENTION_DAYS} days) so you can restore them anytime.",
            style = MaterialTheme.typography.bodyMedium,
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
        item(key = "timeline_banner") {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Outlined.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = "1-Year Recovery Timeline",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = "Items stay in the Recycle Bin for ${RecycleBinRetention.RETENTION_DAYS} days before automatic permanent deletion.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }

        items(sortedItems, key = { it.profile.id }) { item ->
          TrashedProfileCard(
            item = item,
            nowEpochMs = nowMs,
            loadPhotoBytes = repository::loadPhotoBytes,
            onRestore = {
              scope.launch {
                val restored = repository.restoreProfile(item.profile.id)
                if (restored != null) {
                  snackbarHostState.showSnackbar("Restored ${restored.name}")
                }
              }
            },
            onDeletePermanently = { pendingPermanentDelete = item },
          )
        }
      }
    }
  }

  pendingPermanentDelete?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingPermanentDelete = null },
      title = { Text("Delete permanently?") },
      text = {
        Text("Permanently delete ${target.profile.name}? This cannot be undone.")
      },
      confirmButton = {
        TextButton(
          onClick = {
            pendingPermanentDelete = null
            scope.launch {
              repository.permanentlyDeleteTrashedProfile(target.profile.id)
              snackbarHostState.showSnackbar("Permanently deleted ${target.profile.name}")
            }
          },
        ) {
          Text("Delete forever", color = MaterialTheme.colorScheme.error)
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingPermanentDelete = null }) {
          Text("Cancel")
        }
      },
    )
  }

  if (showEmptyConfirm) {
    AlertDialog(
      onDismissRequest = { showEmptyConfirm = false },
      title = { Text("Empty Recycle Bin?") },
      text = {
        Text("Permanently delete all ${sortedItems.size} contacts in the Recycle Bin? This cannot be undone.")
      },
      confirmButton = {
        TextButton(
          onClick = {
            showEmptyConfirm = false
            scope.launch {
              val removed = repository.emptyRecycleBin()
              snackbarHostState.showSnackbar("Permanently deleted $removed contact(s)")
            }
          },
        ) {
          Text("Empty bin", color = MaterialTheme.colorScheme.error)
        }
      },
      dismissButton = {
        TextButton(onClick = { showEmptyConfirm = false }) {
          Text("Cancel")
        }
      },
    )
  }
}

@Composable
private fun TrashedProfileCard(
  item: TrashedProfile,
  nowEpochMs: Long,
  loadPhotoBytes: suspend (String) -> ByteArray?,
  onRestore: () -> Unit,
  onDeletePermanently: () -> Unit,
) {
  val profile = item.profile
  val dateFormat = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }
  val deletedDate = remember(item.deletedAtEpochMs) { dateFormat.format(Date(item.deletedAtEpochMs)) }
  val expiresDate = remember(item.expiresAtEpochMs) { dateFormat.format(Date(item.expiresAtEpochMs)) }
  val daysLeft = remember(item.expiresAtEpochMs, nowEpochMs) { item.remainingDays(nowEpochMs) }
  val fraction = remember(item.deletedAtEpochMs, item.expiresAtEpochMs, nowEpochMs) {
    item.remainingFraction(nowEpochMs)
  }
  val subtitle = remember(profile) {
    listOfNotNull(
      profile.designation.takeIf { it.isNotBlank() },
      profile.organisation.takeIf { it.isNotBlank() },
      profile.primaryPhone().takeIf { it.isNotBlank() },
    ).joinToString(" · ")
  }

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
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        ProfileAvatar(
          name = profile.name,
          photoFileName = profile.photoFileName,
          loadPhotoBytes = loadPhotoBytes,
          size = 46.dp,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = profile.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (subtitle.isNotBlank()) {
            Text(
              text = subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Text(
            text = "Deleted $deletedDate",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = when (daysLeft) {
              0 -> "Expires today"
              1 -> "1 day left"
              else -> "$daysLeft days left"
            },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = if (daysLeft <= 14) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
          )
          Text(
            text = "Auto-deletes $expiresDate",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        LinearProgressIndicator(
          progress = { fraction },
          modifier = Modifier.fillMaxWidth(),
          color = if (daysLeft <= 14) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
          trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        FilledTonalButton(
          onClick = onRestore,
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = Icons.Outlined.RestoreFromTrash,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(6.dp))
          Text("Restore")
        }
        OutlinedButton(
          onClick = onDeletePermanently,
          modifier = Modifier.weight(1f),
          colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
          Icon(
            imageVector = Icons.Outlined.DeleteForever,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(6.dp))
          Text("Delete")
        }
      }
    }
  }
}
