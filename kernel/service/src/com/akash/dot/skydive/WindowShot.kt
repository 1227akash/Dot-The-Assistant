package com.akash.dot.skydive

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import com.akash.dot.canAct
import com.akash.dot.studio
import java.util.concurrent.Executors

/** Only an explicit spoken/typed command may request a one-shot capture. */
internal object WindowShot {
    private val main = Handler(Looper.getMainLooper())
    private val disk = Executors.newSingleThreadExecutor()
    private var busy = false

    fun take(ax: SkydiveWindows, command: CaptureCommand, active: () -> Boolean,
             fallback: (() -> Unit)? = null, done: (Boolean,String) -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (busy) return done(false,"Screenshot already in progress")
        val target = ax.target() ?: return done(false,"Open an unlocked, unprotected app first")
        val touches = ax.touchSequence
        fun allowed() = active() && ax.canAct() && !ax.studio.getBoolean("private",false) &&
            !ax.studio.getBoolean("protective",false)
        fun stable() = allowed() && touches == ax.touchSequence &&
            ax.target()?.let { it.id == target.id && it.app == target.app } == true
        if (!stable()) return done(false,"Capture blocked or screen changed")
        busy = true
        var completed = false
        fun finish(ok: Boolean, detail: String) {
            if (completed) return
            completed = true
            busy = false
            done(ok,detail)
        }
        fun failed(code: Int) {
            if (completed) return
            if (code == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW)
                return finish(false,"Android protects this window from screenshots")
            if (fallback != null && stable()) {
                completed = true
                busy = false
                fallback()
            } else finish(false,"Screenshot unavailable ($code). Check DOT Controls and the active app.")
        }
        // A provider or preview that never replies must not lock out all future commands.
        main.postDelayed({ if (!completed) finish(false,"Screenshot or share timed out. Check Pictures/Screenshots/Dot.") },16000)
        if (command.op == CaptureOp.SHARE_PHOTO) {
            disk.execute {
                val item = runCatching { ScreenFiles(ax).share(command,currentApp=target.app) }.getOrNull()
                main.post {
                    if (completed) return@post
                    if (item == null || !stable()) finish(false,"Check the active app and last screenshot")
                    else MediaPreview.open(ax,item,::allowed,::finish)
                }
            }
            return
        }
        var retried = false
        var received = false
        var displayRetry = false
        fun request() {
            if (completed) return
            if (!stable()) return finish(false,"Screen changed. Try again.")
            val callback = object : AccessibilityService.TakeScreenshotCallback {
                override fun onFailure(errorCode: Int) {
                    if (!retried && errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                        retried = true
                        main.postDelayed({ request() },550)
                    } else if (Build.VERSION.SDK_INT >= 34 && !displayRetry && fallback == null &&
                        errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR &&
                        ax.windows.count { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION } == 1) {
                        displayRetry = true
                        main.postDelayed({ request() },550)
                    } else failed(errorCode)
                }
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    if (completed || !stable()) {
                        buffer.close()
                        return finish(false,"Screen changed. Capture cancelled.")
                    }
                    received = true
                    disk.execute {
                        val files = ScreenFiles(ax)
                        val uri = runCatching {
                            buffer.use {
                                val hw = checkNotNull(Bitmap.wrapHardwareBuffer(it,result.colorSpace))
                                val bitmap = try { checkNotNull(hw.copy(Bitmap.Config.ARGB_8888,false)) }
                                    finally { hw.recycle() }
                                try { files.save(bitmap) } finally { bitmap.recycle() }
                            }
                        }.getOrNull()
                        val share = if (uri != null && command.outbound && allowed())
                            runCatching { files.share(command,uri,target.app) }.getOrNull() else null
                        main.post {
                            if (completed) return@post
                            if (uri == null && fallback != null && stable()) {
                                received = false
                                failed(-3)
                                return@post
                            }
                            when {
                                uri == null -> finish(false,"Could not save screenshot. Check free space.")
                                !command.outbound -> finish(true,"Saved PNG in Pictures/Screenshots/Dot")
                                share == null -> finish(false,"Screenshot saved. Check app, contact or Contacts permission.")
                                !stable() -> finish(false,"Screenshot saved. Sharing cancelled because the screen changed.")
                                else -> MediaPreview.open(ax,share,::allowed,::finish)
                            }
                        }
                    }
                }
            }
            try {
                if (Build.VERSION.SDK_INT >= 34 && !displayRetry)
                    ax.takeScreenshotOfWindow(target.id,ax.mainExecutor,callback)
                else ax.takeScreenshot(Display.DEFAULT_DISPLAY,ax.mainExecutor,callback)
            } catch (_: Exception) { failed(-1) }
        }
        main.postDelayed({ if (!received) failed(-2) },2400)
        request()
    }
}
