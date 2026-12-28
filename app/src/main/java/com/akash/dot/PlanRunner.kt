package com.akash.dot

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.*
import android.provider.AlarmClock

internal class PlanRunner(private val host: StudioActivity, private val steps: List<String>) {
    private var job: Job? = null
    private var failure: String? = null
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
                    failure = null
                    job = CoroutineScope(Dispatchers.Main).launch { advance() }
                }
            }
        }
        render()
    }

    fun pause() {
        job?.cancel()
        job = null
        running = false
        if (dialog.isShowing) render()
    }

    fun close() { pause(); dialog.dismiss() }

    private fun render() {
        val done = history.size == steps.size
        dialog.setTitle(if (done) "Finished" else "Plan · ${history.size}/${steps.size}")
        dialog.setMessage(steps.mapIndexed { i, line ->
            "${i + 1}. $line" + ((history.getOrNull(i) ?: failure?.takeIf { i == history.size })?.let { "\n    $it" } ?: "")
        }.joinToString("\n\n") + "\n\nCalls open the dialer. Return here to resume after opening another app.")
        dialog.getButton(-1).text = when {
            done -> "Done"
            running -> "Pause"
            failure != null -> "Retry"
            history.isEmpty() -> "Run all"
            else -> "Resume"
        }
    }

    private suspend fun advance() {
        while (running && dialog.isShowing && StudioActivity.visible === host && history.size < steps.size) {
            val result = host.executeStep(steps[history.size], batch = true)
            currentCoroutineContext().ensureActive()
            if (result.outcome == Outcome.FAILED) {
                failure = result.message
                break
            }
            history.add(result.message)
            if (result.outcome == Outcome.OPENED || history.size == steps.size) break
            render()
            // Keep Pause reachable without waiting nearly a second between simple local steps.
            delay(160)
        }
        running = false
        if (dialog.isShowing) render()
    }
}

internal suspend fun StudioActivity.executeStep(line: String, batch: Boolean): StepResult = try {
    runStep(line.trim(),batch)
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    StepResult("Could not run step. Check the app and permissions.", Outcome.FAILED)
}

private suspend fun StudioActivity.runStep(line: String, batch: Boolean): StepResult {
    val intent = when (line.trim().lowercase()) {
        "weather" -> if (studio.getBoolean("private",false)) return StepResult("Weather needs online access",Outcome.FAILED) else Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=weather"))
        "maps" -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0"))
        "music" -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
        "reminders" -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
        "dnd" -> Intent("android.settings.ZEN_MODE_SETTINGS")
        else -> return runLocal(line, batch)
    }
    startActivity(intent)
    return StepResult("Opened · finish in the other app", Outcome.OPENED)
}
