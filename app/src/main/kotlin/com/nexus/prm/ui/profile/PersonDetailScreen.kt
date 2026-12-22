package com.nexus.prm.ui.profile

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.data.ContactShareHelper
import com.nexus.prm.data.CountryPreferences
import com.nexus.prm.data.DirectoryRepository
import com.nexus.prm.data.DuplicateMatcher
import com.nexus.prm.data.IntroductionRecord
import com.nexus.prm.data.LabeledContactValue
import com.nexus.prm.data.PersonProfile
import com.nexus.prm.data.PostingEntry
import com.nexus.prm.data.PostingValidation
import com.nexus.prm.data.export.AndroidContactsGateway
import com.nexus.prm.data.export.AndroidContactsProviderGateway
import com.nexus.prm.data.export.AndroidExportEngine
import com.nexus.prm.data.export.AndroidExportHistoryStore
import com.nexus.prm.data.export.ContactAndroidStatusInfo
import com.nexus.prm.data.export.ContactAndroidSyncStatus
import com.nexus.prm.data.export.ExportNamingPreset
import com.nexus.prm.ui.components.DatePickerField
import com.nexus.prm.ui.components.ProfileAvatar
import com.nexus.prm.ui.components.SearchableContactPickerDialog
import com.nexus.prm.ui.components.WheelDatePickerDialog
import com.nexus.prm.ui.theme.NexusFrostedStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun formatWhatsAppDigits(
  rawPhone: String,
  defaultCountryCode: String? = null,
): String? {
  val trimmed = rawPhone.trim()
  if (trimmed.isEmpty()) return null
  val digits = DuplicateMatcher.normalizePhone(trimmed)
  if (digits.isEmpty()) return null
  val cleanCountryCode = defaultCountryCode?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() }
  val international = when {
    trimmed.startsWith("+") -> digits
    trimmed.startsWith("00") -> digits.drop(2)
    digits.length in 11..15 && !digits.startsWith("0") -> digits
    cleanCountryCode != null -> {
      val national = digits.trimStart('0')
      if (national.length < 6) return null
      "$cleanCountryCode$national"
    }
    else -> return null
  }
  return if (international.length in 8..15) international else null
}

