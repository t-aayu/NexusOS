package com.nexus.prm.ui.people

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.ContactGroup
import com.nexus.prm.data.ContactShareHelper
import com.nexus.prm.data.DirectorySearch
import com.nexus.prm.data.PersonProfile
import com.nexus.prm.ui.components.ProfileAvatar
import com.nexus.prm.ui.imports.ImportSourceSheet
import com.nexus.prm.ui.theme.NexusFrostedStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(
  viewModel: PeopleViewModel,
  onAddClick: (() -> Unit)? = null,
  onPersonClick: (String) -> Unit,
  onEditClick: (String) -> Unit,
  onSettingsClick: (() -> Unit)? = null,
  onAutoImportClick: (() -> Unit)? = null,
  onImportContactsClick: (() -> Unit)? = null,
  onImportCsvClick: (() -> Unit)? = null,
  onImportVCardClick: (() -> Unit)? = null,
  showRosterImport: Boolean = false,
  onImportRosterClick: (() -> Unit)? = null,
  bulkExportEnabled: Boolean = false,
  onExportToAndroidContacts: ((List<String>) -> Unit)? = null,
  modifier: Modifier = Modifier,
  listState: LazyListState = rememberLazyListState(),
  group: ContactGroup? = null,
  onBack: (() -> Unit)? = null,
  onManageMembers: (() -> Unit)? = null,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var showFilters by rememberSaveable { mutableStateOf(false) }
  var showImportSources by rememberSaveable { mutableStateOf(false) }
  var pendingDeleteProfile by remember { mutableStateOf<PersonProfile?>(null) }
  var selectionMode by remember { mutableStateOf(false) }
  var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

  val filterCount = listOf(
    uiState.filter.favouritesOnly,
    uiState.filter.recentlyAddedOnly,
    uiState.filter.selectedCategoryLabel != null,
    uiState.filter.selectedTrainingGroup != null,
    uiState.filter.selectedReusableGroupId != null,
  ).count { it }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      if (selectionMode) {
        TopAppBar(
          colors = NexusFrostedStyle.topAppBarColors(),
          title = {
            Text(
              "${selectedIds.size} selected",
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          },
          navigationIcon = {
            IconButton(
              onClick = {
                selectionMode = false
                selectedIds = emptySet()
              },
            ) {
              Icon(Icons.Filled.Close, contentDescription = "Exit selection")
            }
          },
          actions = {
            TextButton(
              onClick = {
                selectedIds = uiState.visibleProfiles.map { it.id }.toSet()
              },
            ) { Text("All") }
            TextButton(
              onClick = { selectedIds = emptySet() },
              enabled = selectedIds.isNotEmpty(),
            ) { Text("Clear") }
            TextButton(
              onClick = {
                val ids = selectedIds.toList()
                selectionMode = false
                selectedIds = emptySet()
                onExportToAndroidContacts?.invoke(ids)
              },
              enabled = selectedIds.isNotEmpty() && onExportToAndroidContacts != null,
            ) { Text("Export") }
          },
        )
      } else {
        TopAppBar(
          colors = NexusFrostedStyle.topAppBarColors(),
          title = {
            Column {
              Text(group?.name ?: "People", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
              if (uiState.totalCount > 0) {
                Text(
                  text = "${uiState.visibleProfiles.size} of ${uiState.totalCount}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          },
          navigationIcon = {
            onBack?.let { back ->
              IconButton(onClick = back) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
              }
            }
          },
          actions = {
            if (onAutoImportClick != null) {
              TextButton(onClick = onAutoImportClick) { Text("Auto Import") }
            }
            if (onImportContactsClick != null) {
              TextButton(onClick = { showImportSources = true }) { Text("Import") }
            }
            if (onSettingsClick != null) {
              IconButton(onClick = onSettingsClick) {
                Icon(
                  imageVector = Icons.Outlined.Settings,
                  contentDescription = "Settings",
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          },
        )
      }
    },
    floatingActionButton = {
      if (onAddClick != null) ExtendedFloatingActionButton(
        modifier = Modifier.semantics { contentDescription = "Add person" },
        onClick = onAddClick,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
        text = { Text("Add person", fontWeight = FontWeight.SemiBold) },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 6.dp)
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
          Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
          ) {
            if (uiState.filter.query.isEmpty()) {
              Text(
                text = if (group == null) "Search people" else "Search members",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            BasicTextField(
              value = uiState.filter.query,
              onValueChange = viewModel::onQueryChange,
              singleLine = true,
              textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface,
              ),
              cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
              modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = if (group == null) "Search people" else "Search members"
              },
            )
          }
          if (uiState.filter.query.isNotEmpty()) {
            IconButton(
              onClick = { viewModel.onQueryChange("") },
            ) {
              Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Clear search",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (onManageMembers != null) {
          TextButton(onClick = onManageMembers) { Text("Manage members") }
        } else {
          FilterChip(
            selected = filterCount > 0,
            onClick = { showFilters = true },
            label = { Text(if (filterCount == 0) "Filters" else "Filters ($filterCount)") },
          )
          uiState.filter.temporaryProfileIds?.let { tempIds ->
            FilterChip(
              selected = true,
              onClick = { viewModel.clearTemporaryProfileIdsFilter() },
              label = { Text("Imported (${tempIds.size})") },
              trailingIcon = {
                Icon(Icons.Filled.Close, contentDescription = "Clear imported filter", modifier = Modifier.size(16.dp))
              },
            )
          }
        }
      }

      if (uiState.visibleProfiles.isEmpty()) {
        EmptyPeopleState(
          hasAnyProfiles = uiState.totalCount > 0,
          onAddClick = onAddClick,
          onClearFilters = viewModel::clearFilters,
        )
      } else {
        val groupNamesByProfileId = remember(uiState.reusableGroups) {
          buildMap<String, MutableList<String>> {
            for (group in uiState.reusableGroups) {
              for (memberId in group.memberIds) {
                getOrPut(memberId) { mutableListOf() }.add(group.name)
              }
            }
          }
        }
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          state = listState,
          contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (group == null) 88.dp else 16.dp),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          items(uiState.visibleProfiles, key = { it.id }) { profile ->
            val context = LocalContext.current
            val matchReason = remember(profile, uiState.filter.query, groupNamesByProfileId) {
              DirectorySearch.explainMatch(
                profile = profile,
                query = uiState.filter.query,
                groupNames = groupNamesByProfileId[profile.id].orEmpty(),
              )
            }
            PersonListCard(
              profile = profile,
              matchReason = matchReason,
              loadPhotoBytes = viewModel::loadPhotoBytes,
              selectionMode = selectionMode,
              isSelected = profile.id in selectedIds,
              onToggleSelect = {
                selectedIds = if (profile.id in selectedIds) selectedIds - profile.id else selectedIds + profile.id
              },
              onStartSelection = if (bulkExportEnabled) {
                {
                  selectionMode = true
                  selectedIds = selectedIds + profile.id
                }
              } else null,
              onExportSingle = if (onExportToAndroidContacts != null) {
                { onExportToAndroidContacts(listOf(profile.id)) }
              } else null,
              onClick = {
                if (selectionMode) {
                  selectedIds = if (profile.id in selectedIds) selectedIds - profile.id else selectedIds + profile.id
                } else {
                  onPersonClick(profile.id)
                }
              },
              onEdit = { onEditClick(profile.id) },
              onShareContact = { ContactShareHelper.shareContact(context, profile) },
              onDelete = { pendingDeleteProfile = profile },
              onToggleFavourite = { viewModel.toggleFavourite(profile.id) },
            )
          }
        }
      }
    }
  }

  if (showImportSources && onImportContactsClick != null && onImportCsvClick != null && onImportVCardClick != null) {
    ImportSourceSheet(
      onDismiss = { showImportSources = false },
      onContacts = {
        showImportSources = false
        onImportContactsClick()
      },
      onCsv = {
        showImportSources = false
        onImportCsvClick()
      },
      onVCard = {
        showImportSources = false
        onImportVCardClick()
      },
      showRosterImport = showRosterImport,
      onRoster = {
        showImportSources = false
        onImportRosterClick?.invoke()
      },
    )
  }

  if (showFilters) {
    ModalBottomSheet(onDismissRequest = { showFilters = false }) {
      Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        Text(
          "Filter people",
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
          style = MaterialTheme.typography.titleLarge,
        )
        DirectoryFilterOptions(
          filter = uiState.filter,
          availableCategories = uiState.availableCategories,
          trainingGroups = uiState.trainingGroups,
          reusableGroups = uiState.reusableGroups,
          onToggleFavourites = viewModel::onToggleFavouritesOnly,
          onToggleRecent = viewModel::onToggleRecentlyAdded,
          onSelectCategory = viewModel::onCategorySelected,
          onSelectGroup = viewModel::onTrainingGroupSelected,
          onSelectReusableGroup = viewModel::onReusableGroupSelected,
        )
        Row(
          modifier = Modifier.fillMaxWidth().padding(16.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TextButton(onClick = viewModel::clearDirectoryFilters, enabled = filterCount > 0) {
            Text("Reset filters")
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (bulkExportEnabled && onExportToAndroidContacts != null && uiState.visibleProfiles.isNotEmpty()) {
              OutlinedButton(
                onClick = {
                  val ids = uiState.visibleProfiles.map { it.id }
                  showFilters = false
                  onExportToAndroidContacts(ids)
                },
              ) {
                Text("Export (${uiState.visibleProfiles.size})")
              }
            }
            Button(onClick = { showFilters = false }) { Text("Done") }
          }
        }
      }
    }
  }

  pendingDeleteProfile?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingDeleteProfile = null },
      title = { Text("Move ${target.name} to Recycle Bin?") },
      text = { Text("${target.name} will be kept in the Recycle Bin for 1 year before permanent deletion.") },
      confirmButton = {
        Button(
          onClick = {
            pendingDeleteProfile = null
            viewModel.deleteProfile(target.id)
          },
        ) { Text("Move to Bin") }
      },
      dismissButton = {
        TextButton(onClick = { pendingDeleteProfile = null }) { Text("Cancel") }
      },
    )
  }
}

