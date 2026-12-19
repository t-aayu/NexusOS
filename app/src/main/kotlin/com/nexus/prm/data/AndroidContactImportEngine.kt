package com.nexus.prm.data

import android.content.Context
import com.nexus.prm.callerid.CallerIdMatcher
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

sealed interface ContactImportClassification {
  val contact: DeviceContact

  data class SkipAllMatched(
    override val contact: DeviceContact,
    val matchedProfiles: List<PersonProfile>,
  ) : ContactImportClassification

  data class AddToExisting(
    override val contact: DeviceContact,
    val targetProfile: PersonProfile,
    val missingPhones: List<LabeledContactValue>,
  ) : ContactImportClassification

  data class CreateNew(
    override val contact: DeviceContact,
    val distinctPhones: List<LabeledContactValue>,
  ) : ContactImportClassification

  data class Conflict(
    override val contact: DeviceContact,
    val matchedProfiles: List<PersonProfile>,
    val missingPhones: List<LabeledContactValue>,
  ) : ContactImportClassification
}

@Serializable
data class IgnoredContactEntry(
  val contactId: String,
  val displayName: String,
)

@Serializable
data class IgnoredNumberEntry(
  val rawNumber: String,
  val canonicalKey: String,
  val contactName: String,
)

@Serializable
data class AutoImportIgnoreState(
  val ignoredContacts: List<IgnoredContactEntry> = emptyList(),
  val ignoredNumbers: List<IgnoredNumberEntry> = emptyList(),
) {
  fun isContactIgnored(contactId: String): Boolean =
    ignoredContacts.any { it.contactId == contactId }

  fun isNumberIgnored(rawNumber: String): Boolean {
    val variants = AndroidContactImportRules.canonicalPhoneVariants(rawNumber)
    if (variants.isEmpty()) return false
    return ignoredNumbers.any { entry ->
      entry.canonicalKey in variants ||
        AndroidContactImportRules.canonicalPhoneVariants(entry.rawNumber).any { it in variants }
    }
  }

  val totalCount: Int get() = ignoredContacts.size + ignoredNumbers.size
}

interface AutoImportIgnoreStore {
  val state: StateFlow<AutoImportIgnoreState>
  fun ignoreContact(contactId: String, displayName: String)
  fun unignoreContact(contactId: String)
  fun ignoreNumber(rawNumber: String, contactName: String)
  fun unignoreNumber(canonicalKey: String)
}

class SharedPreferencesAutoImportIgnoreStore(context: Context) : AutoImportIgnoreStore {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  private val _state = MutableStateFlow(load())
  override val state: StateFlow<AutoImportIgnoreState> = _state.asStateFlow()

  private fun load(): AutoImportIgnoreState {
    val raw = prefs.getString(KEY_STATE, null) ?: return AutoImportIgnoreState()
    return runCatching { json.decodeFromString<AutoImportIgnoreState>(raw) }
      .getOrElse { AutoImportIgnoreState() }
  }

  private fun update(transform: (AutoImportIgnoreState) -> AutoImportIgnoreState) {
    val next = transform(_state.value)
    prefs.edit().putString(KEY_STATE, json.encodeToString(next)).apply()
    _state.value = next
  }

  override fun ignoreContact(contactId: String, displayName: String) {
    update { current ->
      if (current.isContactIgnored(contactId)) current
      else current.copy(
        ignoredContacts = current.ignoredContacts + IgnoredContactEntry(contactId, displayName),
      )
    }
  }

  override fun unignoreContact(contactId: String) {
    update { current ->
      current.copy(ignoredContacts = current.ignoredContacts.filterNot { it.contactId == contactId })
    }
  }

  override fun ignoreNumber(rawNumber: String, contactName: String) {
    val key = AndroidContactImportRules.canonicalPrimaryKey(rawNumber) ?: return
    update { current ->
      if (current.isNumberIgnored(rawNumber)) current
      else current.copy(
        ignoredNumbers = current.ignoredNumbers + IgnoredNumberEntry(rawNumber, key, contactName),
      )
    }
  }