internal fun formatLastUpdatedLabel(profile: PersonProfile): String {
  val ts = profile.updatedAtEpochMs.takeIf { it > 0L }
    ?: profile.createdAtEpochMs.takeIf { it > 0L }
  if (ts == null) {
    return "Last updated \u00B7 27 Nov 2026"
  }
  val formatted = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date(ts))
  return "Last updated \u00B7 $formatted"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PersonDetailScreen(
  profileId: String,
  repository: DirectoryRepository,
  onBack: () -> Unit,
  onEdit: (String) -> Unit,
  onOpenProfile: (String) -> Unit = {},
  onExportToAndroidContacts: (String) -> Unit = {},
  gateway: AndroidContactsGateway? = null,
  historyStore: AndroidExportHistoryStore? = null,
  modifier: Modifier = Modifier,
) {
  val profiles by repository.profiles.collectAsStateWithLifecycle()
  val allGroups by repository.groups.collectAsStateWithLifecycle()
  val profile = profiles.firstOrNull { it.id == profileId }
  val memberGroups = remember(allGroups, profileId) {
    allGroups.filter { profileId in it.memberIds }
  }
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var statusRefreshToken by remember { mutableIntStateOf(0) }
  var androidStatus by remember(profileId) { mutableStateOf<ContactAndroidStatusInfo?>(null) }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        statusRefreshToken++
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(profile, gateway, historyStore, statusRefreshToken) {
    if (profile != null && gateway != null && historyStore != null) {
      androidStatus = withContext(Dispatchers.IO) {
        val hasRead = gateway.hasReadPermission()
        val raws = if (hasRead) gateway.readAllRawContacts() else emptyList()
        val prevLink = historyStore.latestLinkByProfileId()[profile.id]
        val prefs = historyStore.state.value.preferences
        val preset = runCatching { ExportNamingPreset.valueOf(prefs.namingPresetName) }
          .getOrDefault(ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS)
        AndroidExportEngine.evaluateContactStatus(
          profile = profile,
          rawContacts = raws,
          previousLink = prevLink,
          hasReadPermission = hasRead,
          namingPreset = preset,
          customTemplate = prefs.customNamingTemplate,
        )
      }
    }
  }
  var showHistory by rememberSaveable(profileId) { mutableStateOf(false) }
  val overviewScroll = rememberScrollState()
  val historyScroll = rememberScrollState()
  var showDeleteDialog by remember { mutableStateOf(false) }
  var showGroupsDialog by remember { mutableStateOf(false) }
  var editingPosting by remember { mutableStateOf<PostingEntry?>(null) }
  var showAddPostingDialog by remember { mutableStateOf(false) }
  var showAddIntroDialog by remember { mutableStateOf(false) }
  var pendingDeleteIntro by remember { mutableStateOf<IntroductionRecord?>(null) }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        colors = NexusFrostedStyle.topAppBarColors(),
        title = { Text("Profile", fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          if (profile != null) {
            IconButton(onClick = { ContactShareHelper.shareContact(context, profile) }) {
              Icon(Icons.Outlined.Share, contentDescription = "Share contact")
            }
            IconButton(onClick = { showDeleteDialog = true }) {
              Icon(Icons.Outlined.Delete, contentDescription = "Delete")
            }
          }
        },
      )
    },
  ) { innerPadding ->
    if (profile == null) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text("Profile not found", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(12.dp))
        Button(onClick = onBack) { Text("Back to People") }
      }
      return@Scaffold
    }

    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .verticalScroll(if (showHistory) historyScroll else overviewScroll)
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .background(NexusFrostedStyle.surfaceColor(MaterialTheme.colorScheme), RoundedCornerShape(20.dp))
          .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        ProfileAvatar(
          name = profile.name,
          photoFileName = profile.photoFileName,
          loadPhotoBytes = repository::loadPhotoBytes,
          size = 104.dp,
          enableFullPhotoOnLongPress = true,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
          text = profile.name,
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onBackground,
        )
        val currentRole = profile.currentPosting()
        val roleHeadline = listOfNotNull(
          currentRole?.designation?.takeIf { it.isNotBlank() } ?: profile.designation.takeIf { it.isNotBlank() },
          currentRole?.organisation?.takeIf { it.isNotBlank() } ?: profile.organisation.takeIf { it.isNotBlank() },
          currentRole?.location?.takeIf { it.isNotBlank() },
        ).joinToString(" \u00B7 ")
        if (roleHeadline.isNotBlank()) {
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = roleHeadline,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        profile.categoryLabel()?.let { categoryLabel ->
          Spacer(modifier = Modifier.height(6.dp))
          AssistChip(
            onClick = {},
            label = { Text(categoryLabel) },
            colors = AssistChipDefaults.assistChipColors(
              containerColor = MaterialTheme.colorScheme.secondaryContainer,
              labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
            border = null,
          )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = formatLastUpdatedLabel(profile),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          TextButton(onClick = { onEdit(profile.id) }) {
            Icon(Icons.Outlined.Edit, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Edit profile")
          }
          TextButton(onClick = { scope.launch { repository.toggleFavourite(profile.id) } }) {
            Icon(
              imageVector = if (profile.isFavourite) Icons.Filled.Star else Icons.Outlined.StarOutline,
              contentDescription = null,
            )
            Spacer(Modifier.width(6.dp))
            Text(if (profile.isFavourite) "Favourited" else "Favourite")
          }
          val exportActionLabel = when (androidStatus?.status) {
            ContactAndroidSyncStatus.SAVED_IN_ANDROID,
            ContactAndroidSyncStatus.PREVIOUSLY_EXPORTED,
            -> "Review Android Contact"
            ContactAndroidSyncStatus.UPDATES_AVAILABLE -> "Update Android Contact"
            else -> "Save to Android Contacts"
          }
          TextButton(onClick = { onExportToAndroidContacts(profile.id) }) {
            Icon(Icons.Outlined.Contacts, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(exportActionLabel)
          }
        }

        androidStatus?.let { statusInfo ->
          Spacer(Modifier.height(4.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            AssistChip(
              onClick = { statusRefreshToken++ },
              label = { Text(statusInfo.status.label, style = MaterialTheme.typography.labelSmall) },
            )
            if (statusInfo.matchedContactId != null) {
              AssistChip(
                onClick = {
                  val opened = AndroidContactsProviderGateway.openContactInAndroidContacts(
                    context = context,
                    contactId = statusInfo.matchedContactId,
                    lookupKey = statusInfo.matchedLookupKey,
                  )
                  if (!opened) {
                    Toast.makeText(context, "Unable to open Contacts app", Toast.LENGTH_SHORT).show()
                  }
                },
                leadingIcon = { Icon(Icons.Outlined.OpenInNew, contentDescription = null) },
                label = { Text("Open in Contacts", style = MaterialTheme.typography.labelSmall) },
              )
            }
          }
        }

        val defaultCountry by CountryPreferences.countryFlow(context).collectAsStateWithLifecycle()
        val defaultCountryCode = defaultCountry?.dialCode
        val phones = profile.resolvedPhones()
        val emails = profile.resolvedEmails()
        val whatsappPhones = phones.filter { formatWhatsAppDigits(it.value, defaultCountryCode) != null }
        if (phones.isNotEmpty() || emails.isNotEmpty()) {
          Spacer(Modifier.height(8.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            ContactMethodAction("Call", Icons.Filled.Call, phones) { number ->
              val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
              runCatching { context.startActivity(intent) }.onFailure {
                Toast.makeText(context, "No dialler app available", Toast.LENGTH_SHORT).show()
              }
            }
            ContactMethodAction(
              "WhatsApp",
              Icons.AutoMirrored.Filled.Chat,
              whatsappPhones,
              chooseWhenMultiple = true,
            ) { number ->
              formatWhatsAppDigits(number, defaultCountryCode)?.let { digits ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits"))
                runCatching { context.startActivity(intent) }.onFailure {
                  Toast.makeText(context, "No app available to open this chat", Toast.LENGTH_SHORT).show()
                }
              }
            }
            ContactMethodAction("Email", Icons.Filled.Email, emails) { email ->
              val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", email, null))
              runCatching { context.startActivity(intent) }.onFailure {
                Toast.makeText(context, "No email app available", Toast.LENGTH_SHORT).show()
              }
            }
          }
        }
      }

      SecondaryTabRow(selectedTabIndex = if (showHistory) 1 else 0) {
        Tab(selected = !showHistory, onClick = { showHistory = false }, text = { Text("Overview") })
        Tab(selected = showHistory, onClick = { showHistory = true }, text = { Text("History") })
      }

      if (showHistory) {
        // Posting and role history
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Posting & role history",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
              )
              TextButton(onClick = { showAddPostingDialog = true }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add")
              }
            }
            if (profile.postings.isEmpty()) {
              Text(
                text = "No postings recorded yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              val orderedPostings = profile.postings.sortedByDescending { it.isCurrent }
              orderedPostings.forEachIndexed { idx, entry ->
                if (idx > 0) HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    val title = listOf(entry.designation, entry.organisation)
                      .filter { it.isNotBlank() }
                      .joinToString(" — ")
                      .ifBlank { "Role" }
                    Text(
                      text = title,
                      style = MaterialTheme.typography.bodyLarge,
                      fontWeight = if (entry.isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                      modifier = Modifier.weight(1f),
                    )
                    if (entry.isCurrent) {
                      AssistChip(
                        onClick = {},
                        label = { Text("Current") },
                        colors = AssistChipDefaults.assistChipColors(
                          containerColor = MaterialTheme.colorScheme.secondaryContainer,
                          labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        border = null,
                      )
                    }
                  }
                  val meta = listOfNotNull(
                    entry.location.takeIf { it.isNotBlank() },
                    when {
                      entry.startDate.isNotBlank() && entry.endDate.isNotBlank() ->
                        "${PostingValidation.formatForDisplay(entry.startDate)} to ${PostingValidation.formatForDisplay(entry.endDate)}"
                      entry.startDate.isNotBlank() -> "From ${PostingValidation.formatForDisplay(entry.startDate)}"
                      entry.endDate.isNotBlank() -> "Until ${PostingValidation.formatForDisplay(entry.endDate)}"
                      else -> null
                    },
                  ).joinToString(" \u00B7 ")
                  if (meta.isNotBlank()) {
                    Text(
                      text = meta,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { editingPosting = entry }) { Text("Edit") }
                    if (!entry.isCurrent) {
                      TextButton(
                        onClick = { scope.launch { repository.setCurrentPosting(profile.id, entry.id) } },
                      ) {
                        Text("Mark current")
                      }
                    }
                  }
                }
              }
            }
          }
        }

        // Introductions
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Introductions",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
              )
              TextButton(onClick = { showAddIntroDialog = true }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add")
              }
            }
            if (profile.introductions.isEmpty()) {
              Text(
                text = "No introductions recorded yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              profile.introductions.forEachIndexed { idx, intro ->
                if (idx > 0) HorizontalDivider()
                val linkedProfile = intro.introducerProfileId?.let { id ->
                  profiles.firstOrNull { it.id == id }
                }
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                  ) {
                    if (linkedProfile != null) {
                      Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                          text = "Introduced by ",
                          style = MaterialTheme.typography.bodyLarge,
                          fontWeight = FontWeight.Medium,
                        )
                        Text(
                          text = intro.introducerName,
                          style = MaterialTheme.typography.bodyLarge,
                          fontWeight = FontWeight.SemiBold,
                          color = MaterialTheme.colorScheme.primary,
                          modifier = Modifier.clickable { onOpenProfile(linkedProfile.id) },
                        )
                      }
                    } else {
                      Text(
                        text = "Introduced by ${intro.introducerName}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                      )
                    }
                    val sub = listOfNotNull(
                      intro.date.takeIf { it.isNotBlank() }?.let { PostingValidation.formatForDisplay(it) },
                      intro.contextNote.takeIf { it.isNotBlank() },
                    ).joinToString(" \u00B7 ")
                    if (sub.isNotBlank()) {
                      Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                  IconButton(onClick = { pendingDeleteIntro = intro }) {
                    Icon(
                      imageVector = Icons.Outlined.Delete,
                      contentDescription = "Delete introduction",
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
        }

        pendingDeleteIntro?.let { introToDelete ->
          AlertDialog(
            onDismissRequest = { pendingDeleteIntro = null },
            title = { Text("Delete introduction?") },
            text = {
              Text(
                "Remove the introduction by ${introToDelete.introducerName}? Both contact profiles and any other introductions will remain intact.",
              )
            },
            confirmButton = {
              Button(
                onClick = {
                  pendingDeleteIntro = null
                  scope.launch {
                    repository.deleteIntroduction(profile.id, introToDelete.id)
                  }
                },
              ) {
                Text("Delete")
              }
            },
            dismissButton = {
              TextButton(onClick = { pendingDeleteIntro = null }) {
                Text("Cancel")
              }
            },
          )
        }
      } else {
        val resolvedPhones = profile.resolvedPhones()
        val resolvedEmails = profile.resolvedEmails()
        val quickDetails = buildList {
          resolvedPhones.forEach { entry ->
            val suffix = if (entry.isPrimary && resolvedPhones.size > 1) "${entry.label} \u00B7 Primary" else entry.label
            add("Phone ($suffix)" to entry.value)
          }
          resolvedEmails.forEach { entry ->
            val suffix = if (entry.isPrimary && resolvedEmails.size > 1) "${entry.label} \u00B7 Primary" else entry.label
            add("Email ($suffix)" to entry.value)
          }
          if (profile.whereWeMet.isNotBlank()) {
            add("Where we met" to profile.whereWeMet)
          }
        }

        if (quickDetails.isNotEmpty()) {
          DetailSectionCard(title = "Contact details", rows = quickDetails)
        }

        val moreDetails = listOf(
          "Service" to profile.service,
          "Batch" to profile.serviceBatch,
          "Cadre" to profile.cadre,
          "Organisation" to profile.organisation,
          "Designation" to profile.designation,
        ).filter { it.second.isNotBlank() }

        if (moreDetails.isNotEmpty()) {
          DetailSectionCard(title = "Work", rows = moreDetails)
        }

        val notes = profile.migrateLegacyTrainingFieldsToOtherDetails().otherDetails
        if (notes.isNotBlank()) {
          DetailSectionCard(
            title = "Other details",
            rows = listOf("Private notes" to notes),
          )
        }

        if (profile.tags.isNotEmpty()) {
          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "Tags",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
              )
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                profile.tags.forEach { tag ->
                  AssistChip(
                    onClick = {},
                    label = { Text(tag) },
                    colors = AssistChipDefaults.assistChipColors(
                      containerColor = MaterialTheme.colorScheme.primaryContainer,
                      labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    border = null,
                  )
                }
              }
            }
          }
        }

        if (allGroups.isNotEmpty()) {
          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "Groups",
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { showGroupsDialog = true }) {
                  Text("Edit")
                }
              }
              if (memberGroups.isEmpty()) {
                Text(
                  text = "Not in any reusable group",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              } else {
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  memberGroups.forEach { group ->
                    AssistChip(
                      onClick = { showGroupsDialog = true },
                      label = { Text(group.name) },
                      colors = AssistChipDefaults.assistChipColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                      ),
                      border = null,
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    if (showGroupsDialog) {
      AlertDialog(
        onDismissRequest = { showGroupsDialog = false },
        title = { Text("Group memberships") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            allGroups.forEach { group ->
              val isMember = profile.id in group.memberIds
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Checkbox(
                  checked = isMember,
                  onCheckedChange = { checked ->
                    val updated = if (checked) group.memberIds + profile.id else group.memberIds - profile.id
                    scope.launch { repository.setGroupMembers(group.id, updated) }
                  },
                )
                Text(group.name, style = MaterialTheme.typography.bodyLarge)
              }
            }
          }
        },
        confirmButton = {
          TextButton(onClick = { showGroupsDialog = false }) { Text("Done") }
        },
      )
    }

    if (showDeleteDialog) {
      AlertDialog(
        onDismissRequest = { showDeleteDialog = false },
        title = { Text("Move profile to Recycle Bin?") },
        text = { Text("${profile.name} will be kept in the Recycle Bin for 1 year before permanent deletion.") },
        confirmButton = {
          TextButton(
            onClick = {
              showDeleteDialog = false
              scope.launch {
                repository.deleteProfile(profile.id)
                onBack()
              }
            },
          ) {
            Text("Move to Bin", color = MaterialTheme.colorScheme.error)
          }
        },
        dismissButton = {
          TextButton(onClick = { showDeleteDialog = false }) {
            Text("Cancel")
          }
        },
      )
    }

    if (showAddPostingDialog || editingPosting != null) {
      PostingEditorDialog(
        initial = editingPosting,
        onDismiss = {
          showAddPostingDialog = false
          editingPosting = null
        },
        onSave = { entry ->
          showAddPostingDialog = false
          editingPosting = null
          scope.launch { repository.addOrUpdatePosting(profile.id, entry) }
        },
      )
    }

    if (showAddIntroDialog) {
      AddIntroductionDialog(
        otherProfiles = profiles.filter { it.id != profile.id },
        onDismiss = { showAddIntroDialog = false },
        onSave = { intro ->
          showAddIntroDialog = false
          scope.launch { repository.addIntroduction(profile.id, intro) }
        },
      )
    }
  }
}

