package com.nexus.prm.data.export

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.nexus.prm.data.LabeledContactValue
import com.nexus.prm.data.PersonProfile
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class ContactWriteRequest(
  val destination: ExportAccountDestination,
  val displayName: String,
  val phones: List<LabeledContactValue>,
  val emails: List<LabeledContactValue>,
  val organisation: String?,
  val designation: String?,
  val notes: String?,
  val photoBytes: ByteArray?,
  val groupId: Long?,
)

data class ContactUpdateRequest(
  val rawContactId: Long,
  val updateDisplayName: String? = null,
  val phonesToAppend: List<LabeledContactValue> = emptyList(),
  val emailsToAppend: List<LabeledContactValue> = emptyList(),
  val updateOrganisation: String? = null,
  val updateDesignation: String? = null,
  val updateNotes: String? = null,
  val photoBytesToWrite: ByteArray? = null,
  val groupIdToAdd: Long? = null,
)

data class ContactWriteResult(
  val rawContactId: Long,
  val contactId: Long?,
  val lookupKey: String?,
  val postWriteVersion: Int,
  val photoWritten: Boolean,
  val photoError: String? = null,
  val groupWarning: String? = null,
)

interface AndroidContactsGateway {
  fun hasReadPermission(): Boolean
  fun hasWritePermission(): Boolean
  fun discoverWritableAccounts(): List<ExportAccountDestination>
  fun readAllRawContacts(): List<ExistingAndroidRawContact>
  fun readRawContactById(rawContactId: Long): ExistingAndroidRawContact?
  fun readGroupsForAccount(destination: ExportAccountDestination): List<AndroidGroupInfo>
  fun findOrCreateGroup(destination: ExportAccountDestination, title: String): AndroidGroupInfo?
  fun createContact(request: ContactWriteRequest): ContactWriteResult
  fun updateContact(request: ContactUpdateRequest): ContactWriteResult
  fun deleteRawContact(rawContactId: Long): Boolean
}

