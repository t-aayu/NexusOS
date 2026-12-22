package com.nexus.prm.data

import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecycleBinTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private class TestXorCrypto : LocalStorageCrypto {
    override fun encrypt(plaintext: ByteArray): ByteArray =
      ByteArray(plaintext.size) { i -> (plaintext[i].toInt() xor 0x5A).toByte() }

    override fun decrypt(ciphertext: ByteArray): ByteArray =
      ByteArray(ciphertext.size) { i -> (ciphertext[i].toInt() xor 0x5A).toByte() }
  }

  private fun newRepo(dir: File = tempFolder.newFolder(), nowMs: AtomicLong): LocalDirectoryRepository =
    LocalDirectoryRepository(
      filesDir = dir,
      crypto = TestXorCrypto(),
      clock = { nowMs.get() },
    )

  @Test
  fun deleteAndRestore_preservesProfilePhotoAndGroupMemberships() = runTest {
    val dir = tempFolder.newFolder()
    val nowMs = AtomicLong(1_700_000_000_000L)
    val repo = newRepo(dir, nowMs)
    val photoBytes = byteArrayOf(11, 22, 33, 44)

    val saved = repo.saveProfile(
      profile = PersonProfile(id = "p1", name = "Aarav Sharma", phone = "9876543210"),
      pendingPhotoBytes = photoBytes,
    )
    val groupKept = repo.createGroup("Syndicate")
    val groupDeleted = repo.createGroup("Temporary")
    repo.setGroupMembers(groupKept.id, listOf(saved.id))
    repo.setGroupMembers(groupDeleted.id, listOf(saved.id))

    repo.deleteProfile(saved.id)

    assertTrue(repo.profiles.value.isEmpty())
    assertEquals(1, repo.trashedProfiles.value.size)
    val trashed = repo.trashedProfiles.value.first()
    assertEquals(saved.id, trashed.profile.id)
    assertEquals(nowMs.get(), trashed.deletedAtEpochMs)
    assertEquals(nowMs.get() + RecycleBinRetention.RETENTION_MILLIS, trashed.expiresAtEpochMs)
    assertEquals(listOf(groupKept.id, groupDeleted.id), trashed.groupIds)
    assertTrue(repo.groups.value.all { saved.id !in it.memberIds })
    assertArrayEquals(photoBytes, repo.loadPhotoBytes(saved.photoFileName!!))

    // Delete one group while profile is in recycle bin
    repo.deleteGroup(groupDeleted.id)

    // Restore after 100 days
    nowMs.addAndGet(100L * RecycleBinRetention.MILLIS_PER_DAY)
    val restored = repo.restoreProfile(saved.id)
    assertNotNull(restored)
    assertEquals(1, repo.profiles.value.size)
    assertTrue(repo.trashedProfiles.value.isEmpty())
    assertArrayEquals(photoBytes, repo.loadPhotoBytes(saved.photoFileName!!))
    val keptGroupAfter = repo.groups.value.first { it.id == groupKept.id }
    assertTrue(saved.id in keptGroupAfter.memberIds)
  }

  @Test
  fun oneYearTimeline_keepsBefore365DaysAndPurgesAt365Days() = runTest {
    val dir = tempFolder.newFolder()
    val startMs = 1_700_000_000_000L
    val nowMs = AtomicLong(startMs)
    val repo = newRepo(dir, nowMs)
    val photoBytes = byteArrayOf(7, 8, 9)

    val saved = repo.saveProfile(
      profile = PersonProfile(id = "p-expire", name = "Kavya Nair"),
      pendingPhotoBytes = photoBytes,
    )
    repo.deleteProfile(saved.id)

    // Just before 365 days: still present
    nowMs.set(startMs + RecycleBinRetention.RETENTION_MILLIS - 60_000L)
    assertEquals(0, repo.purgeExpiredRecycleBin())
    assertEquals(1, repo.trashedProfiles.value.size)
    assertEquals(1, repo.trashedProfiles.value.first().remainingDays(nowMs.get()))
    assertFalse(repo.trashedProfiles.value.first().isExpired(nowMs.get()))

    // At exactly 365 days: purged on repository reload
    nowMs.set(startMs + RecycleBinRetention.RETENTION_MILLIS)
    val reopened = newRepo(dir, nowMs)
    assertTrue(reopened.trashedProfiles.value.isEmpty())
    assertNull(reopened.loadPhotoBytes(saved.photoFileName!!))
  }

  @Test
  fun permanentlyDeleteAndEmptyBin_removeItemsAndPhotos() = runTest {
    val dir = tempFolder.newFolder()
    val nowMs = AtomicLong(1_700_000_000_000L)
    val repo = newRepo(dir, nowMs)

    val p1 = repo.saveProfile(
      PersonProfile(id = "p1", name = "One"),
      pendingPhotoBytes = byteArrayOf(1, 2),
    )
    val p2 = repo.saveProfile(
      PersonProfile(id = "p2", name = "Two"),
      pendingPhotoBytes = byteArrayOf(3, 4),
    )
    val p3 = repo.saveProfile(
      PersonProfile(id = "p3", name = "Three"),
      pendingPhotoBytes = byteArrayOf(5, 6),
    )

    repo.deleteProfile(p1.id)
    repo.deleteProfile(p2.id)
    repo.deleteProfile(p3.id)
    assertEquals(3, repo.trashedProfiles.value.size)

    repo.permanentlyDeleteTrashedProfile(p1.id)
    assertEquals(2, repo.trashedProfiles.value.size)
    assertNull(repo.loadPhotoBytes(p1.photoFileName!!))
    assertNotNull(repo.loadPhotoBytes(p2.photoFileName!!))

    val emptied = repo.emptyRecycleBin()
    assertEquals(2, emptied)
    assertTrue(repo.trashedProfiles.value.isEmpty())
    assertNull(repo.loadPhotoBytes(p2.photoFileName!!))
    assertNull(repo.loadPhotoBytes(p3.photoFileName!!))
  }

  @Test
  fun backupRoundTrip_preservesRecycleBinAndPhotos() = runTest {
    val sourceDir = tempFolder.newFolder("src")
    val targetDir = tempFolder.newFolder("dst")
    val nowMs = AtomicLong(1_700_000_000_000L)
    val sourceRepo = newRepo(sourceDir, nowMs)

    val active = sourceRepo.saveProfile(PersonProfile(id = "a1", name = "Active Person"))
    val deleted = sourceRepo.saveProfile(
      PersonProfile(id = "d1", name = "Deleted Person"),
      pendingPhotoBytes = byteArrayOf(9, 8, 7, 6),
    )
    sourceRepo.deleteProfile(deleted.id)

    val encryptedBackup = sourceRepo.exportBackup("SecretPass123!")
    val targetRepo = newRepo(targetDir, nowMs)
    val preview = targetRepo.inspectBackup(encryptedBackup, "SecretPass123!")
    assertEquals(1, preview.profiles.size)
    assertEquals(1, preview.trashedProfiles.size)

    targetRepo.applyBackup(preview)
    assertEquals(active.id, targetRepo.profiles.value.single().id)
    val restoredTrashed = targetRepo.trashedProfiles.value.single()
    assertEquals(deleted.id, restoredTrashed.profile.id)
    assertArrayEquals(
      byteArrayOf(9, 8, 7, 6),
      targetRepo.loadPhotoBytes(restoredTrashed.profile.photoFileName!!),
    )
  }

  @Test
  fun trashedProfileTimelineHelpers_computeDaysAndFraction() {
    val deletedAt = 1_700_000_000_000L
    val entry = TrashedProfile(
      profile = PersonProfile(id = "p1", name = "Test"),
      deletedAtEpochMs = deletedAt,
      expiresAtEpochMs = RecycleBinRetention.expiresAtFor(deletedAt),
    )

    assertEquals(365, entry.remainingDays(deletedAt))
    assertEquals(1.0f, entry.remainingFraction(deletedAt), 0.0001f)

    val halfway = deletedAt + (RecycleBinRetention.RETENTION_MILLIS / 2L)
    assertEquals(183, entry.remainingDays(halfway))
    assertEquals(0.5f, entry.remainingFraction(halfway), 0.001f)

    val expiredAt = deletedAt + RecycleBinRetention.RETENTION_MILLIS
    assertEquals(0, entry.remainingDays(expiredAt))
    assertEquals(0.0f, entry.remainingFraction(expiredAt), 0.0001f)
  }
}
