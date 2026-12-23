package com.akash.dot.skydive

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import kotlin.math.roundToInt

/** Shared speakerphone and device volume controls reused by Gemini Live and Dot Studio offline commands. */
internal object DeviceControls {
    enum class VolumeAction { UP, DOWN, MUTE, UNMUTE, TOGGLE_MUTE, MAX, SET }

    fun streamId(audio: AudioManager, streamName: String): Int = when (streamName.lowercase()) {
        "call", "voice", "voice_call" -> AudioManager.STREAM_VOICE_CALL
        "ring", "ringer" -> AudioManager.STREAM_RING
        "alarm" -> AudioManager.STREAM_ALARM
        "notification", "notif" -> AudioManager.STREAM_NOTIFICATION
        "media", "music" -> AudioManager.STREAM_MUSIC
        else -> {
            // Auto: adjust call volume when on a call, otherwise media volume.
            if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION)
                AudioManager.STREAM_VOICE_CALL
            else AudioManager.STREAM_MUSIC
        }
    }

    fun adjustVolume(context: Context, action: VolumeAction, streamName: String = "auto", levelPercent: Int? = null): String {
        val audio = context.getSystemService(AudioManager::class.java) ?: return "Audio unavailable"
        val stream = streamId(audio, streamName)
        val label = when (stream) {
            AudioManager.STREAM_VOICE_CALL -> "Call"
            AudioManager.STREAM_RING -> "Ring"
            AudioManager.STREAM_ALARM -> "Alarm"
            AudioManager.STREAM_NOTIFICATION -> "Notification"
            else -> "Media"
        }
        val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(stream) else 0
        val current = audio.getStreamVolume(stream)
        val step = maxOf(1, (max * 0.15f).roundToInt())

        val target = when (action) {
            VolumeAction.UP -> (current + step).coerceAtMost(max)
            VolumeAction.DOWN -> (current - step).coerceAtLeast(min)
            VolumeAction.MAX -> max
            VolumeAction.SET -> {
                val pct = (levelPercent ?: 50).coerceIn(0, 100)
                (min + ((max - min) * pct / 100.0).roundToInt()).coerceIn(min, max)
            }
            VolumeAction.MUTE -> {
                audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                return "$label volume muted"
            }
            VolumeAction.UNMUTE -> {
                audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                return "$label volume unmuted"
            }
            VolumeAction.TOGGLE_MUTE -> {
                audio.adjustStreamVolume(stream, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
                return "$label mute toggled"
            }
        }
        audio.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
        val pct = if (max > min) ((target - min) * 100.0 / (max - min)).roundToInt() else 0
        return "$label volume set to $pct%"
    }

    /** Routes active voice/call audio to the built-in speaker (true) or earpiece/default (false).
     * Returns true if AudioManager reports the requested state is now active. */
    @Suppress("DEPRECATION")
    fun setSpeakerphone(context: Context, enabled: Boolean): Boolean {
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        var routed = false
        if (enabled) {
            val speaker = audio.availableCommunicationDevices
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            if (speaker != null) {
                routed = runCatching { audio.setCommunicationDevice(speaker) }.getOrDefault(false)
            }
            runCatching { audio.isSpeakerphoneOn = true }
            val active = runCatching {
                audio.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || audio.isSpeakerphoneOn
            }.getOrDefault(false)
            return routed || active
        } else {
            runCatching { audio.clearCommunicationDevice() }
            val earpiece = audio.availableCommunicationDevices
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            if (earpiece != null) {
                routed = runCatching { audio.setCommunicationDevice(earpiece) }.getOrDefault(false)
            }
            runCatching { audio.isSpeakerphoneOn = false }
            val active = runCatching {
                audio.communicationDevice?.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER && !audio.isSpeakerphoneOn
            }.getOrDefault(false)
            return routed || active
        }
    }

    fun isInCall(context: Context): Boolean {
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        return audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
    }
}
