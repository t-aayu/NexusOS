package com.nexus.prm.ui.imports

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.nexus.prm.data.ContactImportClassification
import com.nexus.prm.data.DeviceContact
import com.nexus.prm.data.DirectoryRepository
import com.nexus.prm.data.DirectorySearch
import com.nexus.prm.data.DuplicateMatcher
import com.nexus.prm.data.LabeledContactValue
import com.nexus.prm.data.PersonProfile
import com.nexus.prm.data.PhotoUtils
import com.nexus.prm.ui.profile.ContactRowDraft
import com.nexus.prm.ui.profile.DraftPhotoStorage
import com.nexus.prm.ui.profile.PersonEditDraft
import com.nexus.prm.ui.profile.PersonFormFields
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ContactImportStep {
  SELECT,
  REVIEW,
}

private enum class ReviewResolutionKind {
  CREATE_NEW,
  UPDATE_EXISTING,
  SKIP,
  NEEDS_CHOICE,
}

private data class ContactImportReviewState(
  val contact: DeviceContact,
  val classification: ContactImportClassification,
  val resolutionKind: ReviewResolutionKind,
  val targetProfileId: String? = null,
  val draft: PersonEditDraft,
  val contactExpanded: Boolean = true,
  val contextExpanded: Boolean = false,
  val prefilledPhotoLoaded: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContactImportScreen(
  repository: DirectoryRepository,
  onBack: () -> Unit,
  onImported: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val existingProfiles by repository.profiles.collectAsStateWithLifecycle()
  val savedCustomCategories by repository.customCategories.collectAsStateWithLifecycle()
  val allCategoryOptions = remember(savedCustomCategories, existingProfiles) {
    DirectorySearch.allCategoryOptions(savedCustomCategories + existingProfiles.mapNotNull { it.customCategory })
  }
  val suggestedTags = remember(existingProfiles) { DirectorySearch.distinctTags(existingProfiles) }

  var hasPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
        PackageManager.PERMISSION_GRANTED,
    )
  }
  var isLoading by remember { mutableStateOf(false) }
  var contacts by remember { mutableStateOf<List<DeviceContact>>(emptyList()) }
  var query by remember { mutableStateOf("") }
  val selectedIds = remember { mutableStateMapOf<String, Boolean>() }

  var step by remember { mutableStateOf(ContactImportStep.SELECT) }
  var activeBatchIds by remember { mutableStateOf<List<String>>(emptyList()) }
  val reviewStates = remember { mutableStateMapOf<String, ContactImportReviewState>() }
  var activeReviewIndex by remember { mutableIntStateOf(0) }
  var isSaving by remember { mutableStateOf(false) }
  var saveFailed by remember { mutableStateOf(false) }
  var nameError by remember { mutableStateOf<String?>(null) }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasPermission = granted
  }

  LaunchedEffect(hasPermission) {
    if (hasPermission && contacts.isEmpty()) {
      isLoading = true
      contacts = withContext(Dispatchers.IO) {
        AndroidContactsReader.readContacts(context)
      }
      isLoading = false
    }
  }

  fun cleanupAllTempPhotos() {
    reviewStates.values.forEach { state ->
      DraftPhotoStorage.deleteTempPhoto(state.draft.pendingPhotoTempPath)
    }
  }

  fun cancelAndExit() {
    cleanupAllTempPhotos()
    onBack()
  }

  fun openReviewForSelected() {
    val selectedContacts = contacts.filter { selectedIds[it.contactId] == true }
    activeBatchIds = selectedContacts.map { it.contactId }
    selectedContacts.forEach { contact ->
      if (contact.contactId !in reviewStates) {
        reviewStates[contact.contactId] = createInitialReviewState(contact, existingProfiles)
      }
    }
    activeReviewIndex = 0
    nameError = null
    saveFailed = false
    step = ContactImportStep.REVIEW
  }

  fun removeFromBatch(contactId: String) {
    selectedIds[contactId] = false
    val remaining = activeBatchIds.filterNot { it == contactId }
    activeBatchIds = remaining
    if (remaining.isEmpty()) {
      step = ContactImportStep.SELECT
    } else {
      activeReviewIndex = activeReviewIndex.coerceIn(0, remaining.lastIndex)
    }
  }

  val eligibleContacts = remember(contacts, existingProfiles) {
    contacts.filter { contact ->
      AndroidContactImportRules.classify(contact, existingProfiles) !is ContactImportClassification.SkipAllMatched
    }
  }

  val filteredContacts = remember(eligibleContacts, query) {
    val q = query.trim()
    if (q.isEmpty()) eligibleContacts
    else eligibleContacts.filter {
      it.displayName.contains(q, ignoreCase = true) ||
        it.phones.any { p -> p.contains(q, ignoreCase = true) } ||
        it.emails.any { e -> e.contains(q, ignoreCase = true) } ||
        it.organisation.contains(q, ignoreCase = true)
    }
  }

  val selectedCount = selectedIds.values.count { it }

  BackHandler {
    if (isSaving) return@BackHandler
    if (step == ContactImportStep.REVIEW) {
      saveFailed = false
      nameError = null
      step = ContactImportStep.SELECT
    } else {
      cancelAndExit()
    }
  }

  val currentContactId = activeBatchIds.getOrNull(activeReviewIndex)
  val currentReview = currentContactId?.let { reviewStates[it] }

  // Prefill Android Contact photo into draft temp storage when reviewing a new contact.
  LaunchedEffect(step, currentContactId, currentReview?.prefilledPhotoLoaded) {
    if (step == ContactImportStep.REVIEW && currentReview != null && !currentReview.prefilledPhotoLoaded) {
      val shouldLoad = currentReview.resolutionKind == ReviewResolutionKind.CREATE_NEW &&
        currentReview.contact.photoUriString != null &&
        currentReview.draft.pendingPhotoTempPath == null &&
        !currentReview.draft.removePhoto
      val tempPath = if (shouldLoad) {
        withContext(Dispatchers.IO) {
          val bytes = AndroidContactsReader.loadPhotoBytes(context, currentReview.contact.photoUriString)
            ?: return@withContext null
          DraftPhotoStorage.writeTempPhoto(context.filesDir, currentReview.draft.sessionId, bytes)
        }
      } else {
        null
      }
      val latest = reviewStates[currentReview.contact.contactId] ?: return@LaunchedEffect
      reviewStates[currentReview.contact.contactId] = latest.copy(
        prefilledPhotoLoaded = true,
        draft = if (tempPath != null && latest.draft.pendingPhotoTempPath == null && !latest.draft.removePhoto) {
          latest.draft.copy(pendingPhotoTempPath = tempPath)
        } else {
          latest.draft
        },
      )
    }
  }

  var currentPendingPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
  LaunchedEffect(currentReview?.draft?.pendingPhotoTempPath) {
    currentPendingPhotoBytes = withContext(Dispatchers.IO) {
      DraftPhotoStorage.readTempPhoto(currentReview?.draft?.pendingPhotoTempPath)
    }
  }

  val photoPickerLauncher = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
    val targetId = activeBatchIds.getOrNull(activeReviewIndex) ?: return@rememberLauncherForActivityResult
    val targetState = reviewStates[targetId] ?: return@rememberLauncherForActivityResult
    if (uri != null) {
      scope.launch {
        val tempPath = withContext(Dispatchers.IO) {
          val bytes = PhotoUtils.copyAndCompressFromUri(context, uri) ?: return@withContext null
          DraftPhotoStorage.writeTempPhoto(context.filesDir, targetState.draft.sessionId, bytes)
        }
        if (tempPath != null) {
          val latest = reviewStates[targetId] ?: return@launch
          reviewStates[targetId] = latest.copy(
            draft = latest.draft.copy(pendingPhotoTempPath = tempPath, removePhoto = false),
          )
        }
      }
    }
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
        title = {
          Text(
            text = if (step == ContactImportStep.SELECT) "Import contacts" else "Review selection",
            fontWeight = FontWeight.SemiBold,
          )
        },
        navigationIcon = {
          IconButton(
            enabled = !isSaving,
            onClick = {
              if (step == ContactImportStep.REVIEW) {
                saveFailed = false
                nameError = null
                step = ContactImportStep.SELECT
              } else {
                cancelAndExit()
              }
            },
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          if (step == ContactImportStep.SELECT && selectedCount > 0) {
            TextButton(onClick = ::openReviewForSelected) {
              Text("Review selected ($selectedCount)", fontWeight = FontWeight.SemiBold)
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
            text = "Nexus only reads the contacts you choose to copy and never modifies your Android contacts.",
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

    if (step == ContactImportStep.SELECT) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
      ) {
        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
          shape = RoundedCornerShape(16.dp),
          placeholder = { Text("Filter Android contacts") },
          leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
          trailingIcon = if (query.isNotEmpty()) {
            {
              IconButton(onClick = { query = "" }) {
                Icon(Icons.Filled.Close, contentDescription = "Clear search")
              }
            }
          } else null,
          singleLine = true,
        )
        LazyColumn(
          modifier = Modifier.weight(1f),
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(filteredContacts, key = { it.contactId }) { contact ->
            val checked = selectedIds[contact.contactId] == true
            Card(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { selectedIds[contact.contactId] = !checked },
              shape = RoundedCornerShape(16.dp),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Checkbox(
                  checked = checked,
                  onCheckedChange = { selectedIds[contact.contactId] = it },
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(contact.displayName, fontWeight = FontWeight.SemiBold)
                  val subtitle = listOfNotNull(
                    contact.phones.firstOrNull(),
                    contact.emails.firstOrNull(),
                    contact.organisation.takeIf { it.isNotBlank() },
                  ).joinToString(" · ")
                  if (subtitle.isNotEmpty()) {
                    Text(
                      text = subtitle,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
        }
        if (selectedCount > 0) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
          ) {
            Button(
              onClick = ::openReviewForSelected,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Review selected ($selectedCount)")
            }
          }
        }
      }
    } else {
      val batchStates = activeBatchIds.mapNotNull { reviewStates[it] }
      val addCount = batchStates.count { it.resolutionKind == ReviewResolutionKind.CREATE_NEW }
      val updateCount = batchStates.count { it.resolutionKind == ReviewResolutionKind.UPDATE_EXISTING }
      val skipCount = batchStates.count { it.resolutionKind == ReviewResolutionKind.SKIP }
      val needsChoiceCount = batchStates.count { it.resolutionKind == ReviewResolutionKind.NEEDS_CHOICE }

      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .consumeWindowInsets(innerPadding)
          .imePadding(),
      ) {
        Column(
          modifier = Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          ImportReviewSummary(
            ready = addCount + updateCount,
            skipped = skipCount,
            duplicates = needsChoiceCount,
          )

          if (batchStates.size > 1) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              batchStates.forEachIndexed { idx, state ->
                InputChip(
                  selected = idx == activeReviewIndex,
                  onClick = {
                    nameError = null
                    activeReviewIndex = idx
                  },
                  label = { Text(state.draft.name.ifBlank { state.contact.displayName }) },
                  trailingIcon = {
                    Icon(
                      imageVector = Icons.Filled.Close,
                      contentDescription = "Remove ${state.contact.displayName}",
                      modifier = Modifier.clickable(enabled = !isSaving) {
                        removeFromBatch(state.contact.contactId)
                      },
                    )
                  },
                )
              }
            }
          }

          if (currentReview != null) {
            val state = currentReview
            val classification = state.classification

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
                  Text(
                    text = "Contact ${activeReviewIndex + 1} of ${batchStates.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                  )
                  TextButton(
                    enabled = !isSaving,
                    onClick = { removeFromBatch(state.contact.contactId) },
                  ) {
                    Text("Remove from batch")
                  }
                }

                when (classification) {
                  is ContactImportClassification.SkipAllMatched -> {
                    Text(
                      text = "All numbers for this contact already exist in NexusOS.",
                      style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                      FilterChip(
                        selected = state.resolutionKind == ReviewResolutionKind.SKIP,
                        onClick = {
                          reviewStates[state.contact.contactId] = state.copy(
                            resolutionKind = ReviewResolutionKind.SKIP,
                          )
                        },
                        label = { Text("Skip") },
                      )
                      FilterChip(
                        selected = state.resolutionKind == ReviewResolutionKind.CREATE_NEW,
                        onClick = {
                          reviewStates[state.contact.contactId] = state.copy(
                            resolutionKind = ReviewResolutionKind.CREATE_NEW,
                          )
                        },
                        label = { Text("Create new anyway") },
                      )
                    }
                  }
                  is ContactImportClassification.AddToExisting -> {
                    Text(
                      text = "Matches ${classification.targetProfile.name}. Only missing numbers (${classification.missingPhones.joinToString { it.value }}) are added; existing notes, photo, and primary number are preserved unless edited below.",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  is ContactImportClassification.CreateNew -> {
                    Text(
                      text = "New contact — review or edit any field before saving.",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  is ContactImportClassification.Conflict -> {
                    Text(
                      text = "New number(s) (${classification.missingPhones.joinToString { it.value }}) match multiple Nexus profiles. Choose destination:",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.error,
                    )
                    classification.matchedProfiles.forEach { candidate ->
                      Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                          .fillMaxWidth()
                          .clickable(enabled = !isSaving) {
                            val mergedDraft = buildDraftForExistingTarget(
                              existing = candidate,
                              missingPhones = classification.missingPhones,
                            )
                            reviewStates[state.contact.contactId] = state.copy(
                              resolutionKind = ReviewResolutionKind.UPDATE_EXISTING,
                              targetProfileId = candidate.id,
                              draft = mergedDraft,
                              contactExpanded = true,
                            )
                          },
                      ) {
                        RadioButton(
                          selected = state.resolutionKind == ReviewResolutionKind.UPDATE_EXISTING &&
                            state.targetProfileId == candidate.id,
                          onClick = {
                            val mergedDraft = buildDraftForExistingTarget(
                              existing = candidate,
                              missingPhones = classification.missingPhones,
                            )
                            reviewStates[state.contact.contactId] = state.copy(
                              resolutionKind = ReviewResolutionKind.UPDATE_EXISTING,
                              targetProfileId = candidate.id,
                              draft = mergedDraft,
                              contactExpanded = true,
                            )
                          },
                        )
                        Column {
                          Text("Add to ${candidate.name}", fontWeight = FontWeight.Medium)
                          if (candidate.primaryPhone().isNotBlank()) {
                            Text(candidate.primaryPhone(), style = MaterialTheme.typography.bodySmall)
                          }
                        }
                      }
                    }
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isSaving) {
                          reviewStates[state.contact.contactId] = state.copy(
                            resolutionKind = ReviewResolutionKind.SKIP,
                            targetProfileId = null,
                          )
                        },
                    ) {
                      RadioButton(
                        selected = state.resolutionKind == ReviewResolutionKind.SKIP,
                        onClick = {
                          reviewStates[state.contact.contactId] = state.copy(
                            resolutionKind = ReviewResolutionKind.SKIP,
                            targetProfileId = null,
                          )
                        },
                      )
                      Text("Skip this contact")
                    }
                  }
                }
              }
            }

            if (state.resolutionKind == ReviewResolutionKind.CREATE_NEW ||
              state.resolutionKind == ReviewResolutionKind.UPDATE_EXISTING
            ) {
              PersonFormFields(
                draft = state.draft,
                onDraftChange = { updatedDraft ->
                  reviewStates[state.contact.contactId] = state.copy(draft = updatedDraft)
                },
                repository = repository,
                allProfiles = existingProfiles,
                allCategoryOptions = allCategoryOptions,
                suggestedTags = suggestedTags,
                pendingPhotoBytes = currentPendingPhotoBytes,
                onPickPhoto = { photoPickerLauncher.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                onRemovePhoto = {
                  DraftPhotoStorage.deleteTempPhoto(state.draft.pendingPhotoTempPath)
                  reviewStates[state.contact.contactId] = state.copy(
                    draft = state.draft.copy(pendingPhotoTempPath = null, removePhoto = true),
                  )
                },
                contactExpanded = state.contactExpanded,
                onToggleContact = {
                  reviewStates[state.contact.contactId] = state.copy(contactExpanded = !state.contactExpanded)
                },
                contextExpanded = state.contextExpanded,
                onToggleContext = {
                  reviewStates[state.contact.contactId] = state.copy(contextExpanded = !state.contextExpanded)
                },
                nameError = nameError,
                onClearNameError = { nameError = null },
              )
            }
          }
        }

        if (saveFailed) {
          Text(
            "Could not save this import. Review choices are still here.",
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.error,
          )
        }

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          OutlinedButton(
            onClick = ::cancelAndExit,
            enabled = !isSaving,
            modifier = Modifier.weight(1f),
          ) {
            Text("Cancel")
          }
          Button(
            enabled = !isSaving && needsChoiceCount == 0,
            modifier = Modifier.weight(1f),
            onClick = {
              val invalidIndex = batchStates.indexOfFirst {
                (it.resolutionKind == ReviewResolutionKind.CREATE_NEW ||
                  it.resolutionKind == ReviewResolutionKind.UPDATE_EXISTING) &&
                  it.draft.name.trim().isEmpty()
              }
              if (invalidIndex >= 0) {
                activeReviewIndex = invalidIndex
                nameError = "Name is required"
                return@Button
              }

              isSaving = true
              saveFailed = false
              scope.launch {
                try {
                  var savedNew = 0
                  var savedUpdated = 0
                  var finalSkipped = 0
                  val resolvedIds = mutableSetOf<String>()

                  for (item in batchStates) {
                    if (item.resolutionKind == ReviewResolutionKind.SKIP ||
                      item.resolutionKind == ReviewResolutionKind.NEEDS_CHOICE
                    ) {
                      finalSkipped++
                      resolvedIds += item.contact.contactId
                      continue
                    }

                    val pendingBytes = withContext(Dispatchers.IO) {
                      DraftPhotoStorage.readTempPhoto(item.draft.pendingPhotoTempPath)
                    }
                    val editedProfile = item.draft.toPersonProfile(allCategoryOptions = allCategoryOptions)

                    if (item.resolutionKind == ReviewResolutionKind.UPDATE_EXISTING && item.targetProfileId != null) {
                      val latestTarget = repository.getProfile(item.targetProfileId)
                      if (latestTarget == null) {
                        finalSkipped++
                      } else {
                        val merged = editedProfile.copy(
                          id = latestTarget.id,
                          postings = latestTarget.postings,
                          introductions = latestTarget.introductions,
                          isFavourite = latestTarget.isFavourite,
                          createdAtEpochMs = latestTarget.createdAtEpochMs,
                        )
                        repository.saveProfile(
                          profile = merged,
                          pendingPhotoBytes = pendingBytes,
                          removePhoto = item.draft.removePhoto,
                        )
                        savedUpdated++
                      }
                      resolvedIds += item.contact.contactId
                    } else {
                      // Recheck against latest profiles before creating new.
                      val latestProfiles = repository.profiles.value
                      val distinctFromDraft = AndroidContactImportRules.deduplicatePhones(
                        editedProfile.resolvedPhones(),
                      )
                      val recheck = AndroidContactImportRules.classify(
                        contact = item.contact.copy(labeledPhones = distinctFromDraft),
                        existingProfiles = latestProfiles,
                      )
                      if (recheck is ContactImportClassification.SkipAllMatched && distinctFromDraft.isNotEmpty()) {
                        finalSkipped++
                      } else {
                        repository.saveProfile(
                          profile = editedProfile.copy(phones = distinctFromDraft),
                          pendingPhotoBytes = pendingBytes,
                          removePhoto = item.draft.removePhoto,
                        )
                        savedNew++
                      }
                      resolvedIds += item.contact.contactId
                    }
                  }

                  withContext(Dispatchers.IO) {
                    cleanupAllTempPhotos()
                  }
                  onImported("$savedNew added, $savedUpdated updated, $finalSkipped skipped.")
                } catch (cancelled: CancellationException) {
                  throw cancelled
                } catch (_: Exception) {
                  saveFailed = true
                } finally {
                  isSaving = false
                }
              }
            },
          ) {
            Text(
              when {
                needsChoiceCount > 0 -> "Resolve conflicts ($needsChoiceCount)"
                addCount + updateCount == 0 -> "Done"
                else -> "Confirm import"
              },
            )
          }
        }
      }
    }
  }
}

