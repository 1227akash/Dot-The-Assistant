package com.akash.dot

import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.provider.CallLog.Calls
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
internal fun Context.lookupNumber(query: String, forCall: Boolean = false, forMedia: Boolean = false): ContactEntry? {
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
    if ((forCall || forMedia) && alias == null && requested.isNotBlank() && !requested.contains(' ')) {
        val names = CallRanking.names(requested)
        val candidates = runCatching {
            rows(names.joinToString(" OR ") { Phone.DISPLAY_NAME + " LIKE ?" },
                names.map { "$it%" }.toTypedArray())
        }.getOrNull() ?: rows(null,null)
        val first = candidates.filter { it.name.substringBefore(' ').lowercase() in names }
        if (first.isNotEmpty()) return CallRanking.choose(requested,first) { numbers ->
            if (!forCall || checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED ||
                studio.getBoolean("private",false) || studio.getBoolean("protective",false)) emptyMap()
            else runCatching {
                val counts = mutableMapOf<String,Int>()
                contentResolver.query(Calls.CONTENT_URI,arrayOf(Calls.NUMBER),
                    Calls.TYPE + " = ? AND " + Calls.DURATION + " > 0",
                    arrayOf(Calls.OUTGOING_TYPE.toString()),null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val key = CallRanking.number(cursor.getString(0).orEmpty()) ?: continue
                        if (key in numbers) counts[key] = (counts[key] ?: 0) + 1
                    }
                }
                counts
            }.getOrDefault(emptyMap())
        }
    }
    val exact = runCatching {
        rows(Phone.DISPLAY_NAME + " = ? COLLATE NOCASE",arrayOf(requested))
    }.getOrNull()
    // An explicit alias must still resolve to exactly one full contact name and number.
    val contacts = if (exact.isNullOrEmpty()) rows(null,null) else exact
    val match = GeminiToolMapper.matchContact(requested,contacts) ?: return null
    if (alias == null) return match
    return match.takeIf { GeminiToolMapper.exactContact(alias,it) }?.copy(spokenAlias=query.trim())
}

internal object CallRanking {
    // Only generate a whole alternate first name. Never auto-dial a substring.
    private val consonants = "कखगघङचछजझञटठडढणतथदधनपफबभमयरलवशषसह".toList().zip(
        "k kh g gh ng ch chh j jh ny t th d dh n t th d dh n p ph b bh m y r l v sh sh s h".split(' ')
    ).toMap()
    private val vowels = "अआइईउऊएऐओऔािीुूेैोौं".toList().zip(
        "a a i i u u e ai o au a i i u u e ai o au n".split(' ')
    ).toMap()
    fun names(query: String): Set<String> {
        val original = setOf(query.lowercase())
        if (query.length < 3 || query.none { it in consonants }) return original
        val roman = StringBuilder()
        for ((index,letter) in query.withIndex()) {
            val sound = consonants[letter]
            if (sound != null) {
                roman.append(sound)
                if (index + 1 < query.length && query[index + 1] in consonants) roman.append('a')
            } else if (letter != '्') roman.append(vowels[letter] ?: return original)
        }
        return if (roman.length >= 3) original + roman.toString() else original
    }

    fun number(raw: String): String? {
        val value = GeminiToolMapper.phone(raw) ?: return null
        return if (value.startsWith("+91") && value.length == 13) value.drop(3) else value
    }

    fun choose(query: String, candidates: List<ContactEntry>, history: (Set<String>) -> Map<String,Int>): ContactEntry? {
        val options = candidates.groupBy { number(it.phone) ?: return null }
        val winner = options.keys.singleOrNull() ?: run {
            if (options.isEmpty()) return null
            val counts = history(options.keys)
            val best = options.keys.maxOf { counts[it] ?: 0 }
            if (best == 0) return null
            options.keys.singleOrNull { counts[it] == best } ?: return null
        }
        val entry = options.getValue(winner).first()
        if (query.length < 3 && !GeminiToolMapper.exactContact(query,entry)) return null
        return entry.copy(spokenAlias=query)
    }
}
