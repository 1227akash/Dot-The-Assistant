package com.akash.dot

import android.content.Context
import org.json.JSONArray
import java.io.Closeable
import java.util.Locale

/** One stream per microphone worker. Never use a partial for a command. */
internal class TinySpeech(context: Context) : Closeable {
    private external fun create(model: ByteArray, vad: ByteArray, hindi: Boolean): Long
    private external fun push(handle: Long, input: ShortArray, count: Int): ByteArray?
    private external fun reset(handle: Long): Boolean
    private external fun release(handle: Long)
    private val turns = TinyTurns()
    private var handle: Long

    init {
        System.loadLibrary("dot_speech")
        val hindi = TinyTurns.hindi(context.studio.getString("locale", null), Locale.getDefault().language)
        fun asset(name: String) = context.assets.open("tinyasr/$name").use { it.readBytes() }
        handle = create(asset(if (hindi) "hi.tzf" else "en.tzf"), asset("vad.onnx"), hindi)
        check(handle != 0L) { "TinyASR model unavailable" }
    }

    fun discard() {
        turns.clear()
        check(handle != 0L && reset(handle))
    }

    fun accept(samples: ShortArray, size: Int, preview: (String) -> Unit = {}, done: (String) -> Unit) {
        check(handle != 0L)
        val json = checkNotNull(push(handle, samples, size))
        if (json.size > 2) turns.read(JSONArray(json.decodeToString()), preview, done)
    }

    override fun close() {
        if (handle != 0L) release(handle)
        handle = 0
    }
}

internal class TinyTurns {
    companion object {
        private val defaultWake = Regex("""^(?:hey,?\s+dot|हे,?\s+डॉट)(?=$|[\s,.!?।])[,!?.।\s]*""", RegexOption.IGNORE_CASE)
        fun normalizeWake(text: String, phrase: String) =
            if (phrase.equals("Hey Dot", true)) defaultWake.replaceFirst(text, "Hey Dot ").trim() else text

        fun hindi(setting: String?, device: String) = when (setting) {
            "hi-IN" -> true
            "en-IN", "en-US" -> false
            else -> device == "hi"
        }
    }

    private val committed = StringBuilder()
    fun clear() { committed.clear() }

    private fun append(to: StringBuilder, words: JSONArray?) {
        if (words == null) return
        for (i in 0 until words.length()) {
            val word = words.getJSONObject(i)
            if (to.isNotEmpty() && !word.optBoolean("join")) to.append(' ')
            to.append(word.getString("text"))
        }
    }

    fun read(events: JSONArray, preview: (String) -> Unit, done: (String) -> Unit) {
        // EOU is a prediction and can arrive before the final decode. A commit
        // can also freeze a prefix while the speaker is still talking.
        var complete = false
        for (i in 0 until events.length()) {
            val event = events.getJSONObject(i)
            when (event.getString("type")) {
                "commit" -> {
                    append(committed, event.getJSONArray("words"))
                    complete = true
                }
                "partial" -> {
                    val draft = StringBuilder(committed)
                    append(draft, event.optJSONArray("open"))
                    append(draft, event.optJSONArray("tail"))
                    complete = draft.length == committed.length
                    if (!complete) preview(draft.toString())
                }
            }
        }
        if (complete && committed.isNotEmpty()) {
            val text = committed.toString().trim()
            clear()
            if (text.isNotBlank()) done(text)
        }
    }
}