private fun createInitialReviewState(
  contact: DeviceContact,
  existingProfiles: List<PersonProfile>,
): ContactImportReviewState {
  val classification = AndroidContactImportRules.classify(contact, existingProfiles)
  return when (classification) {
    is ContactImportClassification.SkipAllMatched -> ContactImportReviewState(
      contact = contact,
      classification = classification,
      resolutionKind = ReviewResolutionKind.SKIP,
      draft = buildDraftForNewContact(contact, classification.contact.labeledPhones),
    )
    is ContactImportClassification.AddToExisting -> ContactImportReviewState(
      contact = contact,
      classification = classification,
      resolutionKind = ReviewResolutionKind.UPDATE_EXISTING,
      targetProfileId = classification.targetProfile.id,
      draft = buildDraftForExistingTarget(
        existing = classification.targetProfile,
        missingPhones = classification.missingPhones,
      ),
      contactExpanded = true,
    )
    is ContactImportClassification.CreateNew -> ContactImportReviewState(
      contact = contact,
      classification = classification,
      resolutionKind = ReviewResolutionKind.CREATE_NEW,
      draft = buildDraftForNewContact(contact, classification.distinctPhones),
      contactExpanded = true,
      contextExpanded = false,
    )
    is ContactImportClassification.Conflict -> ContactImportReviewState(
      contact = contact,
      classification = classification,
      resolutionKind = ReviewResolutionKind.NEEDS_CHOICE,
      draft = buildDraftForNewContact(contact, classification.missingPhones),
      contactExpanded = true,
    )
  }
}

