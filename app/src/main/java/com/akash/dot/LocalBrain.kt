package com.akash.dot

import android.content.Context
import android.os.BatteryManager
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

internal object CommandPlan {
    private val separator = Regex("""(?i)\s+(?:and then|then|aur phir|phir|fir|और फिर|फिर|उसके बाद)\s+|[;\n]+""")
    fun parse(raw: String): List<String> {
        val text = raw.trim()
        // Do not interpret dictation inside a note as instructions.
        if (text.startsWith("note ", true) || Recall.remember(text) != null) return listOf(text)
        val steps = mutableListOf<String>()
        var start = 0
        for (match in separator.findAll(text)) {
            val step = text.substring(start, match.range.first).trim()
            if (step.startsWith("note ", true) || VoiceCommand.message(text.substring(start)) != null) break
            if (step.isNotEmpty()) steps.add(step)
            start = match.range.last + 1
        }
        text.substring(start).trim().takeIf { it.isNotEmpty() }?.let { steps.add(it) }
        return steps
    }
}

internal class Facts(context: Context) {
    private val vault = GeminiConfig(context, "local_facts_v1")
    private fun load(): JSONObject {
        val data = vault.apiKey()
        check(data != null || !vault.hasKey)
        return JSONObject(data ?: "{}")
    }

    fun search(query: String): List<Pair<String, String>> {
        val data = load()
        return data.keys().asSequence().sorted().map { it to data.getString(it) }
            .filter { it.first.contains(query, true) || it.second.contains(query, true) }.toList()
    }

    private companion object { val writeLock = Any() }

    fun save(name: String, value: String) = synchronized(writeLock) {
        val data = load()
        val key = name.trim().lowercase()
        require(key.length in 1..60 && value.trim().length in 1..500)
        require(data.has(key) || data.length() < 100)
        vault.saveKey(data.put(key, value.trim()).toString())
    }

    fun remove(key: String) = synchronized(writeLock) {
        val data = load()
        require(data.has(key)) { "Unknown fact" }
        data.remove(key)
        vault.saveKey(data.toString())
    }
}

internal fun Context.localAnswer(raw: String): String? {
    val q = raw.trim().lowercase().trimEnd('?', '।').trim()
    LocalCommands.calculate(q)?.let { return it }
    if (q in setOf("briefing","daily briefing","आज की जानकारी")) return briefing()
    Recall.topic(q)?.let { return Recall.answer(it, Facts(this).search(it)) }
    return when {
        q in setOf("time", "what time is it", "time kya hai", "कितने बजे हैं", "समय") ->
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
        q in setOf("date", "today", "today's date", "aaj ki date", "आज की तारीख") ->
            DateFormat.getDateInstance(DateFormat.FULL).format(Date())
        q in setOf("battery", "battery kitni hai", "बैटरी कितनी है", "battery level") -> {
            val level = getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (level != null && level in 0..100) "Battery $level%" else "Battery level unavailable"
        }
        else -> null
    }
}

internal suspend fun nano(prompt: String?, progress: (String) -> Unit): String {
    val model = Generation.getClient()
    try {
        val status = model.checkStatus()
        if (status == FeatureStatus.UNAVAILABLE) return "Gemini Nano unavailable here. Local commands and recall still work."
        if (status != FeatureStatus.AVAILABLE) {
            if (prompt != null) return "Prepare Gemini Nano first. No question was sent online."
            progress("Preparing Gemini Nano…")
            model.download().collect { }
            if (model.checkStatus() != FeatureStatus.AVAILABLE) return "Model not ready. Check storage and connection."
        }
        if (prompt == null) return "Gemini Nano is ready for offline questions."
        return model.generateContent(prompt).candidates.firstOrNull()?.text?.takeIf { it.isNotBlank() }
            ?: "No offline answer available."
    } finally {
        model.close()
    }
}

internal object Recall {
    private val patterns = listOf("what is my (.+)", "what's my (.+)", "mera (.+) kya hai", "meri (.+) kya hai",
            "मेर[ीा] (.+) क्या है", "recall (.+)", "याद (.+)")
            .map { Regex(it) }
    fun topic(text: String): String? {
        val query = text.lowercase().trim().trimEnd('?', '।').trim()
        return patterns.firstNotNullOfOrNull { it.matchEntire(query)?.groupValues?.get(1)?.trim() }
    }
    private val rememberPattern = Regex("""(?i)(?:remember|yaad rakho|याद रखो)\s+([^=\n]{1,60})=(.{1,500})""")
    fun remember(text: String): Pair<String,String>? {
        val m = rememberPattern.matchEntire(text.trim()) ?: return null
        val name = m.groupValues[1].trim()
        val value = m.groupValues[2].trim()
        if (name.isBlank() || value.isBlank()) return null
        return name to value
    }
    fun answer(topic: String, matches: List<Pair<String,String>>): String {
        val exact = matches.firstOrNull { it.first.equals(topic,true) }
        return (exact?.let { listOf(it) } ?: matches.take(5)).joinToString("\n") { it.first + " · " + it.second }
            .ifEmpty { "No matching memories" }
    }
}
