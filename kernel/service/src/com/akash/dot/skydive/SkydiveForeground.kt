package com.akash.dot.skydive

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.*
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import com.akash.dot.GeminiConfig
import com.akash.dot.MainActivity
import com.akash.dot.R
import com.akash.dot.StartWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

class SkydiveForeground : android.app.Service() {
    companion object {
        private val current = MutableStateFlow<SkydiveForeground?>(null)
        val session = current.asStateFlow()
        val active get() = current.value
    }
    private val main = Handler(Looper.getMainLooper())
    private val timing by lazy { JSONObject(assets.open("skydive/timing.json").bufferedReader()
        .use { it.readText() }) }
    private val transport get() = timing.getJSONObject("transport")
    private var remainingMs = -1L
    private var connectedAt: Long? = null
    private val timeout = Runnable { end(getString(R.string.pill_timeout), timedOut = true) }
    private var waitingMessage = ""
    private val start = SystemClock.elapsedRealtime()
    private val meter by lazy { com.akash.dot.Usage(this) }
    private lateinit var ax: SkydiveWindows
    private lateinit var screen: Rect
    private var controls: SkydiveOverlays? = null
    private var gesture: SkydiveGesture? = null
    private var peer: GeminiSession? = null
    private var microphone: SessionMicrophone? = null
    internal val muted get() = microphone?.muted
    private var target: SkydiveWindows.Target? = null
    private var serial = 0L
    private var w = 0
    private var h = 0
    private var lastCaptureSize: Pair<Int, Int>? = null
    private var count = 0
    // Use the encoder clock. Main-thread delivery can batch several callbacks.
    private var secondStart = 0L
    private var inSecond = 0
    private var peak = 0
    @Volatile var generation = -1L
        private set
    private var receiverRegistered = false
    private val locked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = end("Screen locked")
    }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop_clip") {
            if (active === this) peer?.stopFromNotification() else stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == "stop") { end(); stopSelf(); return START_NOT_STICKY }
        if (active != null) return START_NOT_STICKY
        stopService(Intent(this,com.akash.dot.WakeService::class.java))
        val projection = intent?.getParcelableExtra("projection", Intent::class.java)
        val task = intent?.getStringExtra("task")
        val access = SkydiveWindows.instance
        val config = GeminiConfig(this)
        val apiKey = config.apiKey()
        if (access == null || task == null || projection == null || apiKey.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!meter.begin("Gemini Live")) {
            MainActivity.update("Private mode or daily limit reached")
            stopSelf()
            return START_NOT_STICKY
        }
        ax = access
        ax.dismissEndAlert()
        val manager = getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(NotificationChannel("session", getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "session").setSmallIcon(R.drawable.notification_cursor)
            .setContentTitle(getString(R.string.session_active)).setContentText("Tap to stop sharing and control")
            .setContentIntent(stop).setOngoing(true).build()
        val audio = if (task.isEmpty()) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        try {
            startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or audio)
        } catch (_: RuntimeException) {
            meter.finish()
            MainActivity.update("Screen sharing permission expired. Start Live again.")
            stopSelf()
            return START_NOT_STICKY
        }
        microphone = if (task.isEmpty()) SessionMicrophone(
            record = { enabled, applied -> peer?.setRecording(enabled, applied) },
            status = { if (active === this) MainActivity.update(getString(it)) }
        ) else null
        current.value = this
        registerReceiver(locked, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
        try {
            screen = ax.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
            controls = SkydiveOverlays(ax, timing.getJSONObject("overlay").getLong("announcementMs"))
            gesture = SkydiveGesture(ax, screen, controls!!, timing.getJSONObject("input").getLong("skydiveHoldMs"))
            MainActivity.update(getString(R.string.connecting))
            StartWidget.refresh(this)
            val initialSize = captureSize()
            lastCaptureSize = initialSize
            peer = GeminiSession(
                this, ax, projection, initialSize, apiKey,
                config.voiceOutputEnabled, config.captionsEnabled
            ).also { it.start() }
        } catch (_: Exception) { end("Could not start screen sharing. Check app control and try again.") }
        return START_NOT_STICKY
    }

    internal fun captureFeedback(text: String) {
        if (active === this) Toast.makeText(this,text,Toast.LENGTH_SHORT).show()
    }

    internal fun recordingNotice(recording: Boolean) {
        if (active !== this) return
        val stop = PendingIntent.getService(this,0,Intent(this,javaClass).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this,"session").setSmallIcon(R.drawable.notification_cursor)
            .setContentTitle(if (recording) "● DOT · Recording screen" else getString(R.string.session_active))
            .setContentText(if (recording) "Silent MP4 · say stop recording to save" else "Tap to stop sharing and control")
            .setContentIntent(stop).setOngoing(true)
        if (recording) {
            val save = PendingIntent.getService(this,3,Intent(this,javaClass).setAction("stop_clip"),PendingIntent.FLAG_IMMUTABLE)
            note.addAction(Notification.Action.Builder(null,"Stop recording",save).build())
            captureFeedback("Screen recording started · no audio")
        }
        getSystemService(NotificationManager::class.java)?.notify(1,note.build())
    }

    internal fun signal(state: DotState) { if (active === this) controls?.signal(state) }

    internal fun waiting(offline: Boolean) {
        if (active !== this) return
        connectedAt?.let {
            main.removeCallbacks(timeout)
            remainingMs = (remainingMs - (SystemClock.elapsedRealtime() - it)).coerceAtLeast(0L)
            connectedAt = null
        }
        microphone?.disconnect()
        val text = if (offline) "Offline · Live will reconnect automatically" else "Reconnecting to Live…"
        if (waitingMessage == text) return
        waitingMessage = text
        controls?.keepAwake(false)
        controls?.announce(text)
        MainActivity.update(text)
    }

    fun connected(voice: Boolean) {
        if (active !== this || connectedAt != null) return
        val first = remainingMs < 0
        if (first) remainingMs = transport.getLong("skydiveCallMs")
        connectedAt = SystemClock.elapsedRealtime()
        main.postDelayed(timeout, remainingMs)
        waitingMessage = ""
        controls?.keepAwake(true)
        if (first) controls?.connected(voice) else controls?.announce("Live reconnected")
        if (muted == true) signal(DotState.MUTED)
        if (voice) microphone?.connect() else MainActivity.update(getString(R.string.working))
        observe()
        Log.i("DOT", "Connected in ${SystemClock.elapsedRealtime()-start} ms")
    }

    internal val voiceOutputEnabled get() = peer?.voiceOutputEnabled ?: true
    internal val captionsEnabled get() = peer?.captionsEnabled ?: true

    internal fun setMicrophoneMuted(value: Boolean) {
        if (active === this) microphone?.mute(value)
    }

    internal fun setVoiceOutputEnabled(value: Boolean) {
        if (active === this) {
            GeminiConfig(this).voiceOutputEnabled = value
            peer?.setVoiceOutputEnabled(value)
            val status = if (value) "" else if (captionsEnabled) getString(R.string.voice_output_off) else ""
            MainActivity.update(status)
        }
    }

    internal fun setCaptionsEnabled(value: Boolean) {
        if (active === this) {
            GeminiConfig(this).captionsEnabled = value
            peer?.setCaptionsEnabled(value)
        }
    }

    internal fun showCaption(text: String) {
        if (active === this) controls?.announce(text)
    }

    internal fun screenBounds(): Rect? = if (::screen.isInitialized) Rect(screen) else null

    internal fun pointOnly(x: Int, y: Int, label: String): Boolean {
        if (active !== this) return false
        val before = generation
        observe()
        val layer = controls ?: return false
        if (target == null || generation != before || !screen.contains(x,y)) return false
        layer.point(x.toFloat(), y.toFloat(), false)
        layer.announce("Tap · " + label.take(60))
        return true
    }

    internal fun tapExactScreen(x: Int, y: Int, longPress: Boolean, done: (Boolean) -> Unit) {
        if (active !== this) return done(false)
        observe()
        if (target == null || !::screen.isInitialized) return done(false)
        val params = JSONObject()
            .put("x", x)
            .put("y", y)
            .put("mouse_button", if (longPress) "right" else "left")
        gesture?.apply("click", params, screen.width(), screen.height(), done) ?: done(false)
    }

    private fun captureSize() = GeminiToolMapper.captureSize(screen.width(), screen.height())

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::screen.isInitialized) observe()
    }

    fun observe() {
        if (active !== this) return
        val bounds = ax.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
        val resized = bounds != screen
        val next = runCatching { ax.target() }.getOrNull()
        if (!resized && target == next) return
        if (resized) {
            screen.set(bounds)
            val nextSize = captureSize()
            if (nextSize != lastCaptureSize) {
                lastCaptureSize = nextSize
                w = 0
                h = 0
                peer?.resize(nextSize)
            }
        }
        controls?.targetChanged(next != null)
        target = next
        interruptInput()
    }

    fun interruptInput() {
        generation = if (target == null) -1L else ++serial
        gesture?.cancel()
        peer?.interrupt()
    }

    fun frame(epoch: Long, stamp: Long, width: Int, height: Int): Boolean {
        if (active !== this || epoch < 0) return false
        // Ignore stale frames queued from the previous orientation during rotation.
        if ((width > height) != (screen.width() > screen.height())) return false
        // Seamlessly accept updated dimensions on fullscreen/split-screen transitions.
        w = width
        h = height
        if (stamp - secondStart >= 1000) {
            secondStart = stamp
            inSecond = 0
        }
        peak = maxOf(peak, ++inSecond)
        if (++count == 1) Log.i("DOT", "First picture ${w}x$h in ${SystemClock.elapsedRealtime()-start} ms")
        return true
    }

    fun dispatch(method: String, p: JSONObject, done: (Boolean) -> Unit) {
        if (active !== this) return done(false)
        if (method == "drag" && p.optString("phase") == "cancel") {
            gesture?.cancel(p.optLong("gesture_id", -1))
            return done(true)
        }
        observe()
        val window = target ?: return done(false)
        val sameOrientation = w > 0 && h > 0 && ((w > h) == (screen.width() > screen.height()))
        // Allow gestures when a valid non-sensitive window is active at matching orientation,
        // so fleeting animations/toasts don't drop legitimate taps.
        val isGesture = method == "click" || method == "drag" || method == "press_key"
        if (!isGesture && p.optLong("input_window", -1) != generation) return done(false)
        if ((method == "click" || method == "drag") && !sameOrientation) return done(false)
        // Shortcuts and typing can start an action without moving the pointer.
        if (method == "press_key" || method == "type_text") controls?.dismissGreeting()
        try {
            when (method) {
                "skydive_label" -> done(controls?.announce(p.getString("text")) == true)
                "skydive_ink" -> done(controls?.draw(p, w, h) == true)
                "type_text" -> done(SkydiveEditor.apply(ax, window, p, p.getString("text")))
                "press_key" -> done(when (p.getString("key").lowercase()) {
                    "back","esc","escape","browser_back","browserback","alt+left" ->
                        ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    "spotlight" -> {
                        val home = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                        val pkg = home?.activityInfo?.packageName ?: return done(false)
                        ax.startActivity(Intent(Intent.ACTION_ALL_APPS).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    }
                    else -> SkydiveEditor.apply(ax, window, p, null)
                })
                else -> gesture!!.apply(method, p, w, h, done)
            }
        } catch (_: Exception) { done(false) }
    }

    fun end(reason: String? = null, timedOut: Boolean = false, accessDenied: Boolean = false) {
        if (active !== this) return
        current.value = null
        meter.finish()
        ax.clearBinding()
        generation = -1
        main.removeCallbacksAndMessages(null)
        gesture?.cancel()
        if (receiverRegistered) {
            receiverRegistered = false
            runCatching { unregisterReceiver(locked) }
        }
        peer?.close()
        val pillShown = try {
            timedOut && reason != null && controls?.showEndPill(reason) == true
        } catch (e: RuntimeException) {
            Log.w("DOT", "Could not show timeout message", e)
            false
        }
        if (!pillShown) controls?.close()
        StartWidget.refresh(this)
        if (reason == null && count > 0) StartWidget.sessionCompleted(this)
        MainActivity.update(reason.orEmpty())
        val message = reason ?: "Session ended"
        if (reason != null && !pillShown) Toast.makeText(this, reason, Toast.LENGTH_SHORT).show()
        Log.i("DOT", "$message · $count usable frames · peak $peak in one second")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() { end(); super.onDestroy() }
}
