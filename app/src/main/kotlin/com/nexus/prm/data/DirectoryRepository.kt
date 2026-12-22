package com.nexus.prm.data

import com.nexus.prm.data.roster.RosterCommitOperation
import com.nexus.prm.data.roster.RosterCommitResult
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class TrashedProfile(
  val profile: PersonProfile,
  val deletedAtEpochMs: Long,
  val expiresAtEpochMs: Long,
  val groupIds: List<String> = emptyList(),
) {
  fun isExpired(nowEpochMs: Long): Boolean = nowEpochMs >= expiresAtEpochMs

  fun remainingDays(nowEpochMs: Long): Int {
    val remainingMs = (expiresAtEpochMs - nowEpochMs).coerceAtLeast(0L)
    if (remainingMs == 0L) return 0
    return ((remainingMs + RecycleBinRetention.MILLIS_PER_DAY - 1L) / RecycleBinRetention.MILLIS_PER_DAY).toInt()
  }

  fun remainingFraction(nowEpochMs: Long): Float {
    val totalMs = (expiresAtEpochMs - deletedAtEpochMs).coerceAtLeast(1L)
    val remainingMs = (expiresAtEpochMs - nowEpochMs).coerceIn(0L, totalMs)
    return remainingMs.toFloat() / totalMs.toFloat()
  }
}

object RecycleBinRetention {
  const val RETENTION_DAYS = 365L
  const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
  const val RETENTION_MILLIS = RETENTION_DAYS * MILLIS_PER_DAY

  fun expiresAtFor(deletedAtEpochMs: Long): Long = deletedAtEpochMs + RETENTION_MILLIS
}

@Serializable
data class DirectorySnapshot(
  val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
  val profiles: List<PersonProfile> = emptyList(),
  val groups: List<ContactGroup> = emptyList(),
  val ownerCard: OwnerCard = OwnerCard(),
  val customCategories: List<String> = emptyList(),
  val trashedProfiles: List<TrashedProfile> = emptyList(),
) {
  companion object {
    const val CURRENT_SCHEMA_VERSION = 3
  }
}

@Serializable
data class BackupManifest(
  val schemaVersion: Int = DirectorySnapshot.CURRENT_SCHEMA_VERSION,
  val createdAtEpochMs: Long,
  val profiles: List<PersonProfile>,
  val groups: List<ContactGroup> = emptyList(),
  val ownerCard: OwnerCard = OwnerCard(),
  val customCategories: List<String> = emptyList(),
  val trashedProfiles: List<TrashedProfile> = emptyList(),
)

data class BackupPreview(
  val profiles: List<PersonProfile>,
  val groups: List<ContactGroup>,
  val ownerCard: OwnerCard,
  val photos: Map<String, ByteArray>,
  val createdAtEpochMs: Long,
  val customCategories: List<String> = emptyList(),
  val trashedProfiles: List<TrashedProfile> = emptyList(),
)

interface DirectoryRepository {
  val profiles: StateFlow<List<PersonProfile>>
  val trashedProfiles: StateFlow<List<TrashedProfile>>
  val groups: StateFlow<List<ContactGroup>>
  val ownerCard: StateFlow<OwnerCard>
  val customCategories: StateFlow<List<String>>

  suspend fun addCustomCategory(label: String): String

  suspend fun getProfile(id: String): PersonProfile?
  suspend fun saveProfile(
    profile: PersonProfile,
    pendingPhotoBytes: ByteArray? = null,
    removePhoto: Boolean = false,
  ): PersonProfile

  suspend fun saveProfilesBatch(entries: List<PersonProfile>): List<PersonProfile>
  suspend fun deleteProfile(id: String)
  suspend fun restoreProfile(id: String): PersonProfile?
  suspend fun permanentlyDeleteTrashedProfile(id: String)
  suspend fun emptyRecycleBin(): Int
  suspend fun purgeExpiredRecycleBin(): Int
  suspend fun toggleFavourite(id: String)

  suspend fun addOrUpdatePosting(profileId: String, entry: PostingEntry)
  suspend fun setCurrentPosting(profileId: String, postingId: String)
  suspend fun addIntroduction(profileId: String, intro: IntroductionRecord)
  suspend fun deleteIntroduction(profileId: String, introId: String)

  suspend fun createGroup(name: String): ContactGroup
  suspend fun renameGroup(groupId: String, newName: String)
  suspend fun deleteGroup(groupId: String)
  suspend fun setGroupMembers(groupId: String, memberIds: List<String>)

  suspend fun saveOwnerCard(card: OwnerCard)

  suspend fun loadPhotoBytes(photoFileName: String): ByteArray?
  suspend fun exportBackup(password: String): ByteArray
  suspend fun inspectBackup(encryptedBytes: ByteArray, password: String): BackupPreview
  suspend fun applyBackup(preview: BackupPreview)
  suspend fun applyMergeRestore(preview: BackupPreview, keepDuplicateIds: Set<String> = emptySet()): MergeOutcome
  suspend fun createPreImportSafetyBackup(): File
  suspend fun commitRosterImportBatch(
    operations: List<RosterCommitOperation>,
    addToGroupId: String? = null,
    createGroupName: String? = null,
    safetyBackupPath: String? = null,
    photoCompressor: (File) -> ByteArray? = { PhotoUtils.copyAndCompressFromFile(it) },
    onProgress: (Int, Int) -> Unit = { _, _ -> },
  ): RosterCommitResult
}

