package com.akash.dot

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.akash.dot.art.dp
import com.akash.dot.art.isLightTheme
import com.akash.dot.art.themeCard
import com.akash.dot.art.themeInk
import com.akash.dot.art.themeMuted
import com.akash.dot.art.themeSecondaryBtnBg
import com.akash.dot.art.themeStroke
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Checks GitHub Releases for newer DOT versions, shows a sleek animated update popup
 * (Update now / Remind me later / Cancel), verifies SHA-256, and opens the Android installer. */
internal object AppUpdater {
    private const val API_URL = "https://api.github.com/repos/1227akash/Dot-The-Assistant/releases/latest"
    private const val PREFS = "dot_updater"
    private const val KEY_SKIPPED = "skipped_tag"
    private const val KEY_REMIND_AFTER = "remind_after_ms"
    private const val REMIND_DELAY_MS = 24L * 60L * 60L * 1000L // 24 hours
    private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours (battery friendly)
    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    private fun isTrustedHttpsUrl(raw: String): Boolean = runCatching {
        val u = java.net.URI(raw)
        u.scheme.equals("https", true) && u.host?.lowercase() in ALLOWED_HOSTS
    }.getOrDefault(false)

    data class ReleaseInfo(
        val tag: String,
        val title: String,
        val highlights: List<String>,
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
    @Volatile private var lastAutoCheckAt = 0L
    @Volatile private var dialogShowing = false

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

    /** Extracts at most 4 short, clean bullets describing what's new/fixed for the update popup. */
    fun shortHighlights(rawBody: String, maxItems: Int = 4): List<String> {
        val bullets = ArrayList<String>()
        for (line in rawBody.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("#")) continue
            if (trimmed.startsWith("- **Size:") || trimmed.startsWith("- **SHA") || trimmed.startsWith("- **Tests:")) continue
            if (trimmed.startsWith("-") || trimmed.startsWith("*")) {
                val clean = trimmed.removePrefix("-").removePrefix("*").trim()
                    .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
                    .replace(Regex("`([^`]+)`"), "$1")
                    .replace(Regex("\\([^)]*\\)"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .removeSuffix(".")
                if (clean.length in 6..120) {
                    bullets.add(if (clean.length > 90) clean.take(87) + "…" else clean)
                    if (bullets.size >= maxItems) break
                }
            }
        }
        return bullets
    }

    private fun fetchLatest(): ReleaseInfo? {
        val req = Request.Builder()
            .url(API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "DOT-Android")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w("DOT", "Update check HTTP ${resp.code}")
                return null
            }
            val body = resp.body?.string() ?: return null
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim()
            if (tag.isEmpty()) return null
            val title = json.optString("name", tag).ifBlank { tag }
            val highlights = shortHighlights(json.optString("body", ""))
            val assets = json.optJSONArray("assets") ?: return null
            var apkUrl: String? = null
            var apkSize = 0L
            var shaUrl: String? = null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").lowercase()
                val url = asset.optString("browser_download_url")
                if (name.endsWith(".apk") && apkUrl == null && isTrustedHttpsUrl(url)) {
                    apkUrl = url
                    apkSize = asset.optLong("size", 0L)
                } else if (name.endsWith(".sha256") && shaUrl == null && isTrustedHttpsUrl(url)) {
                    shaUrl = url
                }
            }
            val finalApkUrl = apkUrl ?: return null
            return ReleaseInfo(tag, title, highlights, finalApkUrl, apkSize, shaUrl)
        }
    }

    fun checkForUpdates(activity: Activity, manual: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!manual && (dialogShowing || now - lastAutoCheckAt < AUTO_CHECK_INTERVAL_MS)) return
        if (!manual) {
            val offline = runCatching {
                activity.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork == null
            }.getOrDefault(false)
            if (offline) return
            lastAutoCheckAt = now
        }

        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val currentVer = currentVersionName(activity)
        pool.execute {
            val info = runCatching { fetchLatest() }
                .onFailure { Log.w("DOT", "Update check error: ${it.message}") }
                .getOrNull()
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
        if (dialogShowing) return
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val light = activity.isLightTheme()
        val accent = GeminiConfig(activity).logoColor.accentHex
        val inkColor = activity.themeInk()
        val mutedColor = activity.themeMuted()
        val cardColor = activity.themeCard()
        val strokeColor = activity.themeStroke()

        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setCancelable(true)
            setOnDismissListener { dialogShowing = false }
        }

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(24), activity.dp(24), activity.dp(24), activity.dp(20))
            background = GradientDrawable().apply {
                cornerRadius = activity.dp(28).toFloat()
                setColor(cardColor)
                setStroke(activity.dp(1), strokeColor)
            }
        }

        // Top badge + title
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val badge = FrameLayout(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent)
                }
                addView(ImageView(activity).apply {
                    setImageResource(R.drawable.cursor)
                    importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, FrameLayout.LayoutParams(activity.dp(28), activity.dp(28), Gravity.CENTER))
            }
            addView(badge, LinearLayout.LayoutParams(activity.dp(48), activity.dp(48)).apply {
                marginEnd = activity.dp(14)
            })
            val titleCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(activity).apply {
                    text = "Update available"
                    textSize = 20f
                    setTextColor(inkColor)
                    typeface = Typeface.create(Typeface.DEFAULT, 700, false)
                }, MATCH_PARENT, WRAP_CONTENT)
                val sizeMb = if (info.apkSizeBytes > 0)
                    " · ${String.format(java.util.Locale.US, "%.2f MB", info.apkSizeBytes / (1024.0 * 1024.0))}" else ""
                addView(TextView(activity).apply {
                    text = "v$currentVer → ${info.tag}$sizeMb"
                    textSize = 13f
                    setTextColor(accent)
                    typeface = Typeface.create(Typeface.DEFAULT, 600, false)
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = activity.dp(2) })
            }
            addView(titleCol, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        card.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = activity.dp(16)
        })

        // Short crisp highlights box
        val lines = if (info.highlights.isNotEmpty()) info.highlights else listOf("Bug fixes and performance improvements")
        val notesBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(16), activity.dp(14), activity.dp(16), activity.dp(14))
            background = GradientDrawable().apply {
                cornerRadius = activity.dp(18).toFloat()
                setColor(if (light) 0xfff2f2f7.toInt() else 0xff1f1f24.toInt())
            }
            addView(TextView(activity).apply {
                text = "What's new"
                textSize = 12f
                setTextColor(mutedColor)
                typeface = Typeface.create(Typeface.DEFAULT, 700, false)
                letterSpacing = 0.04f
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = activity.dp(8) })
            for ((idx, item) in lines.withIndex()) {
                addView(TextView(activity).apply {
                    text = "•  $item"
                    textSize = 13.5f
                    setTextColor(inkColor)
                    setLineSpacing(activity.dp(2).toFloat(), 1f)
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    if (idx > 0) topMargin = activity.dp(6)
                })
            }
        }
        card.addView(notesBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = activity.dp(20)
        })

        // Prominent primary button: Update now
        val updateBtn = object : androidx.appcompat.widget.AppCompatButton(
            android.view.ContextThemeWrapper(activity, androidx.appcompat.R.style.Theme_AppCompat)
        ) {
            override fun setPressed(pressed: Boolean) {
                super.setPressed(pressed)
                animate().scaleX(if (pressed) 0.96f else 1f).scaleY(if (pressed) 0.96f else 1f)
                    .setDuration(if (pressed) 70 else 180)
                    .setInterpolator(if (pressed) null else OvershootInterpolator())
                    .start()
            }
        }.apply {
            text = activity.getString(R.string.update_now)
            isAllCaps = false
            textSize = 16.5f
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.DEFAULT, 700, false)
            minimumHeight = activity.dp(52)
            stateListAnimator = null
            background = GradientDrawable().apply {
                cornerRadius = activity.dp(100).toFloat()
                setColor(accent)
            }
            setOnClickListener {
                dialog.dismiss()
                startDownloadAndInstall(activity, info)
            }
        }
        card.addView(updateBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = activity.dp(10)
        })

        // Clean secondary row: Remind me later | Cancel
        val secRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            fun secBtn(label: String, textColor: Int, onClick: () -> Unit) = Button(activity).apply {
                text = label
                isAllCaps = false
                textSize = 14f
                setTextColor(textColor)
                typeface = Typeface.create(Typeface.DEFAULT, 600, false)
                minimumHeight = activity.dp(44)
                stateListAnimator = null
                background = GradientDrawable().apply {
                    cornerRadius = activity.dp(100).toFloat()
                    setColor(activity.themeSecondaryBtnBg())
                }
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
            }
            addView(
                secBtn(activity.getString(R.string.remind_later), inkColor) {
                    prefs.edit().putLong(KEY_REMIND_AFTER, System.currentTimeMillis() + REMIND_DELAY_MS).apply()
                },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = activity.dp(6) }
            )
            addView(
                secBtn(activity.getString(R.string.cancel), mutedColor) {
                    prefs.edit().putString(KEY_SKIPPED, info.tag).apply()
                },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = activity.dp(6) }
            )
        }
        card.addView(secRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val wrapper = FrameLayout(activity).apply {
            setPadding(activity.dp(20), activity.dp(20), activity.dp(20), activity.dp(20))
            addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        }
        dialog.setContentView(wrapper)
        dialog.window?.setLayout(MATCH_PARENT, WRAP_CONTENT)
        dialogShowing = true
        dialog.show()

        // Smooth scale + fade-in entrance animation
        card.alpha = 0f
        card.scaleX = 0.90f
        card.scaleY = 0.90f
        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(260)
            .setInterpolator(OvershootInterpolator(1.2f))
            .start()
    }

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

        val accent = GeminiConfig(activity).logoColor.accentHex
        val cardColor = activity.themeCard()
        val inkColor = activity.themeInk()
        val mutedColor = activity.themeMuted()
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
        }
        val pctLabel = TextView(activity).apply {
            text = "0%"
            textSize = 13f
            setTextColor(mutedColor)
            gravity = Gravity.END
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(24), activity.dp(22), activity.dp(24), activity.dp(22))
            background = GradientDrawable().apply {
                cornerRadius = activity.dp(24).toFloat()
                setColor(cardColor)
                setStroke(activity.dp(1), activity.themeStroke())
            }
            addView(TextView(activity).apply {
                text = "Downloading ${info.tag}…"
                textSize = 17f
                setTextColor(inkColor)
                typeface = Typeface.create(Typeface.DEFAULT, 700, false)
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = activity.dp(14) })
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = activity.dp(8) })
            addView(pctLabel, MATCH_PARENT, WRAP_CONTENT)
        }
        val progressDialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setCancelable(false)
            setContentView(FrameLayout(activity).apply {
                setPadding(activity.dp(24), activity.dp(24), activity.dp(24), activity.dp(24))
                addView(box, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
            })
            window?.setLayout(MATCH_PARENT, WRAP_CONTENT)
            show()
        }

        pool.execute {
            val resultFile = runCatching {
                val expectedSha = info.sha256Url?.let { fetchSha256(it) }
                check(!expectedSha.isNullOrBlank()) { "Missing release checksum" }
                check(isTrustedHttpsUrl(info.apkUrl)) { "Untrusted download host" }
                val updateDir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val outFile = File(updateDir, "DOT-update.apk")
                if (outFile.exists()) outFile.delete()

                val req = Request.Builder().url(info.apkUrl).header("User-Agent", "DOT-Android").build()
                val digest = MessageDigest.getInstance("SHA-256")
                client.newCall(req).execute().use { resp ->
                    check(resp.isSuccessful) { "HTTP ${resp.code}" }
                    check(isTrustedHttpsUrl(resp.request.url.toString())) { "Untrusted redirect host" }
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
                                    main.post {
                                        if (progressDialog.isShowing) {
                                            bar.progress = pct
                                            pctLabel.text = "$pct%"
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                check(actual.equals(expectedSha, ignoreCase = true)) { "Checksum mismatch" }
                check(outFile.length() > 100_000L) { "Downloaded APK looks incomplete" }
                outFile
            }.onFailure {
                runCatching { File(activity.cacheDir, "updates/DOT-update.apk").delete() }
                Log.w("DOT", "Update download failed: ${it.message}")
            }.getOrNull()

            main.post {
                runCatching { progressDialog.dismiss() }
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
