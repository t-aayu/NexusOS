package com.nexus.prm.data

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import com.nexus.prm.callerid.CallerIdMatcher

data class DeviceContact(
  val contactId: String,
  val displayName: String,
  val phones: List<String>,
  val emails: List<String>,
  val labeledPhones: List<LabeledContactValue> = phones.mapIndexed { index, value ->
    LabeledContactValue(
      value = value,
      label = LabeledContactValue.DEFAULT_LABEL,
      isPrimary = index == 0,
    )
  },
  val labeledEmails: List<LabeledContactValue> = emails.mapIndexed { index, value ->
    LabeledContactValue(
      value = value,
      label = LabeledContactValue.DEFAULT_LABEL,
      isPrimary = index == 0,
    )
  },
  val organisation: String = "",
  val designation: String = "",
  val photoUriString: String? = null,
)

object AndroidContactsReader {
  fun readContacts(context: Context): List<DeviceContact> {
    val resolver = context.contentResolver
    val contactsById = linkedMapOf<String, MutableDeviceContact>()

    resolver.query(
      ContactsContract.Contacts.CONTENT_URI,
      arrayOf(
        ContactsContract.Contacts._ID,
        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
        ContactsContract.Contacts.PHOTO_URI,
      ),
      null,
      null,
      "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC",
    )?.use { cursor ->
      val idCol = cursor.getColumnIndex(ContactsContract.Contacts._ID)
      val nameCol = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
      val photoCol = cursor.getColumnIndex(ContactsContract.Contacts.PHOTO_URI)
      while (cursor.moveToNext()) {
        val id = cursor.getString(idCol) ?: continue
        val name = cursor.getString(nameCol)?.trim().orEmpty()
        val photoUri = if (photoCol >= 0) cursor.getString(photoCol)?.trim()?.takeIf { it.isNotEmpty() } else null
        if (name.isNotEmpty()) {
          contactsById[id] = MutableDeviceContact(id = id, name = name, photoUriString = photoUri)
        }
      }
    }

    if (contactsById.isEmpty()) return emptyList()

    resolver.query(
      ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
      arrayOf(
        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
        ContactsContract.CommonDataKinds.Phone.NUMBER,
        ContactsContract.CommonDataKinds.Phone.TYPE,
        ContactsContract.CommonDataKinds.Phone.LABEL,
        ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
        ContactsContract.CommonDataKinds.Phone.IS_PRIMARY,
      ),
      null,
      null,
      null,
    )?.use { cursor ->
      val idCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
      val numCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
      val typeCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
      val labelCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)
      val superPrimaryCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY)
      val primaryCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.IS_PRIMARY)
      while (cursor.moveToNext()) {
        val id = cursor.getString(idCol) ?: continue
        val num = cursor.getString(numCol)?.trim().orEmpty()
        val target = contactsById[id] ?: continue
        if (num.isEmpty()) continue
        val variants = CallerIdMatcher.canonicalPhoneVariants(num)
        if (variants.isEmpty()) continue
        val alreadyExists = target.phones.any { existing ->
          val existingVariants = CallerIdMatcher.canonicalPhoneVariants(existing.value)
          existingVariants.any { it in variants }
        }
        if (!alreadyExists) {
          val type = if (typeCol >= 0) cursor.getInt(typeCol) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
          val customLabel = if (labelCol >= 0) cursor.getString(labelCol) else null
          val isPrimary = (superPrimaryCol >= 0 && cursor.getInt(superPrimaryCol) != 0) ||
            (primaryCol >= 0 && cursor.getInt(primaryCol) != 0)
          target.phones += LabeledContactValue(
            value = num,
            label = mapPhoneLabel(type, customLabel),
            isPrimary = isPrimary,
          )
        }
      }
    }

    resolver.query(
      ContactsContract.CommonDataKinds.Email.CONTENT_URI,
      arrayOf(
        ContactsContract.CommonDataKinds.Email.CONTACT_ID,
        ContactsContract.CommonDataKinds.Email.ADDRESS,
        ContactsContract.CommonDataKinds.Email.TYPE,
        ContactsContract.CommonDataKinds.Email.LABEL,
        ContactsContract.CommonDataKinds.Email.IS_SUPER_PRIMARY,
        ContactsContract.CommonDataKinds.Email.IS_PRIMARY,
      ),
      null,
      null,
      null,
    )?.use { cursor ->
      val idCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.CONTACT_ID)
      val emailCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
      val typeCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.TYPE)
      val labelCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.LABEL)
      val superPrimaryCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.IS_SUPER_PRIMARY)
      val primaryCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Email.IS_PRIMARY)
      while (cursor.moveToNext()) {
        val id = cursor.getString(idCol) ?: continue
        val addr = cursor.getString(emailCol)?.trim().orEmpty()
        val target = contactsById[id] ?: continue
        if (addr.isNotEmpty() && target.emails.none { it.value.equals(addr, ignoreCase = true) }) {
          val type = if (typeCol >= 0) cursor.getInt(typeCol) else ContactsContract.CommonDataKinds.Email.TYPE_HOME
          val customLabel = if (labelCol >= 0) cursor.getString(labelCol) else null
          val isPrimary = (superPrimaryCol >= 0 && cursor.getInt(superPrimaryCol) != 0) ||
            (primaryCol >= 0 && cursor.getInt(primaryCol) != 0)
          target.emails += LabeledContactValue(
            value = addr,
            label = mapEmailLabel(type, customLabel),
            isPrimary = isPrimary,
          )
        }
      }
    }

    resolver.query(
      ContactsContract.Data.CONTENT_URI,
      arrayOf(
        ContactsContract.Data.CONTACT_ID,
        ContactsContract.CommonDataKinds.Organization.COMPANY,
        ContactsContract.CommonDataKinds.Organization.TITLE,
      ),
      "${ContactsContract.Data.MIMETYPE} = ?",
      arrayOf(ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE),
      null,
    )?.use { cursor ->
      val idCol = cursor.getColumnIndex(ContactsContract.Data.CONTACT_ID)
      val companyCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Organization.COMPANY)
      val titleCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Organization.TITLE)
      while (cursor.moveToNext()) {
        val id = cursor.getString(idCol) ?: continue
        val target = contactsById[id] ?: continue
        val company = if (companyCol >= 0) cursor.getString(companyCol)?.trim().orEmpty() else ""
        val title = if (titleCol >= 0) cursor.getString(titleCol)?.trim().orEmpty() else ""
        if (target.organisation.isEmpty() && company.isNotEmpty()) {
          target.organisation = company
        }
        if (target.designation.isEmpty() && title.isNotEmpty()) {
          target.designation = title
        }
      }
    }

    return contactsById.values.map { raw ->
      val normalizedPhones = normalizePrimary(raw.phones)
      val normalizedEmails = normalizePrimary(raw.emails)
      DeviceContact(
        contactId = raw.id,
        displayName = raw.name,
        phones = normalizedPhones.map { it.value },
        emails = normalizedEmails.map { it.value },
        labeledPhones = normalizedPhones,
        labeledEmails = normalizedEmails,
        organisation = raw.organisation,
        designation = raw.designation,
        photoUriString = raw.photoUriString,
      )
    }
  }

  fun loadPhotoBytes(context: Context, photoUriString: String?): ByteArray? {
    val uriStr = photoUriString?.trim().orEmpty()
    if (uriStr.isEmpty()) return null
    return runCatching {
      PhotoUtils.copyAndCompressFromUri(context, Uri.parse(uriStr))
    }.getOrNull()
  }

  private fun normalizePrimary(values: List<LabeledContactValue>): List<LabeledContactValue> {
    if (values.isEmpty()) return emptyList()
    val primaryIdx = values.indexOfFirst { it.isPrimary }.takeIf { it >= 0 } ?: 0
    return values.mapIndexed { idx, entry -> entry.copy(isPrimary = idx == primaryIdx) }
  }

  private fun mapPhoneLabel(type: Int, customLabel: String?): String = when (type) {
    ContactsContract.CommonDataKinds.Phone.TYPE_WORK,
    ContactsContract.CommonDataKinds.Phone.TYPE_WORK_MOBILE,
    ContactsContract.CommonDataKinds.Phone.TYPE_WORK_PAGER,
    ContactsContract.CommonDataKinds.Phone.TYPE_FAX_WORK,
    -> "Office"
    ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM ->
      customLabel?.trim()?.takeIf { it.isNotEmpty() } ?: LabeledContactValue.DEFAULT_LABEL
    else -> LabeledContactValue.DEFAULT_LABEL
  }

  private fun mapEmailLabel(type: Int, customLabel: String?): String = when (type) {
    ContactsContract.CommonDataKinds.Email.TYPE_WORK -> "Office"
    ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM ->
      customLabel?.trim()?.takeIf { it.isNotEmpty() } ?: LabeledContactValue.DEFAULT_LABEL
    else -> LabeledContactValue.DEFAULT_LABEL
  }

  private class MutableDeviceContact(
    val id: String,
    val name: String,
    val photoUriString: String? = null,
    val phones: MutableList<LabeledContactValue> = mutableListOf(),
    val emails: MutableList<LabeledContactValue> = mutableListOf(),
    var organisation: String = "",
    var designation: String = "",
  )
}
