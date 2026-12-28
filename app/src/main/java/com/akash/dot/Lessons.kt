package com.akash.dot

import org.json.JSONArray
import org.json.JSONObject

internal class Lessons(json: String?) {
    private val book = JSONObject(json ?: "{}")
    val names get() = book.keys().asSequence().sorted().toList()
    fun save(name: String, steps: List<String>): String {
        val key = name.trim().lowercase()
        require(key.length in 1..40 && steps.size in 1..12 && steps.all { it.isNotBlank() && it.length <= 300 })
        require(book.has(key) || book.length() < 20)
        return book.put(key, JSONArray(steps)).toString()
    }
    fun read(name: String): List<String> {
        val list = book.optJSONArray(name.trim().lowercase()) ?: return emptyList()
        return List(list.length()) { list.getString(it) }
    }
    fun delete(name: String): String { book.remove(name.trim().lowercase()); return book.toString() }
}
