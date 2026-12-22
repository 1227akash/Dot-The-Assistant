package com.akash.dot

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Checks GitHub Releases for newer DOT versions, prompts with Update / Remind later / Cancel,
 * downloads the APK with optional SHA-256 verification, and launches the Android installer. */
internal object AppUpdater {
    private const val API_URL = "https://api.github.com/repos/1227akash/Dot-The-Assistant/releases/latest"
    private const val PREFS = "dot_updater"
    private const val KEY_SKIPPED = "skipped_tag"
    private const val KEY_REMIND_AFTER = "remind_after_ms"
    private const val REMIND_DELAY_MS = 24L * 60L * 60L * 1000L // 24 hours

    data class ReleaseInfo(
        val tag: String,
        val title: String,
        val notes: String,
        val apkUrl: String,
        val apkSizeBytes: Long,
        val sha256Url: String?
    )

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val pool by lazy { Executors.newSingleThreadExecutor { Thread(it, "DOT-Updater") } }
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun currentVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
    }.getOrDefault("1.0.0")

    fun parseSemver(tag: String): List<Int> {
        val cleaned = tag.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        return cleaned.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }

    fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
        val a = parseSemver(latestTag)
        val b = parseSemver(currentVersion)
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av > bv
        }
        return false
    }

    private fun fetchLatest(): ReleaseInfo? {
        val req = Request.Builder()
            .url(API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "DOT-Android")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim()
            if (tag.isEmpty()) return null
            val title = json.optString("name", tag).ifBlank { tag }
            val notes = json.optString("body", "").trim()
                .replace(Regex("[#*`]+"), "")
                .lines()
                .filter { it.isNotBlank() }
                .take(8)
                .joinToString("\n")
            val assets = json.optJSONArray("assets") ?: return null
            var apkUrl: String? = null
            var apkSize = 0L
            var shaUrl: String? = null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").lowercase()
                val url = asset.optString("browser_download_url")
                if (name.endsWith(".apk") && apkUrl == null && url.startsWith("https://")) {
                    apkUrl = url
                    apkSize = asset.optLong("size", 0L)
                } else if (name.endsWith(".sha256") && shaUrl == null && url.startsWith("https://")) {
                    shaUrl = url
                }
            }
            val finalApkUrl = apkUrl ?: return null
            return ReleaseInfo(tag, title, notes, finalApkUrl, apkSize, shaUrl)
        }
    }

    fun checkForUpdates(activity: Activity, manual: Boolean = false) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val currentVer = currentVersionName(activity)
        pool.execute {
            val info = runCatching { fetchLatest() }.getOrNull()
            main.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                if (info == null) {
                    if (manual) Toast.makeText(activity, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
                    return@post
                }
                if (!isNewerVersion(info.tag, currentVer)) {
                    if (manual) Toast.makeText(activity, R.string.up_to_date, Toast.LENGTH_SHORT).show()
                    return@post
                }
                if (!manual) {
                    val skipped = prefs.getString(KEY_SKIPPED, null)
                    val remindAfter = prefs.getLong(KEY_REMIND_AFTER, 0L)
                    if (skipped == info.tag || System.currentTimeMillis() < remindAfter) return@post
                }
                showUpdateDialog(activity, info, currentVer)
            }
        }
    }

    private fun showUpdateDialog(activity: Activity, info: ReleaseInfo, currentVer: String) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sizeMb = if (info.apkSizeBytes > 0)
            String.format("%.2f MB", info.apkSizeBytes / (1024.0 * 1024.0)) else ""
        val header = buildString {
            append("New version ${info.tag} is available (you have v$currentVer).")
            if (sizeMb.isNotEmpty()) append("\nSize: $sizeMb")
            if (info.notes.isNotBlank()) append("\n\n${info.notes}")
        }
        AlertDialog.Builder(activity)
            .setTitle("Update available")
            .setMessage(header)
            .setPositiveButton(R.string.update_now) { _, _ -> startDownloadAndInstall(activity, info) }
            .setNeutralButton(R.string.remind_later) { _, _ ->
                prefs.edit().putLong(KEY_REMIND_AFTER, System.currentTimeMillis() + REMIND_DELAY_MS).apply()
            }
            .setNegativeButton(R.string.cancel) { _, _ ->
                prefs.edit().putString(KEY_SKIPPED, info.tag).apply()
            }
            .setCancelable(true)
            .show()
    }

    @Suppress("DEPRECATION")
    private fun startDownloadAndInstall(activity: Activity, info: ReleaseInfo) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(activity, R.string.allow_install_hint, Toast.LENGTH_LONG).show()
            runCatching {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")
                    )
                )
            }
            return
        }

        val dialog = ProgressDialog(activity).apply {
            setTitle("Downloading ${info.tag}")
            setProgressStyle(ProgressDialog.STYLE_HORIZONTAL)
            max = 100
            progress = 0
            setCancelable(false)
            show()
        }

        pool.execute {
            val resultFile = runCatching {
                val expectedSha = info.sha256Url?.let { fetchSha256(it) }
                val updateDir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val outFile = File(updateDir, "DOT-update.apk")
                if (outFile.exists()) outFile.delete()

                val req = Request.Builder().url(info.apkUrl).header("User-Agent", "DOT-Android").build()
                val digest = MessageDigest.getInstance("SHA-256")
                client.newCall(req).execute().use { resp ->
                    check(resp.isSuccessful) { "HTTP ${resp.code}" }
                    val body = resp.body ?: error("Empty body")
                    val total = if (body.contentLength() > 0) body.contentLength() else info.apkSizeBytes
                    var downloaded = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                output.write(buf, 0, read)
                                digest.update(buf, 0, read)
                                downloaded += read
                                if (total > 0) {
                                    val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                                    main.post { if (dialog.isShowing) dialog.progress = pct }
                                }
                            }
                        }
                    }
                }
                if (!expectedSha.isNullOrBlank()) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    check(actual.equals(expectedSha, ignoreCase = true)) { "Checksum mismatch" }
                }
                check(outFile.length() > 100_000L) { "Downloaded APK looks incomplete" }
                outFile
            }.onFailure {
                Log.w("DOT", "Update download failed: ${it.message}")
            }.getOrNull()

            main.post {
                runCatching { dialog.dismiss() }
                if (activity.isFinishing || activity.isDestroyed) return@post
                if (resultFile == null) {
                    Toast.makeText(activity, "Download failed. Please try again.", Toast.LENGTH_LONG).show()
                    return@post
                }
                launchInstaller(activity, resultFile)
            }
        }
    }

    private fun fetchSha256(url: String): String? = runCatching {
        val req = Request.Builder().url(url).header("User-Agent", "DOT-Android").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body?.string()?.trim()?.split(Regex("\\s+"))?.firstOrNull()
                ?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }
        }
    }.getOrNull()

    private fun launchInstaller(activity: Activity, apkFile: File) {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", apkFile)
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { activity.startActivity(install) }
            .onFailure { Toast.makeText(activity, "Could not open installer.", Toast.LENGTH_LONG).show() }
    }
}
