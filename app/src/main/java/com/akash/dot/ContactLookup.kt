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
    if (forCall) {
        if (requested.isBlank()) return null
        val terms = if (alias == null) CallRanking.prefixes(requested) else setOf(requested.lowercase())
        val hits = runCatching {
            rows(terms.joinToString(" OR ") { Phone.DISPLAY_NAME + " LIKE ?" },
                terms.map { "$it%" }.toTypedArray())
        }.getOrNull() ?: rows(null,null)
        val eligible = hits.filter { row ->
            val n = row.name.lowercase()
            if (alias != null) n in terms else terms.any { n.startsWith(it) }
        }
        val mayRead = checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED &&
            !studio.getBoolean("private",false) && !studio.getBoolean("protective",false)
        val recent = if (!mayRead) emptyList() else runCatching {
            val log = Calls.CONTENT_URI.buildUpon().appendQueryParameter(Calls.LIMIT_PARAM_KEY,"200").build()
            val result = ArrayList<CallRanking.Outgoing>()
            contentResolver.query(log,arrayOf(Calls.NUMBER,Calls.CACHED_NAME),
                Calls.TYPE + " = ?",arrayOf(Calls.OUTGOING_TYPE.toString()),
                Calls.DATE + " DESC, " + Calls._ID + " DESC")?.use { c ->
                while (result.size < 200 && c.moveToNext()) {
                    result.add(CallRanking.Outgoing(c.getString(0).orEmpty(),c.getString(1).orEmpty()))
                }
            }
            result
        }.getOrDefault(emptyList())
        return CallRanking.resolve(query,eligible,recent,alias)
    }
    if (forMedia && alias == null && requested.isNotBlank() && !requested.contains(' ')) {
        val names = CallRanking.names(requested)
        val candidates = runCatching {
            rows(names.joinToString(" OR ") { Phone.DISPLAY_NAME + " LIKE ?" },
                names.map { "$it%" }.toTypedArray())
        }.getOrNull() ?: rows(null,null)
        val first = candidates.filter { it.name.substringBefore(' ').lowercase() in names }
        if (first.isNotEmpty()) return CallRanking.choose(requested,first) { emptyMap() }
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
    // Alternate spelling for Hindi speech and Latin-script phone books.
    private val consonants = "कखगघङचछजझञटठडढणतथदधनपफबभमयरलवशषसह".toList().zip(
        "k kh g gh ng ch chh j jh ny t th d dh n t th d dh n p ph b bh m y r l v sh sh s h".split(' ')
    ).toMap()
    private val vowels = "अआइईउऊएऐओऔािीुूेैोौं".toList().zip(
        "a a i i u u e ai o au a i i u u e ai o au n".split(' ')
    ).toMap()
    fun names(query: String, min: Int = 3): Set<String> {
        val original = setOf(query.lowercase())
        if (query.length < min || query.none { it in consonants }) return original
        val roman = StringBuilder()
        for ((index,letter) in query.withIndex()) {
            val sound = consonants[letter]
            if (sound != null) {
                roman.append(sound)
                if (index + 1 < query.length && query[index + 1] in consonants) roman.append('a')
            } else if (letter != '्') roman.append(vowels[letter] ?: return original)
        }
        return if (roman.length >= min) original + roman.toString() else original
    }

    data class Outgoing(val number: String, val cachedName: String = "")

    fun prefixes(query: String): Set<String> {
        val words = query.trim().lowercase().split(' ')
        return setOf(words.joinToString(" "),words.joinToString(" ") { names(it,2).last() })
    }

    /** History is ordered by date and then row ID, both descending. Only calls use this path. */
    fun resolve(query: String, contacts: List<ContactEntry>, recent: List<Outgoing>, alias: String? = null): ContactEntry? {
        val terms = if (alias == null) prefixes(query) else setOf(alias.lowercase())
        if (terms.any { it.isBlank() }) return null
        fun matches(name: String): Boolean {
            val label = name.trim().lowercase()
            if (alias != null) return label in terms
            val labels = if (label.any { it in consonants }) prefixes(label) else setOf(label)
            return terms.any { term -> labels.any { it == term || (term.length >= 2 && it.startsWith(term)) } }
        }
        val options = contacts.filter { matches(it.name) && number(it.phone) != null }
        val byPhone = options.associateBy { number(it.phone) }
        for (call in recent) {
            val phone = number(call.number) ?: continue
            if (phone.length < 7) continue
            val entry = byPhone[phone]
            if (entry != null) return entry.copy(spokenAlias=query)
            if (options.isEmpty() && alias == null && matches(call.cachedName) &&
                contacts.none { number(it.phone) == phone }) {
                return ContactEntry(call.cachedName,call.number,query)
            }
        }
        // Without recent evidence, use a unique whole first name or exact saved name only.
        val whole = options.filter {
            val n = it.name.lowercase()
            n in terms || (alias == null && n.substringBefore(' ') in terms)
        }.distinctBy { number(it.phone) }
        return whole.singleOrNull()?.copy(spokenAlias=query)
    }

    fun number(raw: String): String? {
        val value = GeminiToolMapper.phone(raw) ?: return null
        return when {
            value.startsWith("+91") && value.length == 13 -> value.drop(3)
            value.startsWith("91") && value.length == 12 -> value.drop(2)
            value.startsWith("0") && value.length == 11 -> value.drop(1)
            else -> value
        }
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