@Composable
private fun DirectoryFilterOptions(
  filter: PeopleFilterState,
  availableCategories: List<String>,
  trainingGroups: List<String>,
  reusableGroups: List<ContactGroup>,
  onToggleFavourites: () -> Unit,
  onToggleRecent: () -> Unit,
  onSelectCategory: (String?) -> Unit,
  onSelectGroup: (String?) -> Unit,
  onSelectReusableGroup: (String?) -> Unit,
) {
  var categoryMenuExpanded by remember { mutableStateOf(false) }
  var groupMenuExpanded by remember { mutableStateOf(false) }
  var reusableGroupMenuExpanded by remember { mutableStateOf(false) }
  val chipColors = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    labelColor = MaterialTheme.colorScheme.onSurface,
    iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
    selectedLeadingIconColor = MaterialTheme.colorScheme.primary,
    selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
  )

  FlowRow(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    FilterChip(
      selected = filter.favouritesOnly,
      onClick = onToggleFavourites,
      colors = chipColors,
      label = { Text("Favourites") },
      leadingIcon = {
        Icon(
          imageVector = if (filter.favouritesOnly) Icons.Filled.Star else Icons.Outlined.StarOutline,
          contentDescription = null,
        )
      },
    )

    FilterChip(
      selected = filter.recentlyAddedOnly,
      onClick = onToggleRecent,
      colors = chipColors,
      label = { Text("Recently added") },
      leadingIcon = {
        Icon(
          imageVector = Icons.Filled.Schedule,
          contentDescription = null,
        )
      },
    )

    Box {
      FilterChip(
        selected = filter.selectedCategoryLabel != null,
        onClick = { categoryMenuExpanded = true },
        colors = chipColors,
        label = { Text(filter.selectedCategoryLabel ?: "Category") },
        leadingIcon = if (filter.selectedCategoryLabel != null) {
          { Icon(Icons.Filled.Check, contentDescription = null) }
        } else null,
        trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
      )
      DropdownMenu(
        expanded = categoryMenuExpanded,
        onDismissRequest = { categoryMenuExpanded = false },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ) {
        DropdownMenuItem(
          text = { Text("All categories") },
          onClick = {
            onSelectCategory(null)
            categoryMenuExpanded = false
          },
        )
        availableCategories.forEach { categoryLabel ->
          DropdownMenuItem(
            text = { Text(categoryLabel) },
            trailingIcon = if (filter.selectedCategoryLabel.equals(categoryLabel, ignoreCase = true)) {
              { Icon(Icons.Filled.Check, contentDescription = null) }
            } else null,
            onClick = {
              onSelectCategory(categoryLabel)
              categoryMenuExpanded = false
            },
          )
        }
      }
    }

    Box {
      FilterChip(
        selected = filter.selectedTrainingGroup != null,
        onClick = { groupMenuExpanded = true },
        enabled = trainingGroups.isNotEmpty() || filter.selectedTrainingGroup != null,
        colors = chipColors,
        label = { Text(filter.selectedTrainingGroup ?: "Training group") },
        leadingIcon = if (filter.selectedTrainingGroup != null) {
          { Icon(Icons.Filled.Check, contentDescription = null) }
        } else null,
        trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
      )
      DropdownMenu(
        expanded = groupMenuExpanded,
        onDismissRequest = { groupMenuExpanded = false },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ) {
        DropdownMenuItem(
          text = { Text("All groups") },
          onClick = {
            onSelectGroup(null)
            groupMenuExpanded = false
          },
        )
        trainingGroups.forEach { group ->
          DropdownMenuItem(
            text = { Text(group) },
            trailingIcon = if (filter.selectedTrainingGroup?.equals(group, ignoreCase = true) == true) {
              { Icon(Icons.Filled.Check, contentDescription = null) }
            } else null,
            onClick = {
              onSelectGroup(group)
              groupMenuExpanded = false
            },
          )
        }
      }
    }

    if (reusableGroups.isNotEmpty() || filter.selectedReusableGroupId != null) {
      val activeReusableGroup = reusableGroups.firstOrNull { it.id == filter.selectedReusableGroupId }
      Box {
        FilterChip(
          selected = activeReusableGroup != null,
          onClick = { reusableGroupMenuExpanded = true },
          colors = chipColors,
          label = { Text(activeReusableGroup?.name ?: "Group") },
          leadingIcon = if (activeReusableGroup != null) {
            { Icon(Icons.Filled.Check, contentDescription = null) }
          } else null,
          trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
        )
        DropdownMenu(
          expanded = reusableGroupMenuExpanded,
          onDismissRequest = { reusableGroupMenuExpanded = false },
          containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          DropdownMenuItem(
            text = { Text("All groups") },
            onClick = {
              onSelectReusableGroup(null)
              reusableGroupMenuExpanded = false
            },
          )
          reusableGroups.forEach { group ->
            DropdownMenuItem(
              text = { Text(group.name) },
              trailingIcon = if (filter.selectedReusableGroupId == group.id) {
                { Icon(Icons.Filled.Check, contentDescription = null) }
              } else null,
              onClick = {
                onSelectReusableGroup(group.id)
                reusableGroupMenuExpanded = false
              },
            )
          }
        }
      }
    }
  }
}

