package com.akash.dot

import android.content.Context
import android.graphics.Bitmap
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Process
import android.os.SystemClock
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.concurrent.TimeUnit

internal class Usage(private val context: Context) {
    private val prefs get() = context.getSharedPreferences("usage-"+LocalDate.now(),0)
    private fun traffic() = TrafficStats.getUidRxBytes(Process.myUid()) + TrafficStats.getUidTxBytes(Process.myUid())
    private fun battery() = context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    private val started = SystemClock.elapsedRealtime()
    private val before = traffic()
    private val charge = battery()
    fun begin(type: String): Boolean = synchronized(Usage::class.java) {
        val p = prefs
        val limit = context.studio.getInt("limit",0)
        val count = p.getInt("count",0)
        if (context.studio.getBoolean("private",false) || limit > 0 && count >= limit) return false
        p.edit().putInt("count",count+1).apply()
        context.record(type)
        true
    }
    fun finish() = synchronized(Usage::class.java) {
        val p = prefs
        p.edit().putLong("ms", p.getLong("ms",0)+SystemClock.elapsedRealtime()-started)
            .putLong("bytes",p.getLong("bytes",0)+(traffic()-before).coerceAtLeast(0))
            .putInt("battery",p.getInt("battery",0)+(charge-battery()).coerceIn(0,100)).apply()
    }
    fun report(): String {
        val p = prefs
        val n = p.getInt("count",0)
        val cost = n*context.studio.getFloat("price",0f)
        return "$n cloud attempts · ₹$cost estimated\n"+p.getLong("ms",0)/1000+" s · "+p.getLong("bytes",0)/1024+" KiB app traffic\n"+p.getInt("battery",0)+"% device battery drop"
    }
}

internal fun Context.record(type: String) {
    if(studio.getBoolean("private",false)) return
    val line = java.time.LocalDateTime.now().withNano(0).toString()+" · "+type
    studio.edit().putString("history",(listOf(line)+studio.getString("history","")!!.lines()).take(30).joinToString("\n")).apply()
}

internal object Models {
    val defaults = linkedMapOf("Gemini" to "gemini-2.5-flash","OpenAI" to "gpt-4o-mini","Claude" to "claude-sonnet-4-6","Groq" to "llama-3.3-70b-versatile")
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(60,TimeUnit.SECONDS).build()
    fun request(provider: String, model: String, key: String, text: String, image: Bitmap?): Request {
        require(model.matches(Regex("[A-Za-z0-9_.-]{1,100}")))
        require(image == null || provider == "Gemini")
        val request = Request.Builder()
        val data = JSONObject()
        val user = JSONObject().put("role","user").put("content",text)
        if (provider == "Gemini") {
            request.url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").header("x-goog-api-key",key)
            val parts = JSONArray().put(JSONObject().put("text",text))
            if (image != null) {
                val bytes = ByteArrayOutputStream()
                check(image.compress(Bitmap.CompressFormat.JPEG,88,bytes))
                parts.put(JSONObject().put("inline_data",JSONObject().put("mime_type","image/jpeg")
                    .put("data",Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP))))
            }
            data.put("contents",JSONArray().put(JSONObject().put("parts",parts)))
        } else {
            data.put("model",model).put("messages",JSONArray().put(user))
            if (provider=="Claude") {
                request.url("https://api.anthropic.com/v1/messages").header("x-api-key",key).header("anthropic-version","2023-06-01")
                data.put("max_tokens",1500)
            } else {
                require(provider in listOf("OpenAI","Groq"))
                request.url(if(provider=="OpenAI") "https://api.openai.com/v1/chat/completions" else "https://api.groq.com/openai/v1/chat/completions")
                    .header("Authorization","Bearer $key")
            }
        }
        return request.post(data.toString().toRequestBody("application/json".toMediaType())).build()
    }
    fun answer(provider: String, data: JSONObject) = when(provider) {
        "Gemini" -> data.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        "Claude" -> data.getJSONArray("content").getJSONObject(0).getString("text")
        else -> data.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }
    fun send(context: Context, provider: String, request: Request): String {
        val meter = Usage(context)
        if (!meter.begin(provider)) return "Private mode or daily limit reached"
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return "Provider error "+response.code+". Check model, key and quota."
                val body = response.body ?: return "Empty response from provider."
                if (body.contentLength() > 2_097_152L) return "Response too large."
                val text = body.string()
                if (text.length > 2_097_152) return "Response too large."
                return answer(provider, JSONObject(text))
            }
        } finally { meter.finish() }
    }
}
