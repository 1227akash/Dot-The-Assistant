package com.akash.dot

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties.*
import android.util.Base64
import java.security.Key
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/** Encrypted on-device storage for Gemini API key and local DOT preferences. */
class GeminiConfig(context: Context, private val slot: String = "api_key") {
    enum class ThemeMode(val id: String, val label: String) {
        DARK("dark", "Dark"),
        LIGHT("light", "Light"),
        SYSTEM("system", "System");

        companion object {
            fun fromId(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: DARK
        }
    }

    enum class LogoColor(
        val id: String,
        val label: String,
        val accentHex: Int,
        val aliasClass: String
    ) {
        BLUE("blue", "Blue", 0xff459dff.toInt(), "com.akash.dot.LauncherBlue"),
        EMERALD("emerald", "Emerald", 0xff22c55e.toInt(), "com.akash.dot.LauncherEmerald"),
        VIOLET("violet", "Violet", 0xff8b5cf6.toInt(), "com.akash.dot.LauncherViolet"),
        CORAL("coral", "Coral", 0xfff97316.toInt(), "com.akash.dot.LauncherCoral"),
        AMBER("amber", "Amber", 0xffeab308.toInt(), "com.akash.dot.LauncherAmber"),
        ROSE("rose", "Rose", 0xffec4899.toInt(), "com.akash.dot.LauncherRose");

        companion object {
            fun fromId(id: String?): LogoColor = entries.firstOrNull { it.id == id } ?: BLUE
        }
    }

    companion object {
        const val MODEL = "models/gemini-4-live"
        const val DEFAULT_VOICE = "Puck"
        const val WS_BASE =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        private const val PREFS = "gemini_config"
        private const val VOICE_OUTPUT = "voice_output_enabled"
        private const val CAPTIONS_ENABLED = "captions_enabled"
        private const val LOGO_COLOR = "logo_color"
        private const val THEME_MODE = "theme_mode"

        fun isValidKey(raw: String?): Boolean {
            val trimmed = raw?.trim().orEmpty()
            return trimmed.length >= 20 && trimmed.none { it.isWhitespace() }
        }

        fun applyLauncherIcon(context: Context, selected: LogoColor) {
            val pm = context.packageManager
            val pkg = context.packageName
            // Enable the target alias first so the app is never left without a launcher icon.
            pm.setComponentEnabledSetting(
                ComponentName(pkg, selected.aliasClass),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            for (color in LogoColor.entries) {
                if (color == selected) continue
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, color.aliasClass),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    private val alias = if (slot == "api_key") "dot.gemini.key" else "dot.studio." + slot
    private val store = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val hasKey: Boolean get() = store.contains(slot)

    var voiceOutputEnabled: Boolean
        get() = store.getBoolean(VOICE_OUTPUT, true)
        set(value) { store.edit().putBoolean(VOICE_OUTPUT, value).apply() }

    var captionsEnabled: Boolean
        get() = store.getBoolean(CAPTIONS_ENABLED, true)
        set(value) { store.edit().putBoolean(CAPTIONS_ENABLED, value).apply() }

    var logoColor: LogoColor
        get() = LogoColor.fromId(store.getString(LOGO_COLOR, LogoColor.BLUE.id))
        set(value) { store.edit().putString(LOGO_COLOR, value.id).apply() }

    var themeMode: ThemeMode
        get() = ThemeMode.fromId(store.getString(THEME_MODE, ThemeMode.DARK.id))
        set(value) { store.edit().putString(THEME_MODE, value.id).apply() }

    private fun key(): Key {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keys.getKey(alias, null) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(alias, PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
                    .setBlockModes(BLOCK_MODE_GCM)
                    .setEncryptionPaddings(ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    fun saveKey(raw: String) {
        val trimmed = raw.trim()
        require(slot.startsWith("local_") || isValidKey(trimmed)) { "Invalid Gemini API key" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        check(store.edit().putString(slot, Base64.encodeToString(bytes, Base64.NO_WRAP)).commit())
    }

    fun apiKey(): String? {
        val encoded = store.getString(slot, null) ?: return null
        return runCatching {
            val data = Base64.decode(encoded, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOf(12)))
            String(cipher.doFinal(data, 12, data.size - 12), Charsets.UTF_8)
        }.getOrNull()
    }

    fun clearKey() {
        store.edit().remove(slot).apply()
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
        }
    }
}