internal fun personCardSubtitle(profile: PersonProfile): String {
  val primary = listOf(
    profile.service,
    profile.serviceBatch,
    profile.cadre,
  ).mapNotNull { it.trim().takeIf(String::isNotEmpty) }

  val fallback = listOf(
    profile.designation,
    profile.organisation,
  ).mapNotNull { it.trim().takeIf(String::isNotEmpty) }

  return (primary + fallback).take(3).joinToString(" \u00B7 ")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PersonListCard(
  profile: PersonProfile,
  matchReason: String?,
  loadPhotoBytes: suspend (String) -> ByteArray?,
  selectionMode: Boolean = false,
  isSelected: Boolean = false,
  onToggleSelect: () -> Unit = {},
  onStartSelection: (() -> Unit)? = null,
  onExportSingle: (() -> Unit)? = null,
  onClick: () -> Unit,
  onEdit: () -> Unit,
  onShareContact: () -> Unit,
  onDelete: () -> Unit,
  onToggleFavourite: () -> Unit,
) {
  var menuExpanded by remember { mutableStateOf(false) }

  Box(modifier = Modifier.fillMaxWidth()) {
    Card(
      modifier = Modifier
        .fillMaxWidth()
        .combinedClickable(
          onClick = onClick,
          onLongClickLabel = "More person actions",
          onLongClick = {
            if (selectionMode) onToggleSelect() else menuExpanded = true
          },
        ),
      shape = RoundedCornerShape(12.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (selectionMode) {
          Checkbox(
            checked = isSelected,
            onCheckedChange = { onToggleSelect() },
          )
          Spacer(modifier = Modifier.width(4.dp))
        }
        ProfileAvatar(
          name = profile.name,
          photoFileName = profile.photoFileName,
          loadPhotoBytes = loadPhotoBytes,
          size = 40.dp,
          enableFullPhotoOnLongPress = !selectionMode,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = profile.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          val currentPosting = profile.currentPosting()
          val primaryMeta = listOf(
            currentPosting?.designation.orEmpty().ifBlank { profile.designation },
            currentPosting?.organisation.orEmpty().ifBlank { profile.organisation },
          ).map(String::trim).filter(String::isNotEmpty).joinToString(" \u00B7 ")
            .ifBlank { personCardSubtitle(profile) }
          if (primaryMeta.isNotBlank()) {
            Text(
              text = primaryMeta,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          if (!matchReason.isNullOrBlank()) {
            Text(
              text = matchReason,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Medium,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        IconButton(onClick = onToggleFavourite) {
          Icon(
            imageVector = if (profile.isFavourite) Icons.Filled.Star else Icons.Outlined.StarOutline,
            contentDescription = if (profile.isFavourite) "Remove from favourites" else "Add to favourites",
            tint = if (profile.isFavourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
    DropdownMenu(
      expanded = menuExpanded,
      onDismissRequest = { menuExpanded = false },
      containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
      DropdownMenuItem(
        text = { Text("Edit") },
        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
        onClick = {
          menuExpanded = false
          onEdit()
        },
      )
      DropdownMenuItem(
        text = { Text("Share contact") },
        leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
        onClick = {
          menuExpanded = false
          onShareContact()
        },
      )
      if (onExportSingle != null) {
        DropdownMenuItem(
          text = { Text("Save to Android Contacts") },
          leadingIcon = { Icon(Icons.Outlined.Contacts, contentDescription = null) },
          onClick = {
            menuExpanded = false
            onExportSingle()
          },
        )
        if (onStartSelection != null) {
          DropdownMenuItem(
            text = { Text("Select multiple") },
            leadingIcon = { Icon(Icons.Outlined.CheckBox, contentDescription = null) },
            onClick = {
              menuExpanded = false
              onStartSelection()
            },
          )
        }
      }
      DropdownMenuItem(
        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
        leadingIcon = {
          Icon(
            Icons.Outlined.Delete,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
          )
        },
        onClick = {
          menuExpanded = false
          onDelete()
        },
      )
    }
  }
}

@Composable
private fun EmptyPeopleState(
  hasAnyProfiles: Boolean,
  onAddClick: (() -> Unit)?,
  onClearFilters: () -> Unit,
) {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .padding(32.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Text(
        text = when {
          hasAnyProfiles -> "No matching profiles"
          onAddClick == null -> "No members yet"
          else -> "Your directory is empty"
        },
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Medium,
      )
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = when {
          hasAnyProfiles -> "Try another search term or clear active filters."
          onAddClick == null -> "Use Manage members to add people to this group."
          else -> "Add someone to start your directory."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.height(16.dp))
      if (hasAnyProfiles) {
        OutlinedButton(onClick = onClearFilters) {
          Text("Clear filters")
        }
      } else if (onAddClick != null) {
        Button(onClick = onAddClick) {
          Icon(Icons.Filled.Add, contentDescription = null)
          Spacer(modifier = Modifier.width(8.dp))
          Text("Add person")
        }
      }
    }
  }
}
