package com.akash.dot

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import com.akash.dot.skydive.GeminiToolMapper
import com.akash.dot.skydive.GeminiToolMapper.ContactEntry

internal fun voiceAliases(raw: String): Map<String,String> {
    require(raw.length <= 4000)
    val aliases = mutableMapOf<String,String>()
    for (line in raw.lineSequence().filter { it.isNotBlank() }) {
        val pair = line.split('=').map { it.trim() }
        require(pair.size == 2 && pair.all { it.length in 1..80 })
        require(aliases.put(pair[0].lowercase(),pair[1]) == null)
    }
    return aliases
}

/** Run on a worker. Dropping rows could hide a duplicate name. */
internal fun Context.lookupNumber(query: String): ContactEntry? {
    fun rows(filter: String?, args: Array<String>?): List<ContactEntry> {
        val contacts = ArrayList<ContactEntry>()
        contentResolver.query(Phone.CONTENT_URI,arrayOf(Phone.DISPLAY_NAME,Phone.NUMBER),
            filter,args,null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(0)?.trim().orEmpty()
                val number = cursor.getString(1)?.trim().orEmpty()
                if (name.isNotBlank() && number.isNotBlank()) contacts.add(ContactEntry(name,number))
            }
        }
        return contacts
    }
    val vault = GeminiConfig(this,"local_aliases")
    val alias = if (vault.hasKey) voiceAliases(vault.apiKey() ?: return null)[query.trim().lowercase()] else null
    val requested = alias ?: query.trim()
    val exact = runCatching {
        rows(Phone.DISPLAY_NAME + " = ? COLLATE NOCASE",arrayOf(requested))
    }.getOrNull()
    // An explicit alias must still resolve to exactly one full contact name and number.
    val contacts = if (exact.isNullOrEmpty()) rows(null,null) else exact
    val match = GeminiToolMapper.matchContact(requested,contacts) ?: return null
    if (alias == null) return match
    return match.takeIf { GeminiToolMapper.exactContact(alias,it) }?.copy(spokenAlias=query.trim())
}
