package com.akash.dot

import android.app.AlarmManager
import android.content.Context
import android.os.BatteryManager
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resumeWithException
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

internal object Developer {
    private val client by lazy { OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(12,TimeUnit.SECONDS).build() }

    fun repo(input: String): String {
        val repo = input.trim().removePrefix("https://github.com/").trimEnd('/').removeSuffix(".git")
        require(Regex("""[a-zA-Z0-9-]{1,39}/[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,99}""").matches(repo))
        return repo
    }

    fun service(input: String): String {
        val host = input.trim().lowercase().removePrefix("https://").trimEnd('/')
        require(Regex("""[a-z0-9][a-z0-9-]{0,62}\.(vercel\.app|onrender\.com)""").matches(host))
        return "https://$host/"
    }

    fun summary(key: String, body: String): String = when(key) {
        "commits" -> JSONArray(body).let { array ->
            (0 until minOf(3,array.length())).joinToString("\n") {
                val c = array.getJSONObject(it)
                c.getString("sha").take(7) + " · " + c.getJSONObject("commit").getString("message").lineSequence().first().take(100)
            }.ifEmpty { "No recent commits" }
        }
        "pulls" -> JSONArray(body).let { array ->
            (0 until minOf(5,array.length())).joinToString("\n") {
                val pr = array.getJSONObject(it)
                "#" + pr.getInt("number") + " · " + pr.getString("title").take(100)
            }.ifEmpty { "No open pull requests" }
        }
        else -> JSONObject(body).getJSONArray("workflow_runs").optJSONObject(0)?.let {
            it.optString("name") + " · " + if (it.isNull("conclusion")) it.optString("status") else it.getString("conclusion")
        } ?: "No Actions runs"
    }

    suspend fun check(context: Context, key: String, input: String): String {
        val url = if (key == "health") service(input) else {
            val endpoint = when(key) {
                "commits" -> "commits?per_page=3"
                "pulls" -> "pulls?state=open&per_page=5"
                "runs" -> "actions/runs?per_page=1"
                else -> error("Unsupported check")
            }
            "https://api.github.com/repos/" + repo(input) + "/" + endpoint
        }
        val request = Request.Builder().url(url).header("User-Agent","Dot-Android").build()
        if (context.studio.getBoolean("private",false)) return "Private mode · network checks off"
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            when {
                                key == "health" -> "HTTP " + it.code + " · " + it.request.url.host
                                !it.isSuccessful -> "GitHub HTTP " + it.code + " · check repository or rate limit"
                                else -> summary(key,it.peekBody(512000).string())
                            }
                        }
                    }
                    continuation.resumeWith(result)
                }
            })
        }
    }

    fun diagnose(text: String) = when {
        text.isBlank() -> "Paste an error first."
        text.contains("SSLHandshakeException",true) -> "Check the certificate chain, hostname and device time."
        text.contains("UnknownHostException",true) -> "Check the host spelling, DNS and network connection."
        text.contains("ClassNotFoundException",true) -> "Check the runtime dependency and shrinking rules."
        text.contains("429") && text.contains("HTTP",true) -> "Rate limit reached. Respect Retry-After and check the provider quota."
        text.contains("OutOfMemory",true) -> "Check heap usage, image sizes and retained objects in the memory profiler."
        text.contains("NullPointer",true) -> "Start at the first frame in your code. Inspect which value is null and check the view lifecycle."
        text.contains("Unresolved reference",true) -> "Check the import, source set and module dependency for the missing symbol."
        text.contains("Permission denied",true) || text.contains("SecurityException",true) -> "Check the manifest and runtime permission before retrying."
        text.contains("timeout",true) -> "Check the failing endpoint, connectivity and the request deadline."
        else -> "Find the first Caused by line and its nearest application frame. Remove secrets before sharing logs."
    }
}

internal fun Context.briefing(): String = buildList {
    add(localAnswer("date") + " · " + localAnswer("battery"))
    val level = getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    if (level != null && level in 0..20) add("Battery low · use offline commands or enable Battery Saver")
    getSystemService(AlarmManager::class.java)?.nextAlarmClock?.let {
        add("Next alarm · " + DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(it.triggerTime)))
    }
    val limit = studio.getInt("limit",0)
    if (limit > 0) {
        val used = getSharedPreferences("usage-"+java.time.LocalDate.now(),0).getInt("count",0)
        add("Cloud attempts left today · " + (limit-used).coerceAtLeast(0))
    }
}.joinToString("\n")