private fun buildDraftForNewContact(
  contact: DeviceContact,
  phones: List<LabeledContactValue>,
): PersonEditDraft {
  val phoneRows = PersonEditDraft.ensureTrailingEmptyRow(
    phones.map { ContactRowDraft(value = it.value, label = it.label, isPrimary = it.isPrimary) },
  )
  val emailRows = PersonEditDraft.ensureTrailingEmptyRow(
    contact.labeledEmails.map { ContactRowDraft(value = it.value, label = it.label, isPrimary = it.isPrimary) },
  )
  return PersonEditDraft(
    sessionId = UUID.randomUUID().toString(),
    pendingNewId = UUID.randomUUID().toString(),
    isInitialized = true,
    name = contact.displayName,
    phone = phones.firstOrNull { it.isPrimary }?.value.orEmpty(),
    phoneRows = phoneRows,
    email = contact.labeledEmails.firstOrNull { it.isPrimary }?.value.orEmpty(),
    emailRows = emailRows,
    organisation = contact.organisation,
    designation = contact.designation,
    moreDetailsExpanded = contact.organisation.isNotBlank() || contact.designation.isNotBlank(),
  )
}

private fun buildDraftForExistingTarget(
  existing: PersonProfile,
  missingPhones: List<LabeledContactValue>,
): PersonEditDraft {
  val merged = AndroidContactImportRules.mergeMissingPhonesIntoProfile(existing, missingPhones)
  return PersonEditDraft.initialFor(existing.id).applySavedProfile(merged)
}
