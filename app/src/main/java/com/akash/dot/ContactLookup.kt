package com.akash.dot

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import com.akash.dot.skydive.GeminiToolMapper
import com.akash.dot.skydive.GeminiToolMapper.ContactEntry

/** Run on a worker. Dropping rows could hide a duplicate name. */
internal fun Context.lookupNumber(query: String): ContactEntry? {
    val contacts = ArrayList<ContactEntry>()
    contentResolver.query(Phone.CONTENT_URI,arrayOf(Phone.DISPLAY_NAME,Phone.NUMBER),
        null,null,null)?.use { cursor ->
        while (cursor.moveToNext()) {
            val name = cursor.getString(0)?.trim().orEmpty()
            val number = cursor.getString(1)?.trim().orEmpty()
            if (name.isNotBlank() && number.isNotBlank()) contacts.add(ContactEntry(name,number))
        }
    }
    return GeminiToolMapper.matchContact(query, contacts)
}