  override fun unignoreNumber(canonicalKey: String) {
    update { current ->
      current.copy(ignoredNumbers = current.ignoredNumbers.filterNot { it.canonicalKey == canonicalKey })
    }
  }

  companion object {
    private const val PREFS_NAME = "nexus_auto_import_ignore_prefs"
    private const val KEY_STATE = "ignore_state_json"
  }
}

data class AutoImportCandidate(
  val contact: DeviceContact,
  val eligibleNewPhones: List<LabeledContactValue>,
  val matchedProfiles: List<PersonProfile>,
) {
  val isConflict: Boolean get() = matchedProfiles.size > 1
  val singleTargetProfile: PersonProfile? get() = matchedProfiles.singleOrNull()
}

data class AutoImportSelection(
  val contactId: String,
  val selectedPhones: List<LabeledContactValue>,
  val targetProfileId: String? = null,
)

data class AutoImportSaveResult(
  val addedCount: Int,
  val updatedCount: Int,
  val skippedCount: Int,
)

object AndroidContactImportRules {
  fun canonicalPhoneVariants(raw: String): Set<String> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return emptySet()
    val variants = CallerIdMatcher.canonicalPhoneVariants(trimmed).toMutableSet()
    if (trimmed.startsWith("00")) {
      val digits = DuplicateMatcher.normalizePhone(trimmed)
      if (digits.length > 2) {
        variants += CallerIdMatcher.canonicalPhoneVariants(digits.drop(2))
      }
    }
    return variants
  }

  fun canonicalPrimaryKey(raw: String): String? {
    val variants = canonicalPhoneVariants(raw)
    if (variants.isEmpty()) return null
    return variants.minByOrNull { it.length }
  }

  fun numbersMatch(a: String, b: String): Boolean {
    val variantsA = canonicalPhoneVariants(a)
    if (variantsA.isEmpty()) return false
    val variantsB = canonicalPhoneVariants(b)
    return variantsA.any { it in variantsB }
  }

  fun deduplicatePhones(rawPhones: List<LabeledContactValue>): List<LabeledContactValue> {
    val accepted = mutableListOf<LabeledContactValue>()
    for (entry in rawPhones) {
      val trimmed = entry.value.trim()
      if (trimmed.isEmpty() || canonicalPhoneVariants(trimmed).isEmpty()) continue
      if (accepted.none { numbersMatch(it.value, trimmed) }) {
        accepted += entry.copy(
          value = trimmed,
          label = entry.label.trim().ifEmpty { LabeledContactValue.DEFAULT_LABEL },
        )
      }
    }
    if (accepted.isEmpty()) return emptyList()
    val primaryIndex = accepted.indexOfFirst { it.isPrimary }.takeIf { it >= 0 } ?: 0
    return accepted.mapIndexed { idx, entry -> entry.copy(isPrimary = idx == primaryIndex) }
  }

  fun deduplicateEmails(rawEmails: List<LabeledContactValue>): List<LabeledContactValue> =
    PersonProfile.normalizeContactList(
      raw = rawEmails,
      normalizer = DuplicateMatcher::normalizeEmail,
    )

  fun classify(
    contact: DeviceContact,
    existingProfiles: List<PersonProfile>,
  ): ContactImportClassification {
    val distinctPhones = deduplicatePhones(contact.labeledPhones)
    if (distinctPhones.isEmpty()) {
      return ContactImportClassification.CreateNew(contact = contact, distinctPhones = emptyList())
    }

    val missingPhones = mutableListOf<LabeledContactValue>()
    val matchedProfilesById = linkedMapOf<String, PersonProfile>()

    for (phone in distinctPhones) {
      val matches = existingProfiles.filter { profile ->
        profile.allPhoneValues().any { existingPhone -> numbersMatch(existingPhone, phone.value) }
      }
      if (matches.isEmpty()) {
        missingPhones += phone
      } else {
        matches.forEach { matchedProfilesById[it.id] = it }
      }
    }

    val matchedProfiles = matchedProfilesById.values.toList()
    return when {
      missingPhones.isEmpty() -> ContactImportClassification.SkipAllMatched(
        contact = contact,
        matchedProfiles = matchedProfiles,
      )
      matchedProfiles.isEmpty() -> ContactImportClassification.CreateNew(
        contact = contact,
        distinctPhones = distinctPhones,
      )
      matchedProfiles.size == 1 -> ContactImportClassification.AddToExisting(
        contact = contact,
        targetProfile = matchedProfiles.single(),
        missingPhones = missingPhones,
      )
      else -> ContactImportClassification.Conflict(
        contact = contact,
        matchedProfiles = matchedProfiles,
        missingPhones = missingPhones,
      )
    }
  }

  fun scanAutoImportCandidates(
    deviceContacts: List<DeviceContact>,
    existingProfiles: List<PersonProfile>,
    ignoreState: AutoImportIgnoreState,
  ): List<AutoImportCandidate> {
    // Build O(M) phone lookup index once instead of scanning all existingProfiles per device contact
    val profilesByVariant = hashMapOf<String, MutableList<PersonProfile>>()
    for (profile in existingProfiles) {
      for (rawPhone in profile.allPhoneValues()) {
        for (variant in canonicalPhoneVariants(rawPhone)) {
          profilesByVariant.getOrPut(variant) { mutableListOf() }.add(profile)
        }
      }
    }

    val ignoredContactIds = ignoreState.ignoredContacts.mapTo(hashSetOf()) { it.contactId }
    val ignoredNumberVariants = buildSet {
      for (entry in ignoreState.ignoredNumbers) {
        add(entry.canonicalKey)
        addAll(canonicalPhoneVariants(entry.rawNumber))
      }
    }

    val results = mutableListOf<AutoImportCandidate>()
    for (contact in deviceContacts) {
      if (contact.displayName.isBlank()) continue
      if (contact.contactId in ignoredContactIds) continue

      val distinctPhones = deduplicatePhones(contact.labeledPhones)
      if (distinctPhones.isEmpty()) continue

      val matchedProfilesById = linkedMapOf<String, PersonProfile>()
      val newPhones = mutableListOf<LabeledContactValue>()

      for (phone in distinctPhones) {
        val variants = canonicalPhoneVariants(phone.value)
        var matchedAny = false
        for (variant in variants) {
          val matches = profilesByVariant[variant]
          if (!matches.isNullOrEmpty()) {
            matchedAny = true
            for (profile in matches) {
              matchedProfilesById[profile.id] = profile
            }
          }
        }
        if (!matchedAny) {
          if (variants.none { it in ignoredNumberVariants }) {
            newPhones += phone
          }
        }
      }

      if (newPhones.isNotEmpty()) {
        results += AutoImportCandidate(
          contact = contact,
          eligibleNewPhones = newPhones,
          matchedProfiles = matchedProfilesById.values.toList(),
        )
      }
    }
    return results
  }

  /**
   * Fast O(K) filter over already-scanned candidates when the user taps "Don't suggest again"
   * or un-ignores an item, avoiding re-scanning the entire directory on the UI thread.
   */
  fun filterCandidatesByIgnoreState(
    baseCandidates: List<AutoImportCandidate>,
    ignoreState: AutoImportIgnoreState,
  ): List<AutoImportCandidate> {
    if (ignoreState.totalCount == 0) return baseCandidates
    val ignoredContactIds = ignoreState.ignoredContacts.mapTo(hashSetOf()) { it.contactId }
    val ignoredNumberVariants = buildSet {
      for (entry in ignoreState.ignoredNumbers) {
        add(entry.canonicalKey)
        addAll(canonicalPhoneVariants(entry.rawNumber))
      }
    }
    return baseCandidates.mapNotNull { candidate ->
      if (candidate.contact.contactId in ignoredContactIds) return@mapNotNull null
      val remainingPhones = candidate.eligibleNewPhones.filter { phone ->
        canonicalPhoneVariants(phone.value).none { it in ignoredNumberVariants }
      }
      if (remainingPhones.isEmpty()) null else candidate.copy(eligibleNewPhones = remainingPhones)
    }
  }

  fun mergeMissingPhonesIntoProfile(
    existing: PersonProfile,
    missingPhones: List<LabeledContactValue>,
  ): PersonProfile {
    val currentPhones = existing.resolvedPhones()
    val toAdd = deduplicatePhones(missingPhones).filter { candidate ->
      currentPhones.none { numbersMatch(it.value, candidate.value) }
    }.map { it.copy(isPrimary = false) }
    if (toAdd.isEmpty()) return existing

    val combined = PersonProfile.normalizeContactList(
      raw = currentPhones + toAdd,
      normalizer = DuplicateMatcher::normalizePhone,
    )
    return existing.copy(
      phone = combined.firstOrNull { it.isPrimary }?.value ?: existing.phone,
      phones = combined,
    )
  }

  fun buildNewProfile(
    contact: DeviceContact,
    selectedPhones: List<LabeledContactValue> = contact.labeledPhones,
  ): PersonProfile {
    val phones = deduplicatePhones(selectedPhones)
    val emails = deduplicateEmails(contact.labeledEmails)
    val now = System.currentTimeMillis()
    return PersonProfile(
      id = UUID.randomUUID().toString(),
      name = contact.displayName.trim(),
      phone = phones.firstOrNull { it.isPrimary }?.value.orEmpty(),
      phones = phones,
      email = emails.firstOrNull { it.isPrimary }?.value.orEmpty(),
      emails = emails,
      organisation = contact.organisation.trim(),
      designation = contact.designation.trim(),
      createdAtEpochMs = now,
      updatedAtEpochMs = now,
    )
  }

  suspend fun saveAutoImportSelections(
    candidates: List<AutoImportCandidate>,
    selections: List<AutoImportSelection>,
    repository: DirectoryRepository,
    loadPhotoBytes: (String?) -> ByteArray? = { null },
  ): AutoImportSaveResult {
    val candidateById = candidates.associateBy { it.contact.contactId }
    var added = 0
    var updated = 0
    var skipped = 0

    for (selection in selections) {
      val candidate = candidateById[selection.contactId] ?: continue
      val chosenPhones = deduplicatePhones(selection.selectedPhones)
      if (chosenPhones.isEmpty()) {
        skipped++
        continue
      }

      // Recheck against latest repository state before saving.
      val latestProfiles = repository.profiles.value
      val stillMissing = chosenPhones.filter { chosen ->
        latestProfiles.none { profile ->
          profile.allPhoneValues().any { existingPhone -> numbersMatch(existingPhone, chosen.value) }
        }
      }
      if (stillMissing.isEmpty()) {
        skipped++
        continue
      }

      val targetId = selection.targetProfileId ?: candidate.singleTargetProfile?.id
      if (targetId != null) {
        val target = repository.getProfile(targetId)
        if (target == null) {
          skipped++
        } else {
          val merged = mergeMissingPhonesIntoProfile(target, stillMissing)
          if (merged.resolvedPhones() != target.resolvedPhones()) {
            repository.saveProfile(merged)
            updated++
          } else {
            skipped++
          }
        }
      } else {
        val photoBytes = loadPhotoBytes(candidate.contact.photoUriString)
        val newProfile = buildNewProfile(candidate.contact, stillMissing)
        repository.saveProfile(
          profile = newProfile,
          pendingPhotoBytes = photoBytes,
          removePhoto = false,
        )
        added++
      }
    }
    return AutoImportSaveResult(addedCount = added, updatedCount = updated, skippedCount = skipped)
  }
}