class AndroidContactsProviderGateway(
  private val context: Context,
) : AndroidContactsGateway {

  override fun hasReadPermission(): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
      PackageManager.PERMISSION_GRANTED

  override fun hasWritePermission(): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) ==
      PackageManager.PERMISSION_GRANTED

  override fun discoverWritableAccounts(): List<ExportAccountDestination> {
    if (!hasReadPermission()) return emptyList()
    val resolver = context.contentResolver
    val seen = linkedMapOf<String, ExportAccountDestination>()

    // Discover existing writable accounts from RawContacts & Groups without requiring GET_ACCOUNTS
    runCatching {
      resolver.query(
        ContactsContract.RawContacts.CONTENT_URI,
        arrayOf(
          ContactsContract.RawContacts.ACCOUNT_NAME,
          ContactsContract.RawContacts.ACCOUNT_TYPE,
          ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY,
        ),
        "${ContactsContract.RawContacts.DELETED} = 0",
        null,
        null,
      )?.use { cursor ->
        val nameCol = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
        val typeCol = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
        val roCol = cursor.getColumnIndex(ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY)
        while (cursor.moveToNext()) {
          val isReadOnly = roCol >= 0 && cursor.getInt(roCol) != 0
          if (isReadOnly) continue
          val accName = if (nameCol >= 0) cursor.getString(nameCol)?.takeIf { it.isNotBlank() } else null
          val accType = if (typeCol >= 0) cursor.getString(typeCol)?.takeIf { it.isNotBlank() } else null
          if (isKnownReadOnlyAccountType(accType)) continue
          val dest = buildDestination(accName, accType)
          seen.putIfAbsent(dest.accountKey, dest)
        }
      }
    }

    runCatching {
      resolver.query(
        ContactsContract.Groups.CONTENT_URI,
        arrayOf(
          ContactsContract.Groups.ACCOUNT_NAME,
          ContactsContract.Groups.ACCOUNT_TYPE,
          ContactsContract.Groups.GROUP_IS_READ_ONLY,
        ),
        "${ContactsContract.Groups.DELETED} = 0",
        null,
        null,
      )?.use { cursor ->
        val nameCol = cursor.getColumnIndex(ContactsContract.Groups.ACCOUNT_NAME)
        val typeCol = cursor.getColumnIndex(ContactsContract.Groups.ACCOUNT_TYPE)
        val roCol = cursor.getColumnIndex(ContactsContract.Groups.GROUP_IS_READ_ONLY)
        while (cursor.moveToNext()) {
          val isReadOnly = roCol >= 0 && cursor.getInt(roCol) != 0
          if (isReadOnly) continue
          val accName = if (nameCol >= 0) cursor.getString(nameCol)?.takeIf { it.isNotBlank() } else null
          val accType = if (typeCol >= 0) cursor.getString(typeCol)?.takeIf { it.isNotBlank() } else null
          if (isKnownReadOnlyAccountType(accType)) continue
          val dest = buildDestination(accName, accType)
          seen.putIfAbsent(dest.accountKey, dest)
        }
      }
    }

    // Always offer device/local storage as a fallback destination (null account_name/account_type)
    val localDest = ExportAccountDestination(
      accountName = null,
      accountType = null,
      displayLabel = "Device (Local contacts)",
      isSyncable = false,
      isLocal = true,
    )
    seen.putIfAbsent(localDest.accountKey, localDest)

    return seen.values.sortedWith(compareBy<ExportAccountDestination> { it.isLocal }.thenBy { it.displayLabel.lowercase() })
  }

  override fun readAllRawContacts(): List<ExistingAndroidRawContact> {
    if (!hasReadPermission()) return emptyList()
    return queryRawContacts(selection = "${ContactsContract.RawContacts.DELETED} = 0", selectionArgs = null)
  }

  override fun readRawContactById(rawContactId: Long): ExistingAndroidRawContact? {
    if (!hasReadPermission()) return null
    return queryRawContacts(
      selection = "${ContactsContract.RawContacts._ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
      selectionArgs = arrayOf(rawContactId.toString()),
    ).firstOrNull()
  }

  private fun queryRawContacts(
    selection: String,
    selectionArgs: Array<String>?,
  ): List<ExistingAndroidRawContact> {
    val resolver = context.contentResolver
    val raws = linkedMapOf<Long, MutableRawContact>()
    val rawCountByContactId = hashMapOf<Long, Int>()

    val rawQuerySucceeded = runCatching {
      resolver.query(
        ContactsContract.RawContacts.CONTENT_URI,
        arrayOf(
          ContactsContract.RawContacts._ID,
          ContactsContract.RawContacts.CONTACT_ID,
          ContactsContract.RawContacts.ACCOUNT_NAME,
          ContactsContract.RawContacts.ACCOUNT_TYPE,
          ContactsContract.RawContacts.VERSION,
          ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY,
        ),
        selection,
        selectionArgs,
        null,
      )?.use { cursor ->
        readRawCursor(cursor, raws, rawCountByContactId)
      }
      true
    }.getOrDefault(false)

    if (!rawQuerySucceeded) {
      // Fallback projection without RAW_CONTACT_IS_READ_ONLY for OEMs that reject that column
      runCatching {
        resolver.query(
          ContactsContract.RawContacts.CONTENT_URI,
          arrayOf(
            ContactsContract.RawContacts._ID,
            ContactsContract.RawContacts.CONTACT_ID,
            ContactsContract.RawContacts.ACCOUNT_NAME,
            ContactsContract.RawContacts.ACCOUNT_TYPE,
            ContactsContract.RawContacts.VERSION,
          ),
          selection,
          selectionArgs,
          null,
        )?.use { cursor ->
          readRawCursor(cursor, raws, rawCountByContactId)
        }
      }
    }

    if (raws.isEmpty()) return emptyList()

    // Lookup keys from Contacts table
    val lookupByContactId = hashMapOf<Long, String>()
    runCatching {
      resolver.query(
        ContactsContract.Contacts.CONTENT_URI,
        arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY),
        null,
        null,
        null,
      )?.use { cursor ->
        val idCol = cursor.getColumnIndex(ContactsContract.Contacts._ID)
        val keyCol = cursor.getColumnIndex(ContactsContract.Contacts.LOOKUP_KEY)
        if (idCol >= 0) {
          while (cursor.moveToNext()) {
            val cid = cursor.getLong(idCol)
            val lk = if (keyCol >= 0) cursor.getString(keyCol) else null
            if (!lk.isNullOrBlank()) lookupByContactId[cid] = lk
          }
        }
      }
    }

    // Query Data table ONLY for the 7 MIME types we need to avoid CursorWindow bloat
    val mimeTypes = arrayOf(
      ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
      ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
      ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
      ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
      ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
      ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE,
      ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE,
    )
    val mimePlaceholders = mimeTypes.joinToString(",") { "?" }
    val dataSelection: String
    val dataArgs: Array<String>
    if (selectionArgs != null && raws.size == 1) {
      dataSelection = "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} IN ($mimePlaceholders)"
      dataArgs = arrayOf(raws.keys.first().toString()) + mimeTypes
    } else {
      dataSelection = "${ContactsContract.Data.MIMETYPE} IN ($mimePlaceholders)"
      dataArgs = mimeTypes
    }

    runCatching {
      resolver.query(
        ContactsContract.Data.CONTENT_URI,
        arrayOf(
          ContactsContract.Data.RAW_CONTACT_ID,
          ContactsContract.Data.MIMETYPE,
          ContactsContract.Data.DATA1,
          ContactsContract.Data.DATA2,
          ContactsContract.Data.DATA3,
          ContactsContract.Data.DATA4,
          ContactsContract.Data.IS_PRIMARY,
          ContactsContract.Data.IS_SUPER_PRIMARY,
          ContactsContract.Data.DATA14,
        ),
        dataSelection,
        dataArgs,
        null,
      )?.use { cursor ->
        val rawCol = cursor.getColumnIndex(ContactsContract.Data.RAW_CONTACT_ID)
        val mimeCol = cursor.getColumnIndex(ContactsContract.Data.MIMETYPE)
        val d1Col = cursor.getColumnIndex(ContactsContract.Data.DATA1)
        val d2Col = cursor.getColumnIndex(ContactsContract.Data.DATA2)
        val d3Col = cursor.getColumnIndex(ContactsContract.Data.DATA3)
        val d4Col = cursor.getColumnIndex(ContactsContract.Data.DATA4)
        val pCol = cursor.getColumnIndex(ContactsContract.Data.IS_PRIMARY)
        val spCol = cursor.getColumnIndex(ContactsContract.Data.IS_SUPER_PRIMARY)
        val d14Col = cursor.getColumnIndex(ContactsContract.Data.DATA14)
        if (rawCol < 0 || mimeCol < 0) return@use

        while (cursor.moveToNext()) {
          runCatching {
            val rawId = cursor.getLong(rawCol)
            val target = raws[rawId] ?: return@runCatching
            val mime = cursor.getString(mimeCol) ?: return@runCatching
            when (mime) {
              ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE -> {
                val dn = if (d1Col >= 0) cursor.getString(d1Col)?.trim().orEmpty() else ""
                if (target.displayName.isEmpty() && dn.isNotEmpty()) target.displayName = dn
              }
              ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> {
                val num = if (d1Col >= 0) cursor.getString(d1Col)?.trim().orEmpty() else ""
                if (num.isNotEmpty()) {
                  val type = if (d2Col >= 0) cursor.getInt(d2Col) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                  val custom = if (d3Col >= 0) cursor.getString(d3Col) else null
                  val isPrimary = (spCol >= 0 && cursor.getInt(spCol) != 0) || (pCol >= 0 && cursor.getInt(pCol) != 0)
                  target.phones += LabeledContactValue(num, mapAndroidPhoneTypeToLabel(type, custom), isPrimary)
                }
              }
              ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE -> {
                val addr = if (d1Col >= 0) cursor.getString(d1Col)?.trim().orEmpty() else ""
                if (addr.isNotEmpty()) {
                  val type = if (d2Col >= 0) cursor.getInt(d2Col) else ContactsContract.CommonDataKinds.Email.TYPE_HOME
                  val custom = if (d3Col >= 0) cursor.getString(d3Col) else null
                  val isPrimary = (spCol >= 0 && cursor.getInt(spCol) != 0) || (pCol >= 0 && cursor.getInt(pCol) != 0)
                  target.emails += LabeledContactValue(addr, mapAndroidEmailTypeToLabel(type, custom), isPrimary)
                }
              }
              ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE -> {
                val company = if (d1Col >= 0) cursor.getString(d1Col)?.trim().orEmpty() else ""
                val title = if (d4Col >= 0) cursor.getString(d4Col)?.trim().orEmpty() else ""
                if (target.organisation.isEmpty() && company.isNotEmpty()) target.organisation = company
                if (target.designation.isEmpty() && title.isNotEmpty()) target.designation = title
              }
              ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE -> {
                val note = if (d1Col >= 0) cursor.getString(d1Col).orEmpty() else ""
                if (target.notes.isEmpty() && note.isNotEmpty()) target.notes = note
              }
              ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE -> {
                val photoFileId = if (d14Col >= 0 && !cursor.isNull(d14Col)) cursor.getLong(d14Col) else 0L
                if (photoFileId > 0L || (d1Col >= 0 && !cursor.isNull(d1Col))) {
                  target.hasPhoto = true
                }
              }
              ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE -> {
                val gid = if (d1Col >= 0) cursor.getString(d1Col)?.toLongOrNull() else null
                if (gid != null) target.groupIds += gid
              }
            }
          }
        }
      }
    }

    return raws.values.map { raw ->
      ExistingAndroidRawContact(
        rawContactId = raw.rawContactId,
        contactId = raw.contactId,
        lookupKey = lookupByContactId[raw.contactId],
        accountName = raw.accountName,
        accountType = raw.accountType,
        version = raw.version,
        isReadOnly = raw.isReadOnly,
        displayName = raw.displayName,
        phones = raw.phones,
        emails = raw.emails,
        organisation = raw.organisation,
        designation = raw.designation,
        notes = raw.notes,
        hasPhoto = raw.hasPhoto,
        groupIds = raw.groupIds,
        linkedRawContactCount = rawCountByContactId[raw.contactId] ?: 1,
      )
    }
  }

  private fun readRawCursor(
    cursor: android.database.Cursor,
    raws: MutableMap<Long, MutableRawContact>,
    rawCountByContactId: MutableMap<Long, Int>,
  ) {
    val idCol = cursor.getColumnIndex(ContactsContract.RawContacts._ID)
    val contactCol = cursor.getColumnIndex(ContactsContract.RawContacts.CONTACT_ID)
    val nameCol = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
    val typeCol = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
    val verCol = cursor.getColumnIndex(ContactsContract.RawContacts.VERSION)
    val roCol = cursor.getColumnIndex(ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY)
    if (idCol < 0) return
    while (cursor.moveToNext()) {
      val rawId = cursor.getLong(idCol)
      val contactId = if (contactCol >= 0) cursor.getLong(contactCol) else 0L
      val accName = if (nameCol >= 0) cursor.getString(nameCol)?.takeIf { it.isNotBlank() } else null
      val accType = if (typeCol >= 0) cursor.getString(typeCol)?.takeIf { it.isNotBlank() } else null
      val version = if (verCol >= 0) cursor.getInt(verCol) else 1
      val readOnly = (roCol >= 0 && cursor.getInt(roCol) != 0) || isKnownReadOnlyAccountType(accType)
      raws[rawId] = MutableRawContact(
        rawContactId = rawId,
        contactId = contactId,
        accountName = accName,
        accountType = accType,
        version = version,
        isReadOnly = readOnly,
      )
      if (contactId > 0L) {
        rawCountByContactId[contactId] = (rawCountByContactId[contactId] ?: 0) + 1
      }
    }
  }

  override fun readGroupsForAccount(destination: ExportAccountDestination): List<AndroidGroupInfo> {
    if (!hasReadPermission()) return emptyList()
    val groups = mutableListOf<AndroidGroupInfo>()
    val (sel, args) = if (destination.accountName == null && destination.accountType == null) {
      "${ContactsContract.Groups.DELETED} = 0 AND ${ContactsContract.Groups.ACCOUNT_NAME} IS NULL AND ${ContactsContract.Groups.ACCOUNT_TYPE} IS NULL" to null
    } else {
      "${ContactsContract.Groups.DELETED} = 0 AND ${ContactsContract.Groups.ACCOUNT_NAME} = ? AND ${ContactsContract.Groups.ACCOUNT_TYPE} = ?" to
        arrayOf(destination.accountName.orEmpty(), destination.accountType.orEmpty())
    }
    runCatching {
      context.contentResolver.query(
        ContactsContract.Groups.CONTENT_URI,
        arrayOf(
          ContactsContract.Groups._ID,
          ContactsContract.Groups.TITLE,
          ContactsContract.Groups.ACCOUNT_NAME,
          ContactsContract.Groups.ACCOUNT_TYPE,
          ContactsContract.Groups.GROUP_IS_READ_ONLY,
        ),
        sel,
        args,
        "${ContactsContract.Groups.TITLE} ASC",
      )?.use { cursor ->
        val idCol = cursor.getColumnIndex(ContactsContract.Groups._ID)
        val titleCol = cursor.getColumnIndex(ContactsContract.Groups.TITLE)
        val roCol = cursor.getColumnIndex(ContactsContract.Groups.GROUP_IS_READ_ONLY)
        while (cursor.moveToNext()) {
          if (roCol >= 0 && cursor.getInt(roCol) != 0) continue
          val title = cursor.getString(titleCol)?.trim().orEmpty()
          if (title.isNotEmpty()) {
            groups += AndroidGroupInfo(
              groupId = cursor.getLong(idCol),
              title = title,
              accountName = destination.accountName,
              accountType = destination.accountType,
            )
          }
        }
      }
    }
    return groups.distinctBy { it.title.lowercase() }
  }

  override fun findOrCreateGroup(destination: ExportAccountDestination, title: String): AndroidGroupInfo? {
    if (!hasWritePermission()) return null
    val trimmed = title.trim()
    if (trimmed.isEmpty()) return null
    val existing = readGroupsForAccount(destination).firstOrNull { it.title.equals(trimmed, ignoreCase = true) }
    if (existing != null) return existing

    return runCatching {
      val ops = ArrayList<ContentProviderOperation>()
      ops.add(
        ContentProviderOperation.newInsert(ContactsContract.Groups.CONTENT_URI)
          .withValue(ContactsContract.Groups.TITLE, trimmed)
          .withValue(ContactsContract.Groups.ACCOUNT_NAME, destination.accountName)
          .withValue(ContactsContract.Groups.ACCOUNT_TYPE, destination.accountType)
          .withValue(ContactsContract.Groups.GROUP_VISIBLE, 1)
          .build(),
      )
      val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
      val uri = results.firstOrNull()?.uri ?: return null
      val id = ContentUris.parseId(uri)
      AndroidGroupInfo(id, trimmed, destination.accountName, destination.accountType)
    }.getOrNull()
  }

  override fun createContact(request: ContactWriteRequest): ContactWriteResult {
    require(hasWritePermission()) { "WRITE_CONTACTS permission is required." }
    val ops = ArrayList<ContentProviderOperation>()

    ops.add(
      ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, request.destination.accountName)
        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, request.destination.accountType)
        .build(),
    )

    ops.add(
      ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, request.displayName)
        .build(),
    )

    for (phone in request.phones) {
      val (type, customLabel) = mapLabelToAndroidPhoneType(phone.label)
      val builder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone.value)
        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, type)
      if (customLabel != null) {
        builder.withValue(ContactsContract.CommonDataKinds.Phone.LABEL, customLabel)
      }
      if (phone.isPrimary) {
        builder.withValue(ContactsContract.Data.IS_PRIMARY, 1)
        builder.withValue(ContactsContract.Data.IS_SUPER_PRIMARY, 1)
      }
      ops.add(builder.build())
    }

    for (email in request.emails) {
      val (type, customLabel) = mapLabelToAndroidEmailType(email.label)
      val builder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
        .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email.value)
        .withValue(ContactsContract.CommonDataKinds.Email.TYPE, type)
      if (customLabel != null) {
        builder.withValue(ContactsContract.CommonDataKinds.Email.LABEL, customLabel)
      }
      if (email.isPrimary) {
        builder.withValue(ContactsContract.Data.IS_PRIMARY, 1)
        builder.withValue(ContactsContract.Data.IS_SUPER_PRIMARY, 1)
      }
      ops.add(builder.build())
    }

    if (!request.organisation.isNullOrBlank() || !request.designation.isNullOrBlank()) {
      ops.add(
        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
          .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
          .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
          .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, request.organisation.orEmpty())
          .withValue(ContactsContract.CommonDataKinds.Organization.TITLE, request.designation.orEmpty())
          .withValue(ContactsContract.CommonDataKinds.Organization.TYPE, ContactsContract.CommonDataKinds.Organization.TYPE_WORK)
          .build(),
      )
    }

    if (!request.notes.isNullOrBlank()) {
      ops.add(
        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
          .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
          .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
          .withValue(ContactsContract.CommonDataKinds.Note.NOTE, request.notes)
          .build(),
      )
    }

    val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
    val rawUri = results.firstOrNull()?.uri ?: error("Contacts Provider did not return a RawContact URI.")
    val rawContactId = ContentUris.parseId(rawUri)

    // Write photo separately in its own bounded Binder transaction so a photo failure never fails the contact
    var photoWritten = false
    var photoError: String? = null
    if (request.photoBytes != null && request.photoBytes.isNotEmpty()) {
      val prepared = downsamplePhotoForContactsProvider(request.photoBytes)
      if (prepared != null) {
        runCatching {
          writePhotoToRawContact(rawContactId, prepared)
          photoWritten = true
        }.onFailure { err ->
          photoError = err.message ?: "Could not write photograph"
        }
      } else {
        photoError = "Could not decode photograph"
      }
    }

    // Group membership added separately so unsupported group assignment never fails contact creation
    var groupWarning: String? = null
    if (request.groupId != null) {
      runCatching {
        addGroupMembership(rawContactId, request.groupId)
      }.onFailure {
        groupWarning = "Group assignment was not supported for this account."
      }
    }

    val verified = readRawContactById(rawContactId)
    return ContactWriteResult(
      rawContactId = rawContactId,
      contactId = verified?.contactId,
      lookupKey = verified?.lookupKey,
      postWriteVersion = verified?.version ?: 1,
      photoWritten = photoWritten,
      photoError = photoError,
      groupWarning = groupWarning,
    )
  }

  override fun updateContact(request: ContactUpdateRequest): ContactWriteResult {
    require(hasWritePermission()) { "WRITE_CONTACTS permission is required." }
    val ops = ArrayList<ContentProviderOperation>()
    val rawIdStr = request.rawContactId.toString()

    if (!request.updateDisplayName.isNullOrBlank()) {
      ops.add(
        ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
          .withSelection(
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(rawIdStr, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE),
          )
          .build(),
      )
      ops.add(
        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
          .withValue(ContactsContract.Data.RAW_CONTACT_ID, request.rawContactId)
          .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
          .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, request.updateDisplayName)
          .build(),
      )
    }

    for (phone in request.phonesToAppend) {
      val (type, customLabel) = mapLabelToAndroidPhoneType(phone.label)
      val builder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
        .withValue(ContactsContract.Data.RAW_CONTACT_ID, request.rawContactId)
        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone.value)
        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, type)
      if (customLabel != null) builder.withValue(ContactsContract.CommonDataKinds.Phone.LABEL, customLabel)
      ops.add(builder.build())
    }

    for (email in request.emailsToAppend) {
      val (type, customLabel) = mapLabelToAndroidEmailType(email.label)
      val builder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
        .withValue(ContactsContract.Data.RAW_CONTACT_ID, request.rawContactId)
        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
        .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email.value)
        .withValue(ContactsContract.CommonDataKinds.Email.TYPE, type)
      if (customLabel != null) builder.withValue(ContactsContract.CommonDataKinds.Email.LABEL, customLabel)
      ops.add(builder.build())
    }

    if (request.updateOrganisation != null || request.updateDesignation != null) {
      ops.add(
        ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
          .withSelection(
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(rawIdStr, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE),
          )
          .build(),
      )
      ops.add(
        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
          .withValue(ContactsContract.Data.RAW_CONTACT_ID, request.rawContactId)
          .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
          .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, request.updateOrganisation.orEmpty())
          .withValue(ContactsContract.CommonDataKinds.Organization.TITLE, request.updateDesignation.orEmpty())
          .withValue(ContactsContract.CommonDataKinds.Organization.TYPE, ContactsContract.CommonDataKinds.Organization.TYPE_WORK)
          .build(),
      )
    }

    if (request.updateNotes != null) {
      ops.add(
        ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
          .withSelection(
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(rawIdStr, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE),
          )
          .build(),
      )
      ops.add(
        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
          .withValue(ContactsContract.Data.RAW_CONTACT_ID, request.rawContactId)
          .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
          .withValue(ContactsContract.CommonDataKinds.Note.NOTE, request.updateNotes)
          .build(),
      )
    }

    if (ops.isNotEmpty()) {
      context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }

    var photoWritten = false
    var photoError: String? = null
    if (request.photoBytesToWrite != null && request.photoBytesToWrite.isNotEmpty()) {
      val prepared = downsamplePhotoForContactsProvider(request.photoBytesToWrite)
      if (prepared != null) {
        runCatching {
          writePhotoToRawContact(request.rawContactId, prepared)
          photoWritten = true
        }.onFailure { err ->
          photoError = err.message ?: "Could not write photograph"
        }
      } else {
        photoError = "Could not decode photograph"
      }
    }

    var groupWarning: String? = null
    if (request.groupIdToAdd != null) {
      runCatching {
        addGroupMembership(request.rawContactId, request.groupIdToAdd)
      }.onFailure {
        groupWarning = "Group assignment was not supported for this account."
      }
    }

    val verified = readRawContactById(request.rawContactId)
    return ContactWriteResult(
      rawContactId = request.rawContactId,
      contactId = verified?.contactId,
      lookupKey = verified?.lookupKey,
      postWriteVersion = verified?.version ?: 1,
      photoWritten = photoWritten,
      photoError = photoError,
      groupWarning = groupWarning,
    )
  }

  override fun deleteRawContact(rawContactId: Long): Boolean {
    if (!hasWritePermission()) return false
    return runCatching {
      val deleted = context.contentResolver.delete(
        ContactsContract.RawContacts.CONTENT_URI,
        "${ContactsContract.RawContacts._ID} = ?",
        arrayOf(rawContactId.toString()),
      )
      deleted > 0
    }.getOrDefault(false)
  }

  private fun writePhotoToRawContact(rawContactId: Long, jpegBytes: ByteArray) {
    val ops = ArrayList<ContentProviderOperation>()
    ops.add(
      ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
        .withSelection(
          "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
          arrayOf(rawContactId.toString(), ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE),
        )
        .build(),
    )
    ops.add(
      ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
        .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
        .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, jpegBytes)
        .build(),
    )
    context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
  }

  private fun addGroupMembership(rawContactId: Long, groupId: Long) {
    val ops = ArrayList<ContentProviderOperation>()
    ops.add(
      ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
        .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
        .withValue(ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID, groupId)
        .build(),
    )
    context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
  }

  private fun downsamplePhotoForContactsProvider(rawBytes: ByteArray): ByteArray? {
    return runCatching {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
      val maxDim = 512
      val maxSide = max(bounds.outWidth, bounds.outHeight)
      var sample = 1
      while (maxSide / sample > maxDim * 2) sample *= 2
      val decoded = BitmapFactory.decodeByteArray(
        rawBytes,
        0,
        rawBytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample },
      ) ?: return null
      val scaled = if (max(decoded.width, decoded.height) > maxDim) {
        val scale = maxDim.toFloat() / max(decoded.width, decoded.height).toFloat()
        Bitmap.createScaledBitmap(
          decoded,
          (decoded.width * scale).roundToInt().coerceAtLeast(1),
          (decoded.height * scale).roundToInt().coerceAtLeast(1),
          true,
        ).also { decoded.recycle() }
      } else {
        decoded
      }
      try {
        ByteArrayOutputStream().use { out ->
          scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
          out.toByteArray()
        }
      } finally {
        scaled.recycle()
      }
    }.getOrNull()
  }

  private fun buildDestination(accountName: String?, accountType: String?): ExportAccountDestination {
    if (accountName == null && accountType == null) {
      return ExportAccountDestination(
        accountName = null,
        accountType = null,
        displayLabel = "Device (Local contacts)",
        isSyncable = false,
        isLocal = true,
      )
    }
    val isGoogle = accountType == "com.google"
    val isLocalType = accountType.orEmpty().contains("local", ignoreCase = true) ||
      accountType.orEmpty().contains("phone", ignoreCase = true) ||
      accountType.orEmpty().contains("device", ignoreCase = true)
    val label = when {
      isGoogle && !accountName.isNullOrBlank() -> "$accountName (Google)"
      !accountName.isNullOrBlank() -> accountName
      else -> accountType ?: "Device"
    }
    return ExportAccountDestination(
      accountName = accountName,
      accountType = accountType,
      displayLabel = label,
      isSyncable = !isLocalType,
      isLocal = isLocalType,
    )
  }

  private fun isKnownReadOnlyAccountType(accountType: String?): Boolean {
    val t = accountType.orEmpty().lowercase()
    return t.contains("whatsapp") || t.contains("telegram") || t.contains("signal") || t.contains("sim")
  }

  private fun mapLabelToAndroidPhoneType(label: String): Pair<Int, String?> = when (label.trim().lowercase()) {
    "mobile" -> ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE to null
    "personal", "home" -> ContactsContract.CommonDataKinds.Phone.TYPE_HOME to null
    "work", "office" -> ContactsContract.CommonDataKinds.Phone.TYPE_WORK to null
    "other" -> ContactsContract.CommonDataKinds.Phone.TYPE_OTHER to null
    "" -> ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE to null
    else -> ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM to label.trim()
  }

  private fun mapLabelToAndroidEmailType(label: String): Pair<Int, String?> = when (label.trim().lowercase()) {
    "personal", "home" -> ContactsContract.CommonDataKinds.Email.TYPE_HOME to null
    "work", "office" -> ContactsContract.CommonDataKinds.Email.TYPE_WORK to null
    "other" -> ContactsContract.CommonDataKinds.Email.TYPE_OTHER to null
    "" -> ContactsContract.CommonDataKinds.Email.TYPE_HOME to null
    else -> ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM to label.trim()
  }

  private fun mapAndroidPhoneTypeToLabel(type: Int, customLabel: String?): String = when (type) {
    ContactsContract.CommonDataKinds.Phone.TYPE_WORK,
    ContactsContract.CommonDataKinds.Phone.TYPE_WORK_MOBILE,
    -> "Office"
    ContactsContract.CommonDataKinds.Phone.TYPE_HOME,
    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
    -> "Personal"
    ContactsContract.CommonDataKinds.Phone.TYPE_OTHER -> "Other"
    ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM -> customLabel?.trim()?.ifEmpty { "Personal" } ?: "Personal"
    else -> "Personal"
  }

  private fun mapAndroidEmailTypeToLabel(type: Int, customLabel: String?): String = when (type) {
    ContactsContract.CommonDataKinds.Email.TYPE_WORK -> "Office"
    ContactsContract.CommonDataKinds.Email.TYPE_HOME -> "Personal"
    ContactsContract.CommonDataKinds.Email.TYPE_OTHER -> "Other"
    ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM -> customLabel?.trim()?.ifEmpty { "Personal" } ?: "Personal"
    else -> "Personal"
  }

  private class MutableRawContact(
    val rawContactId: Long,
    val contactId: Long,
    val accountName: String?,
    val accountType: String?,
    val version: Int,
    val isReadOnly: Boolean,
    var displayName: String = "",
    val phones: MutableList<LabeledContactValue> = mutableListOf(),
    val emails: MutableList<LabeledContactValue> = mutableListOf(),
    var organisation: String = "",
    var designation: String = "",
    var notes: String = "",
    var hasPhoto: Boolean = false,
    val groupIds: MutableSet<Long> = linkedSetOf(),
  )

  companion object {
    fun buildNativeInsertContactIntent(
      profile: PersonProfile,
      displayName: String,
      notes: String?,
    ): Intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
      type = ContactsContract.RawContacts.CONTENT_TYPE
      putExtra(ContactsContract.Intents.Insert.NAME, displayName)
      profile.primaryPhone().takeIf { it.isNotBlank() }?.let {
        putExtra(ContactsContract.Intents.Insert.PHONE, it)
      }
      profile.primaryEmail().takeIf { it.isNotBlank() }?.let {
        putExtra(ContactsContract.Intents.Insert.EMAIL, it)
      }
      profile.organisation.takeIf { it.isNotBlank() }?.let {
        putExtra(ContactsContract.Intents.Insert.COMPANY, it)
      }
      profile.designation.takeIf { it.isNotBlank() }?.let {
        putExtra(ContactsContract.Intents.Insert.JOB_TITLE, it)
      }
      notes?.takeIf { it.isNotBlank() }?.let {
        putExtra(ContactsContract.Intents.Insert.NOTES, it)
      }
    }

    fun openContactInAndroidContacts(context: Context, contactId: Long, lookupKey: String?): Boolean {
      val uri: Uri = if (!lookupKey.isNullOrBlank()) {
        ContactsContract.Contacts.getLookupUri(contactId, lookupKey)
      } else {
        ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
      }
      val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    fun openAndroidContactsApp(context: Context): Boolean {
      val intent = Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }
  }
}