class LocalDirectoryRepository(
  private val filesDir: File,
  private val crypto: LocalStorageCrypto,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val clock: () -> Long = { System.currentTimeMillis() },
) : DirectoryRepository {

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }
  private val mutex = Mutex()
  private val directoryFile = File(filesDir, "nexus_directory.enc")
  private val photosDir = File(filesDir, "photos")
  internal var beforeSnapshotPersistHook: (() -> Unit)? = null
  internal var afterSnapshotWriteHook: (() -> Unit)? = null
  internal var safetyBackupHook: (() -> Unit)? = null
  internal var commitRenamer: (File, File) -> Boolean = { source, destination ->
    if (source.renameTo(destination)) {
      true
    } else if (
      destination.exists() &&
      System.getProperty("os.name").orEmpty().contains("Windows", ignoreCase = true)
    ) {
      // Windows NTFS File.renameTo cannot replace an existing file; swap via .bak in local Windows JVM tests.
      val backup = File(destination.parentFile, "${destination.name}.bak")
      backup.delete()
      if (!destination.renameTo(backup)) {
        false
      } else if (!source.renameTo(destination)) {
        backup.renameTo(destination)
        false
      } else {
        backup.delete()
        true
      }
    } else {
      false
    }
  }

  private data class ExportSnapshot(
    val profiles: List<PersonProfile>,
    val groups: List<ContactGroup>,
    val ownerCard: OwnerCard,
    val customCategories: List<String>,
    val trashedProfiles: List<TrashedProfile>,
    val photos: Map<String, ByteArray>,
  )

  private val initialSnapshot = loadInitialSnapshot()
  private val _profiles = MutableStateFlow(initialSnapshot.profiles.map { it.withSyncedPostings() })
  override val profiles: StateFlow<List<PersonProfile>> = _profiles.asStateFlow()

  private val _trashedProfiles = MutableStateFlow(
    initialSnapshot.trashedProfiles.map { it.copy(profile = it.profile.withSyncedPostings()) },
  )
  override val trashedProfiles: StateFlow<List<TrashedProfile>> = _trashedProfiles.asStateFlow()

  private val _groups = MutableStateFlow(initialSnapshot.groups)
  override val groups: StateFlow<List<ContactGroup>> = _groups.asStateFlow()

  private val _ownerCard = MutableStateFlow(initialSnapshot.ownerCard)
  override val ownerCard: StateFlow<OwnerCard> = _ownerCard.asStateFlow()

  private val _customCategories = MutableStateFlow(
    DirectorySearch.normalizeCategoryList(
      initialSnapshot.customCategories + initialSnapshot.profiles.mapNotNull { it.customCategory },
    ),
  )
  override val customCategories: StateFlow<List<String>> = _customCategories.asStateFlow()

  private fun loadInitialSnapshot(): DirectorySnapshot {
    if (!directoryFile.exists()) return DirectorySnapshot()
    val encrypted = directoryFile.readBytes()
    val decrypted = crypto.decrypt(encrypted)
    val raw = json.decodeFromString<DirectorySnapshot>(decrypted.decodeToString())
    val migratedProfiles = raw.profiles.map { it.migrateLegacyTrainingFieldsToOtherDetails() }
    val now = clock()
    val migratedTrashed = raw.trashedProfiles.map {
      it.copy(profile = it.profile.migrateLegacyTrainingFieldsToOtherDetails())
    }
    val (expiredTrashed, activeTrashed) = migratedTrashed.partition { it.isExpired(now) }
    val changed = migratedProfiles != raw.profiles ||
      migratedTrashed != raw.trashedProfiles ||
      expiredTrashed.isNotEmpty()
    if (changed) {
      runCatching {
        persistSnapshot(
          profiles = migratedProfiles,
          groups = raw.groups,
          ownerCard = raw.ownerCard,
          customCategories = raw.customCategories,
          trashedProfiles = activeTrashed,
        )
        for (expired in expiredTrashed) {
          expired.profile.photoFileName?.let { photo ->
            deletePhotoIfUnreferenced(photo, migratedProfiles, activeTrashed)
          }
        }
      }
    }
    return raw.copy(profiles = migratedProfiles, trashedProfiles = activeTrashed)
  }

  override suspend fun addCustomCategory(label: String): String = withContext(ioDispatcher) {
    mutex.withLock {
      val trimmed = label.trim()
      require(trimmed.isNotEmpty()) { "Category name must not be blank" }
      PersonCategory.fromLabel(trimmed)?.let { return@withLock it.label }
      val existing = _customCategories.value.firstOrNull { it.equals(trimmed, ignoreCase = true) }
      if (existing != null) return@withLock existing

      val updated = DirectorySearch.normalizeCategoryList(_customCategories.value + trimmed)
      persistSnapshot(_profiles.value, _groups.value, _ownerCard.value, updated)
      _customCategories.value = updated
      trimmed
    }
  }

  override suspend fun getProfile(id: String): PersonProfile? =
    _profiles.value.firstOrNull { it.id == id }

  override suspend fun saveProfile(
    profile: PersonProfile,
    pendingPhotoBytes: ByteArray?,
    removePhoto: Boolean,
  ): PersonProfile = withContext(ioDispatcher) {
    mutex.withLock {
      val trimmedName = profile.name.trim()
      require(trimmedName.isNotEmpty()) { "Name must not be blank" }

      val existing = _profiles.value.firstOrNull { it.id == profile.id }
      val oldPhoto = existing?.photoFileName

      val newPhotoFileName = when {
        pendingPhotoBytes != null -> {
          val fileName = "${UUID.randomUUID()}.jpg"
          writeEncryptedPhoto(fileName, pendingPhotoBytes)
          fileName
        }
        removePhoto -> null
        else -> profile.photoFileName
      }

      val now = System.currentTimeMillis()
      val normalized = normalizeProfile(
        profile = profile.copy(
          photoFileName = newPhotoFileName,
          postings = existing?.postings ?: profile.postings,
          introductions = existing?.introductions ?: profile.introductions,
          createdAtEpochMs = existing?.createdAtEpochMs ?: profile.createdAtEpochMs,
          updatedAtEpochMs = now,
        ),
        existingProfiles = _profiles.value.filterNot { it.id == profile.id },
      ).let { saved ->
        // If user edited organisation/designation directly and there is a current posting, keep current posting synced
        val cur = saved.currentPosting()
        if (cur != null && (cur.organisation != profile.organisation.trim() || cur.designation != profile.designation.trim())) {
          val updatedPostings = saved.postings.map {
            if (it.id == cur.id) it.copy(organisation = profile.organisation.trim(), designation = profile.designation.trim()) else it
          }
          saved.copy(postings = updatedPostings).withSyncedPostings()
        } else {
          saved.withSyncedPostings()
        }
      }

      val updatedList = if (existing == null) {
        _profiles.value + normalized
      } else {
        _profiles.value.map { if (it.id == normalized.id) normalized else it }
      }
      val updatedCategories = DirectorySearch.normalizeCategoryList(
        _customCategories.value + listOfNotNull(normalized.customCategory),
      )

      try {
        persistSnapshot(updatedList, _groups.value, _ownerCard.value, updatedCategories)
      } catch (t: Throwable) {
        if (pendingPhotoBytes != null && newPhotoFileName != null) {
          deletePhotoFile(newPhotoFileName)
        }
        throw t
      }
      _profiles.value = updatedList
      _customCategories.value = updatedCategories

      if (oldPhoto != null && oldPhoto != newPhotoFileName) {
        deletePhotoFile(oldPhoto)
      }

      normalized
    }
  }

  override suspend fun saveProfilesBatch(entries: List<PersonProfile>): List<PersonProfile> =
    withContext(ioDispatcher) {
      mutex.withLock {
        if (entries.isEmpty()) return@withLock emptyList()
        val now = System.currentTimeMillis()
        val running = _profiles.value.toMutableList()
        val saved = mutableListOf<PersonProfile>()

        for ((index, entry) in entries.withIndex()) {
          val normalized = normalizeProfile(
            profile = entry.copy(
              id = UUID.randomUUID().toString(),
              createdAtEpochMs = now + index,
              updatedAtEpochMs = now + index,
            ),
            existingProfiles = running,
          ).withSyncedPostings()
          running += normalized
          saved += normalized
        }

        persistSnapshot(running, _groups.value, _ownerCard.value)
        _profiles.value = running
        saved
      }
    }

  override suspend fun addOrUpdatePosting(profileId: String, entry: PostingEntry): Unit =
    withContext(ioDispatcher) {
      mutex.withLock {
        require(PostingValidation.isValidDateRange(entry.startDate, entry.endDate)) {
          "End date cannot be earlier than start date"
        }
        val target = _profiles.value.firstOrNull { it.id == profileId } ?: return@withLock
        val cleaned = entry.copy(
          organisation = entry.organisation.trim(),
          designation = entry.designation.trim(),
          location = entry.location.trim(),
          startDate = entry.startDate.trim(),
          endDate = entry.endDate.trim(),
        )
        val existingIdx = target.postings.indexOfFirst { it.id == cleaned.id }
        val baseList = if (existingIdx >= 0) {
          target.postings.map { if (it.id == cleaned.id) cleaned else it }
        } else {
          target.postings + cleaned
        }
        val updatedPostings = if (cleaned.isCurrent) {
          baseList.map { it.copy(isCurrent = it.id == cleaned.id) }
        } else {
          baseList
        }
        val updatedProfile = target.copy(
          postings = updatedPostings,
          updatedAtEpochMs = System.currentTimeMillis(),
        ).withSyncedPostings()
        val updatedList = _profiles.value.map { if (it.id == profileId) updatedProfile else it }
        persistSnapshot(updatedList, _groups.value, _ownerCard.value)
        _profiles.value = updatedList
      }
    }

  override suspend fun setCurrentPosting(profileId: String, postingId: String): Unit =
    withContext(ioDispatcher) {
      mutex.withLock {
        val target = _profiles.value.firstOrNull { it.id == profileId } ?: return@withLock
        val updatedPostings = target.postings.map { it.copy(isCurrent = it.id == postingId) }
        val updatedProfile = target.copy(
          postings = updatedPostings,
          updatedAtEpochMs = System.currentTimeMillis(),
        ).withSyncedPostings()
        val updatedList = _profiles.value.map { if (it.id == profileId) updatedProfile else it }
        persistSnapshot(updatedList, _groups.value, _ownerCard.value)
        _profiles.value = updatedList
      }
    }

  override suspend fun addIntroduction(profileId: String, intro: IntroductionRecord): Unit =
    withContext(ioDispatcher) {
      mutex.withLock {
        val trimmedName = intro.introducerName.trim()
        require(trimmedName.isNotEmpty()) { "Introducer name must not be blank" }
        val target = _profiles.value.firstOrNull { it.id == profileId } ?: return@withLock
        val cleaned = intro.copy(
          introducerName = trimmedName,
          date = intro.date.trim(),
          contextNote = intro.contextNote.trim(),
        )
        val updatedProfile = target.copy(
          introductions = target.introductions + cleaned,
          updatedAtEpochMs = System.currentTimeMillis(),
        )
        val updatedList = _profiles.value.map { if (it.id == profileId) updatedProfile else it }
        persistSnapshot(updatedList, _groups.value, _ownerCard.value)
        _profiles.value = updatedList
      }
    }

  override suspend fun deleteIntroduction(profileId: String, introId: String): Unit =
    withContext(ioDispatcher) {
      mutex.withLock {
        val target = _profiles.value.firstOrNull { it.id == profileId } ?: return@withLock
        val remaining = target.introductions.filterNot { it.id == introId }
        if (remaining.size == target.introductions.size) return@withLock
        val updatedProfile = target.copy(
          introductions = remaining,
          updatedAtEpochMs = System.currentTimeMillis(),
        )
        val updatedList = _profiles.value.map { if (it.id == profileId) updatedProfile else it }
        persistSnapshot(updatedList, _groups.value, _ownerCard.value)
        _profiles.value = updatedList
      }
    }

  private fun normalizeProfile(
    profile: PersonProfile,
    existingProfiles: List<PersonProfile>,
  ): PersonProfile {
    val trimmedName = profile.name.trim()
    require(trimmedName.isNotEmpty()) { "Name must not be blank" }
    val trimmedCustomCategory = profile.customCategory?.trim()?.takeIf { it.isNotEmpty() }
    val matchedBuiltIn = trimmedCustomCategory?.let { PersonCategory.fromLabel(it) } ?: profile.category
    val canonicalCustom = if (matchedBuiltIn != null) {
      null
    } else {
      trimmedCustomCategory?.let { raw ->
        _customCategories.value.firstOrNull { it.equals(raw, ignoreCase = true) } ?: raw
      }
    }
    val migrated = profile.migrateLegacyTrainingFieldsToOtherDetails()
    val normalizedPhones = migrated.resolvedPhones()
    val normalizedEmails = migrated.resolvedEmails()
    return migrated.copy(
      name = trimmedName,
      phone = normalizedPhones.firstOrNull { it.isPrimary }?.value.orEmpty(),
      phones = normalizedPhones,
      category = matchedBuiltIn,
      customCategory = canonicalCustom,
      whereWeMet = migrated.whereWeMet.trim(),
      email = normalizedEmails.firstOrNull { it.isPrimary }?.value.orEmpty(),
      emails = normalizedEmails,
      organisation = migrated.organisation.trim(),
      designation = migrated.designation.trim(),
      service = migrated.service.trim(),
      cadre = migrated.cadre.trim(),
      serviceBatch = migrated.serviceBatch.trim(),
      foundationCourseBatch = "",
      trainingGroup = "",
      otherDetails = migrated.otherDetails.trim(),
      tags = DirectorySearch.normalizeTags(migrated.tags, existingProfiles),
    )
  }

  override suspend fun deleteProfile(id: String): Unit = withContext(ioDispatcher) {
    mutex.withLock {
      val target = _profiles.value.firstOrNull { it.id == id } ?: return@withLock
      val now = clock()
      val memberGroupIds = _groups.value.filter { id in it.memberIds }.map { it.id }
      val trashedEntry = TrashedProfile(
        profile = target,
        deletedAtEpochMs = now,
        expiresAtEpochMs = RecycleBinRetention.expiresAtFor(now),
        groupIds = memberGroupIds,
      )
      val updatedList = _profiles.value.filterNot { it.id == id }
      val updatedGroups = _groups.value.map { group ->
        if (id in group.memberIds) group.copy(memberIds = group.memberIds.filterNot { it == id }) else group
      }
      val updatedTrashed = listOf(trashedEntry) + _trashedProfiles.value.filterNot { it.profile.id == id }
      persistSnapshot(updatedList, updatedGroups, _ownerCard.value, trashedProfiles = updatedTrashed)
      _profiles.value = updatedList
      _groups.value = updatedGroups
      _trashedProfiles.value = updatedTrashed
    }
  }

  override suspend fun restoreProfile(id: String): PersonProfile? = withContext(ioDispatcher) {
    mutex.withLock {
      val trashed = _trashedProfiles.value.firstOrNull { it.profile.id == id } ?: return@withLock null
      val now = clock()
      val restored = trashed.profile.copy(updatedAtEpochMs = now).withSyncedPostings()
      val updatedProfiles = if (_profiles.value.any { it.id == id }) {
        _profiles.value.map { if (it.id == id) restored else it }
      } else {
        _profiles.value + restored
      }
      val groupIdSet = trashed.groupIds.toSet()
      val updatedGroups = _groups.value.map { group ->
        if (group.id in groupIdSet && id !in group.memberIds) {
          group.copy(memberIds = group.memberIds + id)
        } else {
          group
        }
      }
      val updatedCategories = DirectorySearch.normalizeCategoryList(
        _customCategories.value + listOfNotNull(restored.customCategory),
      )
      val updatedTrashed = _trashedProfiles.value.filterNot { it.profile.id == id }
      persistSnapshot(updatedProfiles, updatedGroups, _ownerCard.value, updatedCategories, updatedTrashed)
      _profiles.value = updatedProfiles
      _groups.value = updatedGroups
      _customCategories.value = updatedCategories
      _trashedProfiles.value = updatedTrashed
      restored
    }
  }

  override suspend fun permanentlyDeleteTrashedProfile(id: String): Unit = withContext(ioDispatcher) {
    mutex.withLock {
      val target = _trashedProfiles.value.firstOrNull { it.profile.id == id } ?: return@withLock
      val updatedTrashed = _trashedProfiles.value.filterNot { it.profile.id == id }
      persistSnapshot(_profiles.value, _groups.value, _ownerCard.value, trashedProfiles = updatedTrashed)
      _trashedProfiles.value = updatedTrashed
      target.profile.photoFileName?.let { photo ->
        deletePhotoIfUnreferenced(photo, _profiles.value, updatedTrashed)
      }
    }
  }

  override suspend fun emptyRecycleBin(): Int = withContext(ioDispatcher) {
    mutex.withLock {
      val currentTrashed = _trashedProfiles.value
      if (currentTrashed.isEmpty()) return@withLock 0
      persistSnapshot(_profiles.value, _groups.value, _ownerCard.value, trashedProfiles = emptyList())
      _trashedProfiles.value = emptyList()
      for (item in currentTrashed) {
        item.profile.photoFileName?.let { photo ->
          deletePhotoIfUnreferenced(photo, _profiles.value, emptyList())
        }
      }
      currentTrashed.size
    }
  }

  override suspend fun purgeExpiredRecycleBin(): Int = withContext(ioDispatcher) {
    mutex.withLock {
      val now = clock()
      val (expired, kept) = _trashedProfiles.value.partition { it.isExpired(now) }
      if (expired.isEmpty()) return@withLock 0
      persistSnapshot(_profiles.value, _groups.value, _ownerCard.value, trashedProfiles = kept)
      _trashedProfiles.value = kept
      for (item in expired) {
        item.profile.photoFileName?.let { photo ->
          deletePhotoIfUnreferenced(photo, _profiles.value, kept)
        }
      }
      expired.size
    }
  }

  override suspend fun toggleFavourite(id: String): Unit = withContext(ioDispatcher) {
    mutex.withLock {
      val target = _profiles.value.firstOrNull { it.id == id } ?: return@withLock
      val updated = target.copy(
        isFavourite = !target.isFavourite,
        updatedAtEpochMs = System.currentTimeMillis(),
      )
      val updatedList = _profiles.value.map { if (it.id == id) updated else it }
      persistSnapshot(updatedList, _groups.value, _ownerCard.value)
      _profiles.value = updatedList
    }
  }

  override suspend fun createGroup(name: String): ContactGroup = withContext(ioDispatcher) {
    mutex.withLock {
      val trimmed = name.trim()
      require(trimmed.isNotEmpty()) { "Group name must not be blank" }
      require(_groups.value.none { it.name.equals(trimmed, ignoreCase = true) }) {
        "A group named '$trimmed' already exists"
      }
      val group = ContactGroup(
        id = UUID.randomUUID().toString(),
        name = trimmed,
        memberIds = emptyList(),
        createdAtEpochMs = System.currentTimeMillis(),
      )
      val updatedGroups = _groups.value + group
      persistSnapshot(_profiles.value, updatedGroups, _ownerCard.value)
      _groups.value = updatedGroups
      group
    }
  }

  override suspend fun renameGroup(groupId: String, newName: String): Unit = withContext(ioDispatcher) {
    mutex.withLock {
      val trimmed = newName.trim()
      require(trimmed.isNotEmpty()) { "Group name must not be blank" }
      require(_groups.value.none { it.id != groupId && it.name.equals(trimmed, ignoreCase = true) }) {
        "A group named '$trimmed' already exists"
      }
      val updatedGroups = _groups.value.map {
        if (it.id == groupId) it.copy(name = trimmed) else it
      }
      persistSnapshot(_profiles.value, updatedGroups, _ownerCard.value)
      _groups.value = updatedGroups
    }
  }

  override suspend fun deleteGroup(groupId: String): Unit = withContext(ioDispatcher) {
    mutex.withLock {
      val updatedGroups = _groups.value.filterNot { it.id == groupId }
      persistSnapshot(_profiles.value, updatedGroups, _ownerCard.value)
      _groups.value = updatedGroups
    }
  }

  override suspend fun setGroupMembers(groupId: String, memberIds: List<String>): Unit =
    withContext(ioDispatcher) {
      mutex.withLock {
        val validIds = _profiles.value.map { it.id }.toSet()
        val cleanedMembers = memberIds.filter { it in validIds }.distinct()
        val updatedGroups = _groups.value.map {
          if (it.id == groupId) it.copy(memberIds = cleanedMembers) else it
        }
        persistSnapshot(_profiles.value, updatedGroups, _ownerCard.value)
        _groups.value = updatedGroups
      }
    }

  override suspend fun saveOwnerCard(card: OwnerCard): Unit = withContext(ioDispatcher) {
    mutex.withLock {
      val cleaned = card.copy(
        name = card.name.trim(),
        phone = card.phone.trim(),
        email = card.email.trim(),
        organisation = card.organisation.trim(),
        designation = card.designation.trim(),
        service = card.service.trim(),
        cadre = card.cadre.trim(),
        serviceBatch = card.serviceBatch.trim(),
        foundationCourseBatch = card.foundationCourseBatch.trim(),
        trainingGroup = card.trainingGroup.trim(),
      )
      persistSnapshot(_profiles.value, _groups.value, cleaned)
      _ownerCard.value = cleaned
    }
  }

  override suspend fun loadPhotoBytes(photoFileName: String): ByteArray? = withContext(ioDispatcher) {
    val file = safePhotoFile(photoFileName) ?: return@withContext null
    if (!file.exists()) return@withContext null
    runCatching { crypto.decrypt(file.readBytes()) }.getOrNull()
  }

  override suspend fun exportBackup(password: String): ByteArray = withContext(ioDispatcher) {
    val snapshot = mutex.withLock {
      val currentProfiles = _profiles.value
      val currentTrashed = _trashedProfiles.value
      val capturedPhotos = linkedMapOf<String, ByteArray>()
      for (profile in currentProfiles + currentTrashed.map { it.profile }) {
        val photoName = profile.photoFileName ?: continue
        if (photoName in capturedPhotos) continue
        val file = safePhotoFile(photoName)
          ?: throw IllegalStateException("Invalid photo filename '$photoName' for ${profile.name}")
        if (!file.exists()) {
          throw IllegalStateException("Missing photo '$photoName' for ${profile.name}")
        }
        val decrypted = runCatching { crypto.decrypt(file.readBytes()) }.getOrElse { err ->
          throw IllegalStateException("Unreadable photo '$photoName' for ${profile.name}", err)
        }
        if (decrypted.isEmpty()) {
          throw IllegalStateException("Empty photo '$photoName' for ${profile.name}")
        }
        capturedPhotos[photoName] = decrypted
      }
      ExportSnapshot(
        profiles = currentProfiles,
        groups = _groups.value,
        ownerCard = _ownerCard.value,
        customCategories = _customCategories.value,
        trashedProfiles = currentTrashed,
        photos = capturedPhotos,
      )
    }

    val manifest = BackupManifest(
      schemaVersion = DirectorySnapshot.CURRENT_SCHEMA_VERSION,
      createdAtEpochMs = System.currentTimeMillis(),
      profiles = snapshot.profiles,
      groups = snapshot.groups,
      ownerCard = snapshot.ownerCard,
      customCategories = snapshot.customCategories,
      trashedProfiles = snapshot.trashedProfiles,
    )
    val zipBytes = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zip ->
        zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
        zip.write(json.encodeToString(manifest).encodeToByteArray())
        zip.closeEntry()

        for ((photoName, photoBytes) in snapshot.photos) {
          zip.putNextEntry(ZipEntry("$PHOTOS_PREFIX$photoName"))
          zip.write(photoBytes)
          zip.closeEntry()
        }
      }
      baos.toByteArray()
    }
    BackupCrypto.encrypt(zipBytes, password)
  }

  override suspend fun inspectBackup(encryptedBytes: ByteArray, password: String): BackupPreview =
    withContext(ioDispatcher) {
      require(encryptedBytes.size <= BackupLimits.MAX_ENCRYPTED_BACKUP_BYTES) {
        "Backup file exceeds the maximum allowed size (${BackupLimits.MAX_ENCRYPTED_BACKUP_BYTES / (1024 * 1024)} MB)."
      }
      val zipBytes = BackupCrypto.decrypt(encryptedBytes, password)
      var manifestJson: String? = null
      val photos = mutableMapOf<String, ByteArray>()
      var entryCount = 0
      var totalExpandedBytes = 0

      ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
        var entry = zip.nextEntry
        while (entry != null) {
          entryCount++
          require(entryCount <= BackupLimits.MAX_ENTRY_COUNT) {
            "Backup contains too many entries (limit ${BackupLimits.MAX_ENTRY_COUNT})."
          }
          if (!entry.isDirectory) {
            val remainingTotal = (BackupLimits.MAX_TOTAL_EXPANDED_BYTES - totalExpandedBytes).coerceAtLeast(0)
            when {
              entry.name == MANIFEST_ENTRY -> {
                val entryLimit = minOf(BackupLimits.MAX_MANIFEST_ENTRY_BYTES, remainingTotal)
                val entryBytes = BackupLimits.readBounded(zip, entryLimit, "Backup manifest")
                totalExpandedBytes += entryBytes.size
                manifestJson = entryBytes.decodeToString()
              }
              entry.name.startsWith(PHOTOS_PREFIX) -> {
                val photoName = entry.name.removePrefix(PHOTOS_PREFIX)
                require(!photoName.contains('/') && !photoName.contains('\\') && photoName.isNotBlank()) {
                  "Invalid photo entry in backup"
                }
                val entryLimit = minOf(BackupLimits.MAX_PHOTO_ENTRY_BYTES, remainingTotal)
                val entryBytes = BackupLimits.readBounded(zip, entryLimit, "Backup photo '$photoName'")
                totalExpandedBytes += entryBytes.size
                photos[photoName] = entryBytes
              }
              else -> {
                val entryLimit = minOf(BackupLimits.MAX_PHOTO_ENTRY_BYTES, remainingTotal)
                val skipped = BackupLimits.readBounded(zip, entryLimit, "Backup entry '${entry.name}'")
                totalExpandedBytes += skipped.size
              }
            }
          }
          zip.closeEntry()
          entry = zip.nextEntry
        }
      }

      val rawManifest = manifestJson ?: throw IllegalArgumentException("Backup is missing manifest")
      val manifest = json.decodeFromString<BackupManifest>(rawManifest)
      require(manifest.schemaVersion in 1..DirectorySnapshot.CURRENT_SCHEMA_VERSION) {
        "Unsupported backup schema version: ${manifest.schemaVersion}"
      }
      for (profile in manifest.profiles + manifest.trashedProfiles.map { it.profile }) {
        require(profile.name.isNotBlank()) { "Backup contains an invalid profile with blank name" }
        val photoName = profile.photoFileName
        if (photoName != null) {
          val bytes = photos[photoName]
          require(bytes != null && bytes.isNotEmpty()) {
            "Backup is missing photo data for ${profile.name}"
          }
        }
      }

      val validIds = manifest.profiles.map { it.id }.toSet()
      val sanitizedGroups = manifest.groups.map { group ->
        group.copy(memberIds = group.memberIds.filter { it in validIds }.distinct())
      }

      BackupPreview(
        profiles = manifest.profiles.map { it.migrateLegacyTrainingFieldsToOtherDetails().withSyncedPostings() },
        groups = sanitizedGroups,
        ownerCard = manifest.ownerCard,
        photos = photos,
        createdAtEpochMs = manifest.createdAtEpochMs,
        customCategories = DirectorySearch.normalizeCategoryList(
          manifest.customCategories + manifest.profiles.mapNotNull { it.customCategory },
        ),
        trashedProfiles = manifest.trashedProfiles.map {
          it.copy(profile = it.profile.migrateLegacyTrainingFieldsToOtherDetails().withSyncedPostings())
        },
      )
    }

  override suspend fun applyBackup(preview: BackupPreview): Unit = withContext(ioDispatcher) {
    mutex.withLock {
      val oldPhotos = (
        _profiles.value.mapNotNull { it.photoFileName } +
          _trashedProfiles.value.mapNotNull { it.profile.photoFileName }
        ).toSet()
      val stagedByIncomingName = linkedMapOf<String, String>()
      val stagedFiles = mutableListOf<String>()

      try {
        fun stagePhotoIfNeeded(profile: PersonProfile): PersonProfile {
          val synced = profile.withSyncedPostings()
          val incomingPhoto = synced.photoFileName ?: return synced
          val freshName = stagedByIncomingName[incomingPhoto] ?: run {
            val bytes = preview.photos[incomingPhoto]
              ?: throw IllegalStateException("Missing photo bytes for $incomingPhoto")
            val generated = "${UUID.randomUUID()}.jpg"
            writeEncryptedPhoto(generated, bytes)
            stagedFiles += generated
            stagedByIncomingName[incomingPhoto] = generated
            generated
          }
          return synced.copy(photoFileName = freshName)
        }

        val candidateProfiles = preview.profiles.map(::stagePhotoIfNeeded)
        val candidateTrashed = preview.trashedProfiles.map {
          it.copy(profile = stagePhotoIfNeeded(it.profile))
        }

        val restoredCategories = DirectorySearch.normalizeCategoryList(
          preview.customCategories + candidateProfiles.mapNotNull { it.customCategory },
        )
        persistSnapshot(
          profiles = candidateProfiles,
          groups = preview.groups,
          ownerCard = preview.ownerCard,
          customCategories = restoredCategories,
          trashedProfiles = candidateTrashed,
        )
        _profiles.value = candidateProfiles
        _groups.value = preview.groups
        _ownerCard.value = preview.ownerCard
        _customCategories.value = restoredCategories
        _trashedProfiles.value = candidateTrashed

        for (obsolete in oldPhotos) {
          deletePhotoFile(obsolete)
        }
      } catch (t: Throwable) {
        for (staged in stagedFiles) {
          deletePhotoFile(staged)
        }
        throw t
      }
    }
  }

  override suspend fun applyMergeRestore(
    preview: BackupPreview,
    keepDuplicateIds: Set<String>,
  ): MergeOutcome = withContext(ioDispatcher) {
    mutex.withLock {
      val outcome = RestoreMerger.computeMergeOutcome(
        localProfiles = _profiles.value,
        localGroups = _groups.value,
        localOwnerCard = _ownerCard.value,
        backupPreview = preview,
        keepDuplicateIds = keepDuplicateIds,
        localCustomCategories = _customCategories.value,
      )

      val stagedByIncomingName = linkedMapOf<String, String>()
      val stagedByProfileId = linkedMapOf<String, String>()
      val stagedFiles = mutableListOf<String>()
      try {
        for ((profileId, incomingPhotoName) in outcome.photoAssignmentsByProfileId) {
          val stagedName = stagedByIncomingName[incomingPhotoName] ?: run {
            val bytes = outcome.photosToWrite[incomingPhotoName]
              ?: throw IllegalStateException("Missing staged photo bytes for $incomingPhotoName")
            val generated = "${UUID.randomUUID()}.jpg"
            writeEncryptedPhoto(generated, bytes)
            stagedFiles += generated
            stagedByIncomingName[incomingPhotoName] = generated
            generated
          }
          stagedByProfileId[profileId] = stagedName
        }

        val candidateProfiles = outcome.mergedProfiles.map { profile ->
          val assigned = stagedByProfileId[profile.id]
          if (assigned != null) profile.copy(photoFileName = assigned) else profile
        }

        persistSnapshot(
          candidateProfiles,
          outcome.mergedGroups,
          outcome.mergedOwnerCard,
          outcome.mergedCustomCategories,
        )
        _profiles.value = candidateProfiles
        _groups.value = outcome.mergedGroups
        _ownerCard.value = outcome.mergedOwnerCard
        _customCategories.value = outcome.mergedCustomCategories
        outcome.copy(mergedProfiles = candidateProfiles)
      } catch (t: Throwable) {
        for (staged in stagedFiles) {
          deletePhotoFile(staged)
        }
        throw t
      }
    }
  }

  override suspend fun createPreImportSafetyBackup(): File = withContext(ioDispatcher) {
    safetyBackupHook?.invoke()
    val snapshot = mutex.withLock {
      val currentProfiles = _profiles.value
      val capturedPhotos = linkedMapOf<String, ByteArray>()
      for (profile in currentProfiles) {
        val photoName = profile.photoFileName ?: continue
        if (photoName in capturedPhotos) continue
        val file = safePhotoFile(photoName) ?: continue
        if (file.exists()) {
          val decrypted = runCatching { crypto.decrypt(file.readBytes()) }.getOrNull()
          if (decrypted != null && decrypted.isNotEmpty()) {
            capturedPhotos[photoName] = decrypted
          }
        }
      }
      ExportSnapshot(
        profiles = currentProfiles,
        groups = _groups.value,
        ownerCard = _ownerCard.value,
        customCategories = _customCategories.value,
        trashedProfiles = _trashedProfiles.value,
        photos = capturedPhotos,
      )
    }

    val now = System.currentTimeMillis()
    val manifest = BackupManifest(
      schemaVersion = DirectorySnapshot.CURRENT_SCHEMA_VERSION,
      createdAtEpochMs = now,
      profiles = snapshot.profiles,
      groups = snapshot.groups,
      ownerCard = snapshot.ownerCard,
      customCategories = snapshot.customCategories,
      trashedProfiles = snapshot.trashedProfiles,
    )
    val zipBytes = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zip ->
        zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
        zip.write(json.encodeToString(manifest).encodeToByteArray())
        zip.closeEntry()
        for ((photoName, photoBytes) in snapshot.photos) {
          zip.putNextEntry(ZipEntry("$PHOTOS_PREFIX$photoName"))
          zip.write(photoBytes)
          zip.closeEntry()
        }
      }
      baos.toByteArray()
    }

    val safetyDir = File(filesDir, "safety_backups")
    if (!safetyDir.exists() && !safetyDir.mkdirs()) {
      throw IOException("Could not create safety backup directory.")
    }
    val target = File(safetyDir, "pre_import_$now.enc")
    val tmp = File(safetyDir, "pre_import_$now.enc.tmp")
    val encrypted = crypto.encrypt(zipBytes)
    atomicWriteFile(target = target, tmp = tmp, bytes = encrypted)

    // Verify safety backup exists and decrypts validly before proceeding.
    if (!target.exists() || target.length() <= 0L) {
      throw IOException("Safety backup verification failed: file is missing or empty.")
    }
    val verifiedZip = runCatching { crypto.decrypt(target.readBytes()) }.getOrElse { err ->
      throw IOException("Safety backup verification failed: could not decrypt backup.", err)
    }
    var foundManifest = false
    ZipInputStream(ByteArrayInputStream(verifiedZip)).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        if (entry.name == MANIFEST_ENTRY) {
          foundManifest = true
          break
        }
        entry = zis.nextEntry
      }
    }
    if (!foundManifest) {
      throw IOException("Safety backup verification failed: manifest missing.")
    }
    target
  }

  override suspend fun commitRosterImportBatch(
    operations: List<RosterCommitOperation>,
    addToGroupId: String?,
    createGroupName: String?,
    safetyBackupPath: String?,
    photoCompressor: (File) -> ByteArray?,
    onProgress: (Int, Int) -> Unit,
  ): RosterCommitResult = withContext(ioDispatcher) {
    mutex.withLock {
      if (operations.isEmpty()) {
        return@withLock RosterCommitResult(
          addedCount = 0,
          updatedCount = 0,
          importedProfileIds = emptyList(),
          photosImportedCount = 0,
          existingPhotosPreservedCount = 0,
          photosUnavailableCount = 0,
          failedCount = 0,
          issueMessages = emptyList(),
          safetyBackupPath = safetyBackupPath,
        )
      }

      val stagedFiles = mutableListOf<String>()
      val obsoletePhotos = mutableListOf<String>()
      val running = _profiles.value.toMutableList()
      val importedIds = mutableListOf<String>()
      val issueMessages = mutableListOf<String>()
      var addedCount = 0
      var updatedCount = 0
      var photosImportedCount = 0
      var existingPhotosPreservedCount = 0
      var photosUnavailableCount = 0
      val now = System.currentTimeMillis()

      try {
        operations.forEachIndexed { idx, op ->
          onProgress(idx + 1, operations.size)

          val existingIndex = op.existingProfileId?.let { id -> running.indexOfFirst { it.id == id } } ?: -1
          val existing = if (existingIndex >= 0) running[existingIndex] else null
          val oldPhoto = existing?.photoFileName

          var finalPhotoFileName = oldPhoto
          val photoFile = op.photoFileToImport
          if (photoFile != null) {
            val shouldWrite = oldPhoto.isNullOrBlank() || op.replaceExistingPhoto
            if (shouldWrite) {
              val compressed = runCatching { photoCompressor(photoFile) }.getOrNull()
              if (compressed != null && compressed.isNotEmpty()) {
                val generated = "${UUID.randomUUID()}.jpg"
                writeEncryptedPhoto(generated, compressed)
                stagedFiles += generated
                finalPhotoFileName = generated
                photosImportedCount++
                if (!oldPhoto.isNullOrBlank() && oldPhoto != generated) {
                  obsoletePhotos += oldPhoto
                }
              } else {
                photosUnavailableCount++
                issueMessages += "Could not process photo for row ${op.rowKey}; contact details imported without photo."
              }
            } else {
              existingPhotosPreservedCount++
            }
          } else if (!oldPhoto.isNullOrBlank()) {
            existingPhotosPreservedCount++
          } else {
            photosUnavailableCount++
          }

          val normalized = normalizeProfile(
            profile = op.profile.copy(
              id = existing?.id ?: op.profile.id,
              photoFileName = finalPhotoFileName,
              postings = existing?.postings ?: op.profile.postings,
              introductions = existing?.introductions ?: op.profile.introductions,
              isFavourite = existing?.isFavourite ?: op.profile.isFavourite,
              createdAtEpochMs = existing?.createdAtEpochMs ?: (now + idx),
              updatedAtEpochMs = now + idx,
            ),
            existingProfiles = running.filterNot { it.id == (existing?.id ?: op.profile.id) },
          ).withSyncedPostings()

          if (existing != null && existingIndex >= 0) {
            running[existingIndex] = normalized
            updatedCount++
          } else {
            running += normalized
            addedCount++
          }
          importedIds += normalized.id
        }

        val updatedCategories = DirectorySearch.normalizeCategoryList(
          _customCategories.value + running.mapNotNull { it.customCategory },
        )

        var updatedGroups = _groups.value
        val trimmedNewGroup = createGroupName?.trim().orEmpty()
        if (trimmedNewGroup.isNotEmpty()) {
          val existingGroup = updatedGroups.firstOrNull { it.name.equals(trimmedNewGroup, ignoreCase = true) }
          updatedGroups = if (existingGroup != null) {
            updatedGroups.map { g ->
              if (g.id == existingGroup.id) g.copy(memberIds = (g.memberIds + importedIds).distinct()) else g
            }
          } else {
            updatedGroups + ContactGroup(
              id = UUID.randomUUID().toString(),
              name = trimmedNewGroup,
              memberIds = importedIds.distinct(),
              createdAtEpochMs = now,
            )
          }
        } else if (!addToGroupId.isNullOrBlank()) {
          updatedGroups = updatedGroups.map { g ->
            if (g.id == addToGroupId) g.copy(memberIds = (g.memberIds + importedIds).distinct()) else g
          }
        }

        persistSnapshot(
          profiles = running,
          groups = updatedGroups,
          ownerCard = _ownerCard.value,
          customCategories = updatedCategories,
        )
        _profiles.value = running
        _groups.value = updatedGroups
        _customCategories.value = updatedCategories

        for (obsolete in obsoletePhotos) {
          deletePhotoFile(obsolete)
        }

        RosterCommitResult(
          addedCount = addedCount,
          updatedCount = updatedCount,
          importedProfileIds = importedIds,
          photosImportedCount = photosImportedCount,
          existingPhotosPreservedCount = existingPhotosPreservedCount,
          photosUnavailableCount = photosUnavailableCount,
          failedCount = 0,
          issueMessages = issueMessages,
          safetyBackupPath = safetyBackupPath,
        )
      } catch (t: Throwable) {
        for (staged in stagedFiles) {
          deletePhotoFile(staged)
        }
        throw t
      }
    }
  }

  private fun persistSnapshot(
    profiles: List<PersonProfile>,
    groups: List<ContactGroup>,
    ownerCard: OwnerCard,
    customCategories: List<String> = _customCategories.value,
    trashedProfiles: List<TrashedProfile> = _trashedProfiles.value,
  ) {
    beforeSnapshotPersistHook?.invoke()
    if (!filesDir.exists()) filesDir.mkdirs()
    val snapshot = DirectorySnapshot(
      schemaVersion = DirectorySnapshot.CURRENT_SCHEMA_VERSION,
      profiles = profiles,
      groups = groups,
      ownerCard = ownerCard,
      customCategories = customCategories,
      trashedProfiles = trashedProfiles,
    )
    val encrypted = crypto.encrypt(json.encodeToString(snapshot).encodeToByteArray())
    val tmpFile = File(filesDir, "nexus_directory.enc.tmp")
    atomicWriteFile(
      target = directoryFile,
      tmp = tmpFile,
      bytes = encrypted,
      afterWriteHook = afterSnapshotWriteHook,
    )
  }

  private fun writeEncryptedPhoto(photoFileName: String, bytes: ByteArray) {
    if (!photosDir.exists()) photosDir.mkdirs()
    val target = safePhotoFile(photoFileName)
      ?: throw IllegalArgumentException("Invalid photo file name")
    val tmp = File(photosDir, "$photoFileName.tmp")
    atomicWriteFile(target = target, tmp = tmp, bytes = crypto.encrypt(bytes))
  }

  private fun atomicWriteFile(
    target: File,
    tmp: File,
    bytes: ByteArray,
    afterWriteHook: (() -> Unit)? = null,
  ) {
    try {
      FileOutputStream(tmp).use { out ->
        out.write(bytes)
        out.flush()
        out.fd.sync()
      }
      afterWriteHook?.invoke()
      if (!commitRenamer(tmp, target)) {
        throw IOException("Failed to atomically commit ${target.name}")
      }
    } catch (t: Throwable) {
      runCatching { tmp.delete() }
      throw t
    }
  }

  private fun deletePhotoIfUnreferenced(
    photoFileName: String,
    activeProfiles: List<PersonProfile>,
    trashedProfiles: List<TrashedProfile>,
  ) {
    val stillReferenced = activeProfiles.any { it.photoFileName == photoFileName } ||
      trashedProfiles.any { it.profile.photoFileName == photoFileName }
    if (!stillReferenced) {
      deletePhotoFile(photoFileName)
    }
  }

  private fun deletePhotoFile(photoFileName: String) {
    safePhotoFile(photoFileName)?.delete()
  }

  private fun safePhotoFile(photoFileName: String): File? {
    if (photoFileName.isBlank() || photoFileName.contains('/') || photoFileName.contains('\\')) {
      return null
    }
    return File(photosDir, photoFileName)
  }

  companion object {
    private const val MANIFEST_ENTRY = "manifest.json"
    private const val PHOTOS_PREFIX = "photos/"
  }
}
