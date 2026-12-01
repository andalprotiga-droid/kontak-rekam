package com.example.data

import android.content.ContentResolver
import android.provider.ContactsContract
import com.example.model.Contact
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads device contacts via [ContentResolver] on an IO dispatcher.
 * No contact data leaves the device.
 */
class ContactRepository(
  private val contentResolver: ContentResolver,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

  data class RawPhoneRow(
    val contactId: Long,
    val displayName: String,
    val rawNumber: String,
    val normalizedNumber: String?,
  )

  suspend fun getContacts(): List<Contact> =
    withContext(ioDispatcher) {
      val rows = queryPhoneRows()
      aggregateContacts(rows)
    }

  private fun queryPhoneRows(): List<RawPhoneRow> {
    val rows = mutableListOf<RawPhoneRow>()
    val projection =
      arrayOf(
        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
        ContactsContract.CommonDataKinds.Phone.NUMBER,
        ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER,
      )

    contentResolver
      .query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        projection,
        null,
        null,
        "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC",
      )
      ?.use { cursor ->
        val idIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
        val nameIndex =
          cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
        val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
        val normalizedIndex =
          cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER)

        while (cursor.moveToNext()) {
          val contactId = if (idIndex >= 0) cursor.getLong(idIndex) else continue
          val name =
            if (nameIndex >= 0) cursor.getString(nameIndex)?.trim().orEmpty() else ""
          val rawNumber =
            if (numberIndex >= 0) cursor.getString(numberIndex)?.trim().orEmpty() else ""
          val normalizedNumber =
            if (normalizedIndex >= 0) cursor.getString(normalizedIndex)?.trim() else null

          if (rawNumber.isNotBlank()) {
            rows.add(
              RawPhoneRow(
                contactId = contactId,
                displayName = name.ifBlank { rawNumber },
                rawNumber = rawNumber,
                normalizedNumber = normalizedNumber,
              )
            )
          }
        }
      }

    return rows
  }

  companion object {
    /**
     * Groups rows by contact ID, removes duplicate numbers per contact,
     * and sorts the resulting contacts alphabetically A-Z.
     */
    fun aggregateContacts(rows: List<RawPhoneRow>): List<Contact> {
      if (rows.isEmpty()) return emptyList()

      val groupedByContact = linkedMapOf<Long, MutableContactBuilder>()
      for (row in rows) {
        val trimmedNumber = row.rawNumber.trim()
        if (trimmedNumber.isEmpty()) continue

        val builder =
          groupedByContact.getOrPut(row.contactId) {
            MutableContactBuilder(
              id = row.contactId,
              name = row.displayName.trim().ifBlank { trimmedNumber },
            )
          }

        val dedupKey = normalizeForDeduplication(trimmedNumber, row.normalizedNumber)
        if (builder.seenKeys.add(dedupKey)) {
          builder.numbers.add(trimmedNumber)
        }
      }

      val collator =
        Collator.getInstance(Locale.forLanguageTag("id-ID")).apply {
          strength = Collator.PRIMARY
        }

      return groupedByContact.values
        .filter { it.numbers.isNotEmpty() }
        .map { Contact(id = it.id, name = it.name, phoneNumbers = it.numbers.toList()) }
        .sortedWith { a, b ->
          val primaryCompare = collator.compare(a.name, b.name)
          if (primaryCompare != 0) primaryCompare else a.name.compareTo(b.name, ignoreCase = true)
        }
    }

    private fun normalizeForDeduplication(rawNumber: String, normalizedNumber: String?): String {
      if (!normalizedNumber.isNullOrBlank()) {
        return normalizedNumber.trim()
      }
      val compact = rawNumber.filter { it.isDigit() || it == '+' }
      return compact.ifEmpty { rawNumber.trim() }
    }

    private class MutableContactBuilder(
      val id: Long,
      val name: String,
      val seenKeys: MutableSet<String> = linkedSetOf(),
      val numbers: MutableList<String> = mutableListOf(),
    )
  }
}
