package com.nexus.prm.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidContactImportTest {
  @get:Rule
  val tempFolder = TemporaryFolder()

  private class InMemoryIgnoreStore(
    initial: AutoImportIgnoreState = AutoImportIgnoreState(),
  ) : AutoImportIgnoreStore {
    private val _state = MutableStateFlow(initial)
    override val state: StateFlow<AutoImportIgnoreState> = _state.asStateFlow()

    override fun ignoreContact(contactId: String, displayName: String) {
      val cur = _state.value
      if (!cur.isContactIgnored(contactId)) {
        _state.value = cur.copy(
          ignoredContacts = cur.ignoredContacts + IgnoredContactEntry(contactId, displayName),
        )
      }
    }

    override fun unignoreContact(contactId: String) {
      val cur = _state.value
      _state.value = cur.copy(
        ignoredContacts = cur.ignoredContacts.filterNot { it.contactId == contactId },
      )
    }

    override fun ignoreNumber(rawNumber: String, contactName: String) {
      val key = AndroidContactImportRules.canonicalPrimaryKey(rawNumber) ?: return
      val cur = _state.value
      if (!cur.isNumberIgnored(rawNumber)) {
        _state.value = cur.copy(
          ignoredNumbers = cur.ignoredNumbers + IgnoredNumberEntry(rawNumber, key, contactName),
        )
      }
    }

    override fun unignoreNumber(canonicalKey: String) {
      val cur = _state.value
      _state.value = cur.copy(
        ignoredNumbers = cur.ignoredNumbers.filterNot { it.canonicalKey == canonicalKey },
      )
    }
  }

  private fun newRepo(): LocalDirectoryRepository =
    LocalDirectoryRepository(
      filesDir = tempFolder.newFolder(),
      crypto = object : LocalStorageCrypto {
        override fun encrypt(plaintext: ByteArray) = plaintext
        override fun decrypt(ciphertext: ByteArray) = ciphertext
      },
    )

  @Test
  fun autoImport_hidesAllMatched_selectsOnlyChosenNewNumbers_andPreservesExistingProfileData() = runTest {
    val repo = newRepo()
    val photoBytes = byteArrayOf(1, 2, 3, 4)
    val existing = repo.saveProfile(
      profile = PersonProfile(
        id = "p-existing",
        name = "Ananya Roy",
        phone = "+91 98765 43210",
        phones = listOf(
          LabeledContactValue("+91 98765 43210", "Office", isPrimary = true),
          LabeledContactValue("9123456789", "Personal", isPrimary = false),
        ),
        whereWeMet = "LBSNAA Mess",
        otherDetails = "Private note",
        tags = listOf("IAS"),
        createdAtEpochMs = 100L,
        updatedAtEpochMs = 100L,
      ),
      pendingPhotoBytes = photoBytes,
    )

    val deviceContacts = listOf(
      // All numbers already in Nexus -> hidden
      DeviceContact(
        contactId = "c-all-known",
        displayName = "Ananya Known",
        phones = listOf("98765 43210", "+91 91234 56789"),
        emails = emptyList(),
      ),
      // 2 known + 2 new -> shows only the 2 new numbers
      DeviceContact(
        contactId = "c-partial",
        displayName = "Ananya Partial",
        phones = listOf("98765 43210", "+91 91234 56789", "+91 99887 76655", "+91 99887 76644"),
        emails = emptyList(),
      ),
    )

    val candidates = AndroidContactImportRules.scanAutoImportCandidates(
      deviceContacts = deviceContacts,
      existingProfiles = repo.profiles.value,
      ignoreState = AutoImportIgnoreState(),
    )
    assertEquals(1, candidates.size)
    val partial = candidates.single()
    assertEquals("c-partial", partial.contact.contactId)
    assertEquals(
      listOf("+91 99887 76655", "+91 99887 76644"),
      partial.eligibleNewPhones.map { it.value },
    )
    assertEquals(existing.id, partial.singleTargetProfile?.id)

    // Select only ONE of the two new numbers and confirm
    val result = AndroidContactImportRules.saveAutoImportSelections(
      candidates = candidates,
      selections = listOf(
        AutoImportSelection(
          contactId = "c-partial",
          selectedPhones = listOf(partial.eligibleNewPhones.first()),
        ),
      ),
      repository = repo,
    )
    assertEquals(0, result.addedCount)
    assertEquals(1, result.updatedCount)

    val updated = repo.getProfile(existing.id)!!
    assertEquals("Ananya Roy", updated.name)
    assertEquals("+91 98765 43210", updated.primaryPhone())
    assertEquals("Office", updated.resolvedPhones().first().label)
    assertEquals("LBSNAA Mess", updated.whereWeMet)
    assertEquals("Private note", updated.otherDetails)
    assertEquals(listOf("IAS"), updated.tags)
    assertEquals(existing.photoFileName, updated.photoFileName)
    assertEquals(3, updated.resolvedPhones().size)
    assertTrue(updated.allPhoneValues().contains("+91 99887 76655"))
    assertFalse(updated.allPhoneValues().contains("+91 99887 76644"))
  }

  @Test
  fun autoImport_ignoresContactAndNumberAcrossRestarts_andUndoRestoresEligibility() = runTest {
    val repo = newRepo()
    val ignoreStore = InMemoryIgnoreStore()

    val deviceContacts = listOf(
      DeviceContact(
        contactId = "c1",
        displayName = "Ignored Contact",
        phones = listOf("+91 80000 11111"),
        emails = emptyList(),
      ),
      DeviceContact(
        contactId = "c2",
        displayName = "Mixed Contact",
        phones = listOf("+91 80000 22222", "+91 80000 33333"),
        emails = emptyList(),
      ),
    )

    ignoreStore.ignoreContact("c1", "Ignored Contact")
    ignoreStore.ignoreNumber("80000 22222", "Mixed Contact")

    // Simulate restart by creating a new store instance with the persisted state
    val restartedStore = InMemoryIgnoreStore(ignoreStore.state.value)
    val afterIgnore = AndroidContactImportRules.scanAutoImportCandidates(
      deviceContacts = deviceContacts,
      existingProfiles = repo.profiles.value,
      ignoreState = restartedStore.state.value,
    )
    assertEquals(1, afterIgnore.size)
    assertEquals("c2", afterIgnore.single().contact.contactId)
    assertEquals(listOf("+91 80000 33333"), afterIgnore.single().eligibleNewPhones.map { it.value })

    // Undo the ignored number -> both numbers on c2 become eligible again
    val key = AndroidContactImportRules.canonicalPrimaryKey("80000 22222")!!
    restartedStore.unignoreNumber(key)
    val afterUndo = AndroidContactImportRules.scanAutoImportCandidates(
      deviceContacts = deviceContacts,
      existingProfiles = repo.profiles.value,
      ignoreState = restartedStore.state.value,
    )
    assertEquals(1, afterUndo.size)
    assertEquals(
      listOf("+91 80000 22222", "+91 80000 33333"),
      afterUndo.single().eligibleNewPhones.map { it.value },
    )
  }

  @Test
  fun autoImport_conflictAcrossMultipleProfiles_andManualClassification() = runTest {
    val repo = newRepo()
    val p1 = repo.saveProfile(PersonProfile(id = "p1", name = "First", phone = "9000011111"))
    val p2 = repo.saveProfile(PersonProfile(id = "p2", name = "Second", phone = "9000022222"))

    val conflictContact = DeviceContact(
      contactId = "c-conflict",
      displayName = "Shared Contact",
      phones = listOf("+91 90000 11111", "+91 90000 22222", "+91 90000 33333"),
      emails = emptyList(),
    )

    val candidates = AndroidContactImportRules.scanAutoImportCandidates(
      deviceContacts = listOf(conflictContact),
      existingProfiles = repo.profiles.value,
      ignoreState = AutoImportIgnoreState(),
    )
    val candidate = candidates.single()
    assertTrue(candidate.isConflict)
    assertEquals(setOf(p1.id, p2.id), candidate.matchedProfiles.map { it.id }.toSet())
    assertEquals(listOf("+91 90000 33333"), candidate.eligibleNewPhones.map { it.value })

    val res = AndroidContactImportRules.saveAutoImportSelections(
      candidates = candidates,
      selections = listOf(
        AutoImportSelection(
          contactId = "c-conflict",
          selectedPhones = candidate.eligibleNewPhones,
          targetProfileId = p2.id,
        ),
      ),
      repository = repo,
    )
    assertEquals(1, res.updatedCount)
    assertTrue(repo.getProfile(p2.id)!!.allPhoneValues().contains("+91 90000 33333"))
    assertEquals(1, repo.getProfile(p1.id)!!.resolvedPhones().size)
  }
}