@Composable
private fun ContactMethodAction(
  label: String,
  icon: ImageVector,
  values: List<LabeledContactValue>,
  chooseWhenMultiple: Boolean = false,
  onContact: (String) -> Unit,
) {
  if (values.isEmpty()) return
  val primary = values.firstOrNull { it.isPrimary }
  val openPicker = chooseWhenMultiple && values.size > 1
  var showChoices by rememberSaveable { mutableStateOf(false) }

  Box {
    Row(verticalAlignment = Alignment.CenterVertically) {
      FilledTonalButton(
        onClick = {
          val entry = if (chooseWhenMultiple) values.singleOrNull() else primary
          if (entry == null) showChoices = true else onContact(entry.value)
        },
      ) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text(label)
        if (openPicker) {
          Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
      }
      if (!openPicker && primary != null && values.size > 1) {
        IconButton(onClick = { showChoices = true }) {
          Icon(Icons.Filled.ArrowDropDown, contentDescription = "$label using another contact value")
        }
      }
    }
    DropdownMenu(
      expanded = showChoices,
      onDismissRequest = { showChoices = false },
      modifier = Modifier.heightIn(max = 360.dp),
    ) {
      values.forEach { entry ->
        DropdownMenuItem(
          text = {
            Column {
              Text(if (entry.isPrimary) "${entry.label} · Primary" else entry.label)
              Text(entry.value, style = MaterialTheme.typography.bodyMedium)
            }
          },
          onClick = {
            showChoices = false
            onContact(entry.value)
          },
        )
      }
    }
  }
}

