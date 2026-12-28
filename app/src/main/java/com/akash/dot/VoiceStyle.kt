package com.akash.dot

internal object VoiceStyle {
    val voices = listOf("Puck","Kore","Aoede","Charon","Fenrir")
    val languages = listOf("Device default","hi-IN","en-IN","en-US")
    val speeds = listOf("0.85","1.0","1.15","1.3")
    fun level(rms: Float): Float = if (rms.isFinite()) ((rms + 2f)/14f).coerceIn(0f,1f) else 0f
}
