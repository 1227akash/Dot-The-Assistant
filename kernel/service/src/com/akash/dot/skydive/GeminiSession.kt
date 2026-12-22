package com.akash.dot.skydive

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import com.akash.dot.GeminiConfig
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Streams mic PCM + JPEG screen frames over Gemini Live API (v1beta BidiGenerateContent)
 * with jitter-buffered 24kHz audio playback and fast Accessibility tool execution. */
internal class GeminiSession(
    private val owner: SkydiveForeground,
    private val ax: SkydiveWindows,
    private val projectionIntent: Intent,
    private var size: Pair<Int, Int>,
    private val apiKey: String,
    initialVoiceOutput: Boolean,
    initialCaptionsEnabled: Boolean
) : AutoCloseable {
    companion object {
        private const val INPUT_RATE = 16_000
        private const val OUTPUT_RATE = 24_000
        private const val OUTPUT_BYTES_PER_SEC = OUTPUT_RATE * 2 // 16-bit mono
        private const val MIC_CHUNK_BYTES = 1280 // 40ms of 16kHz 16-bit LE mono PCM for lower latency
        private const val PREBUFFER_BYTES = OUTPUT_BYTES_PER_SEC * 140 / 1000 // 140ms jitter buffer
        private const val PLAYBACK_BUFFER_BYTES = OUTPUT_BYTES_PER_SEC * 2 // 2.0s ring buffer (prevents underruns)
        private const val FRAME_INTERVAL_MS = 850L
        private const val ACTION_FRAME_DELAY_MS = 150L
        private const val JPEG_QUALITY = 55
        private const val SYSTEM_PROMPT = """You are DOT, a fast, helpful voice assistant living on the user's Android phone.
You can see live screenshots of the phone and hear the user speak. Speak concisely, clearly, and naturally in the same language the user uses (Hindi, Hinglish, English, etc.).
Important rules:
- Background audio from Reels, YouTube, videos, or music may play on the phone. Ignore background media audio and respond only to the user's direct voice commands.
- ALWAYS use open_app(name) to find and open any installed app (never waste time swiping around the home screen looking for icons). If open_app fails, call list_apps() to see exact installed app names.
- For on-screen taps and swipes, all coordinates (x, y, from_x, from_y, to_x, to_y) are normalized from 0 to 1000 (top-left is 0,0; bottom-right is 1000,1000). Aim accurately at the center of the button or text.
- After taking an action, wait for the fresh screenshot before taking the next step.
- Never enter passwords or bypass system permission prompts. Ask the user to complete sensitive steps themselves.
- Call end_session when the user says stop, bye, or asks to close DOT."""
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { Thread(it, "DOT-Gemini-IO") }
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile private var ws: WebSocket? = null
    @Volatile private var closed = false
    @Volatile private var setupReady = false
    @Volatile private var micEnabled = false
    @Volatile var voiceOutputEnabled = initialVoiceOutput
        private set
    @Volatile var captionsEnabled = initialCaptionsEnabled
        private set
    @Volatile private var lastFrameW = 0
    @Volatile private var lastFrameH = 0
    @Volatile private var lastFrameSentAt = 0L
    @Volatile private var lastFrameHash = 0L
    @Volatile private var forceNextFrameAt = 0L

    private val audioManager by lazy { owner.getSystemService(AudioManager::class.java) }
    private var focusRequest: AudioFocusRequest? = null

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var micThread: Thread? = null

    // Dedicated jitter-buffered playback engine to prevent AudioTrack underruns/breaking.
    private val audioLock = Object()
    private val pcmQueue = ConcurrentLinkedQueue<ByteArray>()
    private val queuedBytes = AtomicInteger(0)
    @Volatile private var audioEpoch = 0L
    @Volatile private var turnEnded = false
    @Volatile private var playbackStarted = false
    private var audioTrack: AudioTrack? = null
    private var playbackThread: Thread? = null
    private val captionBuffer = StringBuilder()

    private val sendingFrame = AtomicBoolean(false)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() = finish(null)
    }

    fun start() {
        val url = "${GeminiConfig.WS_BASE}?key=${java.net.URLEncoder.encode(apiKey, "UTF-8")}"
        val request = Request.Builder().url(url).build()
        ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (closed) { webSocket.close(1000, "closed"); return }
                sendSetup(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleMessage(bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!closed) {
                    val msg = when (code) {
                        1000 -> null
                        1007 -> "Gemini rejected the request. Check your API key."
                        1008 -> "Session closed by Gemini (${reason.ifBlank { "policy/timeout" }})"
                        else -> "Gemini disconnected ($code)"
                    }
                    finish(msg)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (closed) return
                val code = response?.code
                Log.w("DOT", "Gemini socket failure (HTTP $code): ${t.javaClass.simpleName}")
                val msg = when (code) {
                    401, 403 -> "Invalid Gemini API key (HTTP $code)."
                    429 -> "Gemini rate limit reached. Try again shortly."
                    else -> "Couldn't connect to Gemini."
                }
                finish(msg)
            }
        })
    }

    private fun sendSetup(socket: WebSocket) {
        val setup = JSONObject().put(
            "setup",
            JSONObject()
                .put("model", GeminiConfig.MODEL)
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("responseModalities", JSONArray().put("AUDIO"))
                        .put(
                            "thinkingConfig",
                            JSONObject().put("thinkingLevel", "MINIMAL")
                        )
                        .put(
                            "speechConfig",
                            JSONObject().put(
                                "voiceConfig",
                                JSONObject().put(
                                    "prebuiltVoiceConfig",
                                    JSONObject().put("voiceName", GeminiConfig.DEFAULT_VOICE)
                                )
                            )
                        )
                )
                .put(
                    "realtimeInputConfig",
                    JSONObject().put(
                        "automaticActivityDetection",
                        JSONObject()
                            .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                            .put("silenceDurationMs", 400)
                    )
                )
                .put("outputAudioTranscription", JSONObject())
                .put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT)))
                )
                .put(
                    "tools",
                    JSONArray().put(
                        JSONObject().put("functionDeclarations", GeminiToolMapper.functionDeclarations())
                    )
                )
        )
        socket.send(setup.toString())
    }

    private fun handleMessage(raw: String) {
        if (closed) return
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return

        if (json.has("setupComplete")) {
            if (!setupReady) {
                setupReady = true
                activate()
            }
            return
        }

        if (json.has("goAway")) {
            finish("Gemini session time limit reached")
            return
        }

        json.optJSONObject("serverContent")?.let { content ->
            if (content.optBoolean("interrupted", false)) {
                flushAudioOutput()
                captionBuffer.setLength(0)
            }
            content.optJSONObject("outputTranscription")?.optString("text")?.let { chunk ->
                if (!voiceOutputEnabled && captionsEnabled && chunk.isNotEmpty()) {
                    captionBuffer.append(chunk)
                    val shown = captionBuffer.toString().trim()
                    if (shown.isNotEmpty()) {
                        val trimmed = if (shown.length > 160) "…" + shown.takeLast(159) else shown
                        main.post { if (!closed) owner.showCaption(trimmed) }
                    }
                }
            }
            content.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until parts.length()) {
                    val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    val mime = inline.optString("mimeType")
                    if (voiceOutputEnabled && mime.startsWith("audio/pcm")) {
                        val b64 = inline.optString("data")
                        if (b64.isNotEmpty()) {
                            val pcm = Base64.decode(b64, Base64.DEFAULT)
                            enqueueAudio(pcm)
                        }
                    }
                }
            }
            if (content.optBoolean("turnComplete", false) || content.optBoolean("generationComplete", false)) {
                synchronized(audioLock) {
                    turnEnded = true
                    audioLock.notifyAll()
                }
                captionBuffer.setLength(0)
            }
        }

        json.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            handleToolCalls(calls)
        }
    }

    private fun handleToolCalls(calls: JSONArray) {
        for (i in 0 until calls.length()) {
            val call = calls.optJSONObject(i) ?: continue
            val id = call.optString("id")
            val name = call.optString("name")
            val args = call.optJSONObject("args") ?: JSONObject()
            executeToolCall(id, name, args)
        }
    }

    private fun executeToolCall(id: String, name: String, args: JSONObject) {
        val action = GeminiToolMapper.map(name, args, owner.generation, lastFrameW, lastFrameH)
        when (action) {
            is GeminiToolMapper.Action.Invalid -> sendToolResponse(id, name, false, action.reason)
            GeminiToolMapper.Action.ListApps -> {
                val apps = queryInstalledApps()
                val names = apps.map { it.label }.distinct().sorted()
                sendToolResponse(id, name, true, names.take(150).joinToString(", "))
            }
            is GeminiToolMapper.Action.OpenApp -> {
                val apps = queryInstalledApps()
                val match = GeminiToolMapper.matchApp(action.query, apps)
                if (match == null) {
                    val sample = apps.map { it.label }.distinct().sorted().take(40).joinToString(", ")
                    sendToolResponse(id, name, false, "App '${action.query}' not found. Installed apps include: $sample")
                } else {
                    main.post {
                        if (closed) return@post
                        val ok = runCatching {
                            val launch = owner.packageManager.getLaunchIntentForPackage(match.packageName)
                                ?: return@runCatching false
                            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            ax.startActivity(launch)
                            true
                        }.getOrDefault(false)
                        if (ok) scheduleQuickFrame()
                        sendToolResponse(id, name, ok, if (ok) "Opened ${match.label}" else "Could not open ${match.label}")
                    }
                }
            }
            GeminiToolMapper.Action.GoHome -> {
                main.post {
                    if (closed) return@post
                    val ok = ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                    scheduleQuickFrame()
                    sendToolResponse(id, name, ok, if (ok) "Went home" else "Could not go home")
                }
            }
            GeminiToolMapper.Action.EndSession -> {
                sendToolResponse(id, name, true, "Ending session")
                main.postDelayed({ finish(null) }, 150L)
            }
            is GeminiToolMapper.Action.Dispatch -> {
                main.post {
                    if (closed) return@post
                    owner.dispatch(action.method, action.params) { ok ->
                        if (ok && action.method in listOf("click", "drag", "type_text", "press_key")) {
                            scheduleQuickFrame()
                        }
                        sendToolResponse(id, name, ok, if (ok) "ok" else "Action was blocked or screen changed")
                    }
                }
            }
        }
    }

    private fun scheduleQuickFrame() {
        lastFrameHash = 0L
        forceNextFrameAt = SystemClock.elapsedRealtime() + ACTION_FRAME_DELAY_MS
    }

    private fun sendToolResponse(id: String, name: String, ok: Boolean, detail: String) {
        if (closed) return
        val response = JSONObject().put(
            "toolResponse",
            JSONObject().put(
                "functionResponses",
                JSONArray().put(
                    JSONObject()
                        .put("id", id)
                        .put("name", name)
                        .put("response", JSONObject().put("ok", ok).put("result", detail))
                )
            )
        )
        sendJson(response.toString())
    }

    private fun sendJson(payload: String) {
        if (closed) return
        val socket = ws ?: return
        io.execute {
            if (!closed) {
                if (!socket.send(payload)) Log.w("DOT", "Failed to send WebSocket message")
            }
        }
    }

    private fun activate() {
        main.post {
            if (closed) return@post
            try {
                if (voiceOutputEnabled) startPlaybackEngine()
                startScreenCapture()
                owner.connected(voice = true)
            } catch (e: Exception) {
                Log.w("DOT", "Activation failed: ${e.javaClass.simpleName}", e)
                finish("Screen capture failed")
            }
        }
    }

    private fun queryInstalledApps(): List<GeminiToolMapper.InstalledApp> {
        val pm = owner.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            pm.queryIntentActivities(intent, 0).mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == owner.packageName) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (label.isEmpty()) return@mapNotNull null
                GeminiToolMapper.InstalledApp(label, pkg)
            }.distinctBy { it.packageName }
        }.getOrDefault(emptyList())
    }

    private fun requestDuckFocus() {
        val mgr = audioManager ?: return
        if (focusRequest != null) return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener { }
            .build()
        val result = runCatching { mgr.requestAudioFocus(req) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focusRequest = req
    }

    private fun abandonDuckFocus() {
        val mgr = audioManager ?: return
        val req = focusRequest ?: return
        focusRequest = null
        runCatching { mgr.abandonAudioFocusRequest(req) }
    }

    fun setVoiceOutputEnabled(enabled: Boolean) {
        if (closed || voiceOutputEnabled == enabled) return
        voiceOutputEnabled = enabled
        if (enabled) {
            if (setupReady) startPlaybackEngine()
        } else {
            flushAudioOutput()
        }
    }

    fun setCaptionsEnabled(enabled: Boolean) {
        captionsEnabled = enabled
        if (!enabled) captionBuffer.setLength(0)
    }

    private fun startPlaybackEngine() {
        synchronized(audioLock) {
            if (audioTrack != null || closed) return
            val minBuf = AudioTrack.getMinBufferSize(
                OUTPUT_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufSize = maxOf(minBuf * 4, PLAYBACK_BUFFER_BYTES)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(OUTPUT_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(bufSize)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
            audioTrack = track
            playbackStarted = false
            turnEnded = false
            playbackThread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                while (!closed) {
                    val myEpoch: Long
                    val chunk: ByteArray?
                    synchronized(audioLock) {
                        while (!closed) {
                            val buffered = queuedBytes.get()
                            val readyToPlay = playbackStarted && buffered > 0
                            val readyToStart = !playbackStarted && (buffered >= PREBUFFER_BYTES || (turnEnded && buffered > 0))
                            if (readyToPlay || readyToStart) break
                            if (playbackStarted && buffered == 0 && turnEnded) {
                                // Smoothly pause once the entire turn has finished draining.
                                runCatching {
                                    audioTrack?.pause()
                                    audioTrack?.flush()
                                }
                                playbackStarted = false
                                turnEnded = false
                            }
                            audioLock.wait(250L)
                        }
                        if (closed) break
                        myEpoch = audioEpoch
                        chunk = pcmQueue.poll()
                        if (chunk != null) queuedBytes.addAndGet(-chunk.size)
                        if (!playbackStarted && chunk != null) {
                            runCatching { audioTrack?.play() }
                            playbackStarted = true
                        }
                    }
                    if (chunk != null && myEpoch == audioEpoch && !closed) {
                        val tr = synchronized(audioLock) { audioTrack }
                        if (tr != null && myEpoch == audioEpoch && tr.playState == AudioTrack.PLAYSTATE_PLAYING) {
                            var offset = 0
                            while (offset < chunk.size && myEpoch == audioEpoch && !closed) {
                                val written = tr.write(chunk, offset, chunk.size - offset, AudioTrack.WRITE_BLOCKING)
                                if (written <= 0) break
                                offset += written
                            }
                        }
                    }
                }
            }, "DOT-Audio-Out").apply { start() }
        }
    }

    private fun enqueueAudio(pcm: ByteArray) {
        if (closed || pcm.isEmpty() || !voiceOutputEnabled) return
        synchronized(audioLock) {
            if (audioTrack == null) startPlaybackEngine()
            turnEnded = false
            pcmQueue.offer(pcm)
            queuedBytes.addAndGet(pcm.size)
            audioLock.notifyAll()
        }
    }

    private fun flushAudioOutput() {
        synchronized(audioLock) {
            audioEpoch++
            pcmQueue.clear()
            queuedBytes.set(0)
            turnEnded = false
            playbackStarted = false
            audioTrack?.let { tr ->
                runCatching {
                    tr.pause()
                    tr.flush()
                }
            }
            audioLock.notifyAll()
        }
    }

    @SuppressLint("MissingPermission")
    fun setRecording(enabled: Boolean, applied: () -> Unit) {
        if (closed || (enabled && owner.muted != false)) return
        micEnabled = enabled
        if (enabled) {
            // Duck background Reels/YouTube/music so DOT hears the user clearly.
            requestDuckFocus()
            if (micThread == null) startMicLoop()
        } else {
            abandonDuckFocus()
            val endMsg = JSONObject().put("realtimeInput", JSONObject().put("audioStreamEnd", true))
            sendJson(endMsg.toString())
        }
        main.post { if (!closed) applied() }
    }

    @SuppressLint("MissingPermission")
    private fun startMicLoop() {
        val minBuf = AudioRecord.getMinBufferSize(
            INPUT_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                INPUT_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, MIC_CHUNK_BYTES * 4)
            )
        } catch (e: Exception) {
            Log.w("DOT", "AudioRecord init failed", e)
            finish("Could not start microphone")
            return
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            finish("Could not start microphone")
            return
        }
        val sessionId = record.audioSessionId
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = runCatching {
                AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = runCatching {
                NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        audioRecord = record
        record.startRecording()
        micThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val buf = ByteArray(MIC_CHUNK_BYTES)
            while (!closed) {
                val read = record.read(buf, 0, buf.size)
                if (read > 0 && micEnabled && setupReady && !closed) {
                    val b64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
                    val msg = JSONObject().put(
                        "realtimeInput",
                        JSONObject().put(
                            "audio",
                            JSONObject()
                                .put("data", b64)
                                .put("mimeType", "audio/pcm;rate=16000")
                        )
                    )
                    sendJson(msg.toString())
                }
            }
        }, "DOT-Mic").apply { start() }
    }

    private fun startScreenCapture() {
        val mgr = owner.getSystemService(MediaProjectionManager::class.java)!!
        val proj = mgr.getMediaProjection(android.app.Activity.RESULT_OK, projectionIntent)
            ?: error("MediaProjection denied")
        projection = proj
        val thread = HandlerThread("DOT-Screen").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler
        proj.registerCallback(projectionCallback, handler)
        createDisplay(size.first, size.second, handler)
    }

    private fun quickHash(bytes: ByteArray): Long {
        var h = 1125899906842597L
        val step = maxOf(1, bytes.size / 128)
        var i = 0
        while (i < bytes.size) {
            h = 31L * h + bytes[i]
            i += step
        }
        return h xor bytes.size.toLong()
    }

    private fun createDisplay(w: Int, h: Int, handler: Handler) {
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ ir ->
            val image = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = SystemClock.elapsedRealtime()
                val epoch = owner.generation
                val forced = forceNextFrameAt in 1..now
                if (closed || !setupReady || epoch < 0) return@setOnImageAvailableListener
                if (!forced && now - lastFrameSentAt < FRAME_INTERVAL_MS) return@setOnImageAvailableListener
                if (!sendingFrame.compareAndSet(false, true)) return@setOnImageAvailableListener
                if (forced) forceNextFrameAt = 0L
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * image.width
                val bitmap = Bitmap.createBitmap(
                    image.width + rowPadding / pixelStride,
                    image.height,
                    Bitmap.Config.ARGB_8888
                )
                bitmap.copyPixelsFromBuffer(plane.buffer)
                val cropped = if (bitmap.width != image.width || bitmap.height != image.height) {
                    Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height).also { bitmap.recycle() }
                } else bitmap
                val out = ByteArrayOutputStream()
                cropped.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                val frameW = cropped.width
                val frameH = cropped.height
                cropped.recycle()
                val jpeg = out.toByteArray()
                val hash = quickHash(jpeg)
                if (!forced && hash == lastFrameHash && now - lastFrameSentAt < 4000L) {
                    sendingFrame.set(false)
                    return@setOnImageAvailableListener
                }
                lastFrameHash = hash
                lastFrameSentAt = now
                main.post {
                    if (!closed && owner.frame(epoch, now, frameW, frameH)) {
                        lastFrameW = frameW
                        lastFrameH = frameH
                        val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
                        val msg = JSONObject().put(
                            "realtimeInput",
                            JSONObject().put(
                                "video",
                                JSONObject()
                                    .put("data", b64)
                                    .put("mimeType", "image/jpeg")
                            )
                        )
                        sendJson(msg.toString())
                    }
                    sendingFrame.set(false)
                }
            } catch (_: Exception) {
                sendingFrame.set(false)
            } finally {
                image.close()
            }
        }, handler)

        val density = owner.resources.displayMetrics.densityDpi
        virtualDisplay = projection?.createVirtualDisplay(
            "DOT-screen",
            w,
            h,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
    }

    fun resize(next: Pair<Int, Int>) {
        if (closed || next == size) return
        size = next
        val handler = captureHandler ?: return
        handler.post {
            if (closed) return@post
            runCatching { virtualDisplay?.release() }
            runCatching { imageReader?.close() }
            virtualDisplay = null
            imageReader = null
            lastFrameW = 0
            lastFrameH = 0
            lastFrameHash = 0L
            runCatching { createDisplay(next.first, next.second, handler) }
                .onFailure { finish("Screen resize failed") }
        }
    }

    fun interrupt() {
        // Barge-in playback flush is driven by serverContent.interrupted.
    }

    private fun finish(reason: String?) {
        main.post { if (!closed) owner.end(reason) }
    }

    override fun close() {
        if (closed) return
        closed = true
        micEnabled = false
        setupReady = false
        runCatching { ws?.close(1000, "Session ended") }
        ws = null
        abandonDuckFocus()
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        micThread = null
        synchronized(audioLock) {
            audioEpoch++
            pcmQueue.clear()
            queuedBytes.set(0)
            audioLock.notifyAll()
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.flush() }
            runCatching { audioTrack?.release() }
            audioTrack = null
        }
        playbackThread = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { projection?.unregisterCallback(projectionCallback) }
        runCatching { projection?.stop() }
        projection = null
        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null
        io.shutdownNow()
        client.dispatcher.executorService.shutdown()
    }
}
