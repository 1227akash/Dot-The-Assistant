package com.akash.dot

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock

internal class PlanRunner(private val host: StudioActivity, private val steps: List<String>) {
    private val stepQueue = Handler(Looper.getMainLooper())
    private val history = mutableListOf<String>()
    private var running = false
    private val dialog = AlertDialog.Builder(host)
        .setTitle("Review ${steps.size} steps")
        .setMessage("")
        .setPositiveButton("Run all", null)
        .setNegativeButton("Cancel", null)
        .setOnDismissListener { pause() }
        .create()

    fun show() {
        dialog.show()
        dialog.getButton(-1).apply {
            filterTouchesWhenObscured = true
            setOnClickListener {
                if (history.size == steps.size) dialog.dismiss()
                else if (running) pause()
                else if (StudioActivity.visible === host) {
                    running = true
                    render()
                    stepQueue.post { advance() }
                }
            }
        }
        render()
    }

    fun pause() {
        stepQueue.removeCallbacksAndMessages(null)
        running = false
        if (dialog.isShowing) render()
    }

    fun close() { pause(); dialog.dismiss() }

    private fun render() {
        val done = history.size == steps.size
        dialog.setTitle(if (done) "Finished" else "Plan · ${history.size}/${steps.size}")
        dialog.setMessage(steps.mapIndexed { i, line ->
            "${i + 1}. $line" + (history.getOrNull(i)?.let { "\n    $it" } ?: "")
        }.joinToString("\n\n") + "\n\nCalls open the dialer. Return here to resume after opening another app.")
        dialog.getButton(-1).text = when {
            done -> "Done"
            running -> "Pause"
            history.isEmpty() -> "Run all"
            else -> "Resume"
        }
    }

    private fun advance() {
        if (!running || !dialog.isShowing || StudioActivity.visible !== host) return pause()
        val line = steps[history.size]
        var success = false
        val result = runCatching { host.runStep(line, batch = true) { success = true } }.getOrElse {
            "Could not run step. Check the app and permissions."
        }
        history.add(result)
        if (!success || history.size == steps.size) pause()
        else {
            render()
            stepQueue.postDelayed({ advance() }, 850)
        }
    }
}

internal fun StudioActivity.runStep(line: String, batch: Boolean, next: () -> Unit = {}): String {
    val intent = when (line.trim().lowercase()) {
        "weather" -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=weather"))
        "maps" -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0"))
        "music" -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
        "reminders" -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
        "dnd" -> Intent("android.settings.ZEN_MODE_SETTINGS")
        else -> return runLocal(line, batch, next)
    }
    startActivity(intent)
    return "Opened · finish in the other app"
}