@Composable
private fun PostingEditorDialog(
  initial: PostingEntry?,
  onDismiss: () -> Unit,
  onSave: (PostingEntry) -> Unit,
) {
  var organisation by remember { mutableStateOf(initial?.organisation.orEmpty()) }
  var designation by remember { mutableStateOf(initial?.designation.orEmpty()) }
  var location by remember { mutableStateOf(initial?.location.orEmpty()) }
  var startDate by remember { mutableStateOf(PostingValidation.formatForDisplay(initial?.startDate.orEmpty())) }
  var endDate by remember { mutableStateOf(PostingValidation.formatForDisplay(initial?.endDate.orEmpty())) }
  var isCurrent by remember { mutableStateOf(initial?.isCurrent ?: true) }
  var errorText by remember { mutableStateOf<String?>(null) }
  var showStartPicker by remember { mutableStateOf(false) }
  var showEndPicker by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initial == null) "Add posting" else "Edit posting") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = organisation,
          onValueChange = { organisation = it; errorText = null },
          label = { Text("Organisation") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = designation,
          onValueChange = { designation = it; errorText = null },
          label = { Text("Designation") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = location,
          onValueChange = { location = it },
          label = { Text("Location") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        DatePickerField(
          label = "Start date (DD-MM-YYYY, optional)",
          value = startDate,
          onClick = { showStartPicker = true },
          onClear = { startDate = ""; errorText = null },
          modifier = Modifier.fillMaxWidth(),
        )
        DatePickerField(
          label = "End date (DD-MM-YYYY, optional)",
          value = endDate,
          onClick = { showEndPicker = true },
          onClear = { endDate = ""; errorText = null },
          isError = errorText != null,
          supportingText = errorText?.let { msg -> { Text(msg) } },
          modifier = Modifier.fillMaxWidth(),
        )
        if (showStartPicker) {
          WheelDatePickerDialog(
            title = "Select start date",
            initialDate = startDate,
            onDismiss = { showStartPicker = false },
            onConfirm = { picked ->
              startDate = picked
              errorText = null
              showStartPicker = false
            },
          )
        }
        if (showEndPicker) {
          WheelDatePickerDialog(
            title = "Select end date",
            initialDate = endDate,
            onDismiss = { showEndPicker = false },
            onConfirm = { picked ->
              endDate = picked
              errorText = null
              showEndPicker = false
            },
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = isCurrent, onCheckedChange = { isCurrent = it })
          Text("Mark as current role")
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          when {
            organisation.isBlank() && designation.isBlank() -> {
              errorText = "Enter an organisation or designation"
            }
            !PostingValidation.isValidDateRange(startDate, endDate) -> {
              errorText = "End date cannot be earlier than start date"
            }
            else -> {
              onSave(
                PostingEntry(
                  id = initial?.id ?: UUID.randomUUID().toString(),
                  organisation = organisation,
                  designation = designation,
                  location = location,
                  startDate = startDate,
                  endDate = endDate,
                  isCurrent = isCurrent,
                ),
              )
            }
          }
        },
      ) {
        Text("Save")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun AddIntroductionDialog(
  otherProfiles: List<PersonProfile>,
  onDismiss: () -> Unit,
  onSave: (IntroductionRecord) -> Unit,
) {
  var selectedProfile by remember { mutableStateOf<PersonProfile?>(null) }
  var typedName by remember { mutableStateOf("") }
  var date by remember { mutableStateOf("") }
  var note by remember { mutableStateOf("") }
  var pickerExpanded by remember { mutableStateOf(false) }
  var showDatePicker by remember { mutableStateOf(false) }
  var errorText by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Record introduction") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (otherProfiles.isNotEmpty()) {
          OutlinedButton(
            onClick = { pickerExpanded = true },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(selectedProfile?.let { "Linked: ${it.name}" } ?: "Choose a Nexus profile (optional)")
          }
          if (pickerExpanded) {
            SearchableContactPickerDialog(
              profiles = otherProfiles,
              selectedProfileId = selectedProfile?.id,
              onSelectProfile = { candidate ->
                selectedProfile = candidate
                typedName = candidate.name
                errorText = null
                pickerExpanded = false
              },
              onSelectManual = {
                selectedProfile = null
                pickerExpanded = false
              },
              onDismiss = { pickerExpanded = false },
            )
          }
        }

        OutlinedTextField(
          value = typedName,
          onValueChange = {
            typedName = it
            if (selectedProfile != null && it != selectedProfile?.name) {
              selectedProfile = null
            }
            errorText = null
          },
          label = { Text("Introducer name *") },
          singleLine = true,
          isError = errorText != null,
          supportingText = errorText?.let { msg -> { Text(msg) } },
          modifier = Modifier.fillMaxWidth(),
        )
        DatePickerField(
          label = "Date (DD-MM-YYYY, optional)",
          value = date,
          onClick = { showDatePicker = true },
          onClear = { date = "" },
          modifier = Modifier.fillMaxWidth(),
        )
        if (showDatePicker) {
          WheelDatePickerDialog(
            title = "Select introduction date",
            initialDate = date,
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
              date = picked
              showDatePicker = false
            },
          )
        }
        OutlinedTextField(
          value = note,
          onValueChange = { note = it },
          label = { Text("Context note (optional)") },
          minLines = 2,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val finalName = (selectedProfile?.name ?: typedName).trim()
          if (finalName.isEmpty()) {
            errorText = "Introducer name is required"
          } else {
            onSave(
              IntroductionRecord(
                id = UUID.randomUUID().toString(),
                introducerProfileId = selectedProfile?.id,
                introducerName = finalName,
                date = date,
                contextNote = note,
              ),
            )
          }
        },
      ) {
        Text("Save")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun DetailSectionCard(
  title: String,
  rows: List<Pair<String, String>>,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
      )
      rows.forEach { (label, value) ->
        Column {
          Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
          )
        }
      }
    }
  }
}
