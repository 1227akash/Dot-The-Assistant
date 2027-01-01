package com.akash.dot

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.hardware.camera2.*
import android.media.AudioManager
import android.net.Uri
import android.os.*
import android.provider.AlarmClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.media.AudioRecord
import android.media.AudioFormat
import android.media.MediaRecorder
import android.widget.Toast
import com.akash.dot.skydive.CaptureCommand
import com.akash.dot.skydive.Destination
import com.akash.dot.skydive.ChatRequest
import com.akash.dot.skydive.ChatOpener
import com.akash.dot.skydive.WindowShot
import com.akash.dot.skydive.SkydiveWindows
import com.akash.dot.skydive.CaptureOp
import com.akash.dot.skydive.ScreenFiles
import com.akash.dot.skydive.DeviceControls
import com.akash.dot.skydive.GeminiToolMapper
import com.akash.dot.skydive.SkydiveForeground

internal object LocalCommands {
    data class VolumeRequest(val action: DeviceControls.VolumeAction, val stream: String = "auto", val level: Int? = null)

    fun wake(heard: String, phrase: String): String? {
        val prefix = phrase.trim()
        if (prefix.length < 2 || !heard.startsWith(prefix, true)) return null
        return if (heard.length == prefix.length || heard[prefix.length] in " ,.") heard.drop(prefix.length).trimStart(' ', ',', '.') else null
    }

    private val equation = Regex("""(-?\d+(?:\.\d+)?)\s*([+*/×÷-])\s*(-?\d+(?:\.\d+)?)""")
    fun calculate(input: String): String? {
        val match = equation.matchEntire(input.trim()) ?: return null
        val (a, op, b) = match.destructured
        val x = a.toDouble()
        val y = b.toDouble()
        val value = when(op) {
            "+" -> x+y
            "-" -> x-y
            "*","×" -> x*y
            else -> x/y
        }
        return if (value.isFinite()) value.toString().removeSuffix(".0") else "Undefined"
    }

    private val timerPattern = Regex("""timer (\d{1,4})(?: minutes?)?""")
    fun minutes(text: String) = timerPattern.matchEntire(text)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..1440 }

    fun extractCallTarget(raw: String) = VoiceCommand.callTarget(raw)

    private val whitespace = Regex("""\s+""")
    private val percentages = Regex("""-?\d+(?:\.\d+)?""")
    private val speakerOff = setOf("off","band","bando","disable","hata","बंद","हटाओ")
    private val speakerOn = setOf("on","me","mein","par","pe","karo","kardo","put","enable","चालू","ऑन","पर","करो")
    private val volumeWords = setOf("volume","vol","awaaz","aawaz","awaz","आवाज़","आवाज","वॉल्यूम")
    /** Parses English, Hindi, or Hinglish speakerphone commands. */
    fun speakerCommand(raw: String): Boolean? {
        val t = raw.trim().lowercase().trimEnd('.','।','!','?').replace(whitespace, " ")
        if (t.isEmpty()) return null
        val hasSpeaker = t.contains("speaker") || t.contains("specker") || t.contains("spacker") ||
            t.contains("स्पीकर") || t.contains("handsfree") || t.contains("hands-free")
        if (t in setOf("earpiece", "normal mode", "handset")) return false
        if (!hasSpeaker) return null
        val words = t.split(" ")
        return when {
            words.any { it in speakerOff } -> false
            words.any { it in speakerOn } -> true
            else -> null
        }
    }

    /** Parses English, Hindi, or Hinglish volume commands including percentages and stream selection. */
    fun volumeCommand(raw: String): VolumeRequest? {
        val t = raw.trim().lowercase().trimEnd('.','।','!','?').replace(whitespace, " ")
        val stream = when {
            t.contains("ring") || t.contains("ringer") -> "ring"
            t.contains("call") || t.contains("voice") -> "call"
            t.contains("alarm") -> "alarm"
            t.contains("media") || t.contains("music") -> "media"
            else -> "auto"
        }
        if (t in setOf("mute", "volume mute", "mute volume", "silent")) {
            return VolumeRequest(DeviceControls.VolumeAction.MUTE, stream)
        }
        if (t in setOf("unmute", "volume unmute", "unmute volume")) {
            return VolumeRequest(DeviceControls.VolumeAction.UNMUTE, stream)
        }
        if (t.split(' ').none { it in volumeWords }) return null
        val number = percentages.find(t)
        if (number != null) {
            val level = number.value.toIntOrNull() ?: return null
            if (level !in 0..100 || number.next() != null) return null
            return VolumeRequest(DeviceControls.VolumeAction.SET,stream,level)
        }
        return when {
            listOf("full", "max", "maximum", "100").any { t.contains(it) } ->
                VolumeRequest(DeviceControls.VolumeAction.MAX, stream)
            t.contains("unmute") -> VolumeRequest(DeviceControls.VolumeAction.UNMUTE, stream)
            t.contains("mute") || t.contains("zero") || t.contains("band") || t.contains("बंद") ->
                VolumeRequest(DeviceControls.VolumeAction.MUTE, stream)
            listOf("up", "badha", "badhao", "tez", "zyada", "jyada", "increase", "higher", "louder", "बढ़ा", "तेज").any { t.contains(it) } ->
                VolumeRequest(DeviceControls.VolumeAction.UP, stream)
            listOf("down", "kam", "low", "lower", "decrease", "dheere", "dhire", "soft", "quieter", "कम", "धीमे").any { t.contains(it) } ->
                VolumeRequest(DeviceControls.VolumeAction.DOWN, stream)
            else -> null
        }
    }
}

internal enum class Outcome { DONE, OPENED, FAILED }
internal data class StepResult(val message: String, val outcome: Outcome = Outcome.DONE)

internal suspend fun StudioActivity.runLocal(raw: String, batch: Boolean = false): StepResult {
    fun fail(message: String) = StepResult(message,Outcome.FAILED)
    val text = raw.trim().lowercase()
    ChatRequest.parse(raw)?.let { request ->
        if (batch || !canAct() || studio.getBoolean("private",false) || studio.getBoolean("protective",false))
            return fail("Use one command outside Private or Protective mode")
        val ax = SkydiveWindows.instance ?: return fail("Enable DOT Controls to verify chats")
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            ChatOpener.open(ax,request,{ continuation.isActive }) { ok, detail ->
                if (continuation.isActive) {
                    Toast.makeText(ax,detail,Toast.LENGTH_SHORT).show()
                    continuation.resumeWith(Result.success(StepResult(detail,if (ok) Outcome.OPENED else Outcome.FAILED)))
                }
            }
        }
    }
    val capture = CaptureCommand.parse(raw)
    if (capture == null) VoiceCommand.message(raw)?.let { message ->
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS),31)
            return fail("Allow Contacts and repeat the command")
        }
        val contact = withContext(Dispatchers.IO) { lookupNumber(message.recipient) }
            ?: return fail("No unique number. Say the full contact name.")
        return SendCommand.start(this,message,contact,batch)
    }
    capture?.let { command ->
        if (command.op == CaptureOp.PHOTO ||
            (command.op == CaptureOp.SHARE_PHOTO && command.destination == Destination.CURRENT)) {
                val ax = SkydiveWindows.instance ?: return fail("Enable DOT Controls in Accessibility")
                if (batch || !canAct() || studio.getBoolean("protective",false) || studio.getBoolean("private",false))
                    return fail("Use one command outside Private or Protective mode")
                if (!moveTaskToBack(true)) return fail("Open the app first and use the wake word")
                ax.mainExecutor.execute {
                    Handler(Looper.getMainLooper()).postDelayed({
                        WindowShot.take(ax,command,{ SkydiveWindows.instance === ax }) { _, detail ->
                            Toast.makeText(ax,detail,Toast.LENGTH_LONG).show()
                        }
                    },600)
                }
                return StepResult("Capturing the app behind Dot",Outcome.OPENED)
            }
        when (command.op) {
            CaptureOp.PAUSE -> {
                val audio = getSystemService(AudioManager::class.java) ?: return fail("Player unavailable")
                val now = SystemClock.uptimeMillis()
                for (event in listOf(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.ACTION_UP)) {
                    audio.dispatchMediaKeyEvent(android.view.KeyEvent(now,now,event,android.view.KeyEvent.KEYCODE_MEDIA_PAUSE,0))
                }
                return StepResult("Pause requested")
            }
            CaptureOp.SHARE_PHOTO, CaptureOp.SHARE_VIDEO -> {
                if (batch || studio.getBoolean("protective",false) || studio.getBoolean("private",false))
                    return fail("Use a single command outside Private or Protective mode")
                val share = withContext(Dispatchers.IO) {
                    runCatching { ScreenFiles(applicationContext).share(command) }.getOrNull()
                } ?: return fail("Check your last Dot capture, full contact name and WhatsApp")
                if (!canAct()) return fail("Unlock to share")
                val controls = com.akash.dot.skydive.SkydiveWindows.instance
                if (controls == null) startActivity(share.intent)
                else com.akash.dot.skydive.MediaPreview.open(controls,share,{ true }) { _, detail ->
                    Toast.makeText(applicationContext,detail,Toast.LENGTH_LONG).show()
                }
                return StepResult("Opening capture for sharing",Outcome.OPENED)
            }
            else -> return fail("Start Dot Live and allow screen sharing, then repeat your command")
        }
    }
    val answer = if (Recall.topic(text) != null) withContext(Dispatchers.IO) { localAnswer(raw) } else localAnswer(raw)
    answer?.let { return StepResult(it) }
    if (text.startsWith("note ")) {
        return withContext(Dispatchers.IO) {
            val notes = GeminiConfig(this@runLocal,"local_notes")
            synchronized(noteLock) {
                val old = notes.apiKey()
                check(old != null || !notes.hasKey)
                val value = listOfNotNull(old,raw.trim().drop(5)).joinToString("\n")
                if (value.length > 4000) fail("Notes full. Edit in Memory first.")
                else { notes.saveKey(value); StepResult("Note saved") }
            }
        }
    }
    com.akash.dot.skydive.VideoActions.query(raw)?.let { title ->
        if (studio.getBoolean("private",false)) return fail("YouTube search needs online access")
        val auto = !batch && !studio.getBoolean("protective",false)
        var result = StepResult("Looking for a matching YouTube video…",Outcome.OPENED)
        val app = applicationContext
        com.akash.dot.skydive.VideoActions.launch(this,title,auto) { ok, detail ->
            result = StepResult(detail,if (ok) Outcome.OPENED else Outcome.FAILED)
            Toast.makeText(app,detail,Toast.LENGTH_SHORT).show()
        }
        return result
    }
    if (text.startsWith("open ")) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val info = withContext(Dispatchers.IO) {
            packageManager.queryIntentActivities(launcher,0).singleOrNull {
                it.loadLabel(packageManager).toString().equals(text.drop(5).trim(),true)
            }?.activityInfo
        } ?: return fail("Use the exact, unique app name")
        startActivity(launcher.setClassName(info.packageName,info.name))
        val ax = SkydiveWindows.instance
        if (ax != null) {
            repeat(15) {
                kotlinx.coroutines.delay(160)
                if (ax.target()?.app == info.packageName)
                    return StepResult("Verified on screen · " + raw.trim().drop(5),Outcome.OPENED)
            }
            return fail("App launch could not be verified")
        }
        return StepResult("Launch requested. Enable DOT Controls to verify.",Outcome.OPENED)
    }
    LocalCommands.speakerCommand(raw)?.let { on ->
        val ok = DeviceControls.setSpeakerphone(this, on)
        return if (ok) StepResult(if (on) "Speaker turned ON" else "Speaker turned OFF")
        else fail("Could not switch speaker. Try the call screen.")
    }
    LocalCommands.volumeCommand(raw)?.let { req ->
        val result = DeviceControls.adjustVolume(this,req.action,req.stream,req.level)
        return if (result == "Audio unavailable") fail(result) else StepResult(result)
    }
    LocalCommands.extractCallTarget(raw)?.let { target ->
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            val permissions = if (batch || studio.getBoolean("protective",false)) arrayOf(Manifest.permission.READ_CONTACTS)
                else arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
            requestPermissions(permissions,31)
            return fail("Allow Contacts and retry")
        }
        val match = withContext(Dispatchers.IO) { lookupNumber(target, forCall = true) }
        return VoiceDial.start(this,target,match,batch)
    }
    val minutes = LocalCommands.minutes(text)
    when {
        text == "alarm" -> startActivity(Intent(AlarmClock.ACTION_SET_ALARM))
        minutes != null -> startActivity(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH,minutes*60))
        text in listOf("torch on","torch off") -> {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.CAMERA),30)
                return fail("Grant camera permission, then retry")
            }
            val camera = getSystemService(CameraManager::class.java)!!
            val id = withContext(Dispatchers.IO) {
                camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE)==true }
            } ?: return fail("No flash")
            camera.setTorchMode(id,text.endsWith("on"))
            return StepResult("Torch " + text.substringAfter(' '))
        }
        else -> return fail("Unknown command · check the examples")
    }
    return StepResult("Requested · check any system prompt",Outcome.OPENED)
}
private val noteLock = Any()

/** Device-only speech. Never dispatch a command from background audio. */
class WakeService : Service() {
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { finishListening() }
    }
    override fun onCreate() {
        super.onCreate()
        registerReceiver(screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF),RECEIVER_NOT_EXPORTED)
    }
    private val handler = Handler(Looper.getMainLooper())
    private var worker: Thread? = null
    private var busy = false
    @Volatile private var stopped = false
    private fun finishListening() {
        stopped = true
        stopSelf()
    }
    private var awaitingWakeCommand = false
    private var single = false
    private var routed = false
    private val audio by lazy { getSystemService(AudioManager::class.java)!! }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop" || SkydiveForeground.active != null || studio.getBoolean("private",false)) {
            finishListening()
            return START_NOT_STICKY
        }
        if (worker != null) return START_NOT_STICKY
        single = intent?.action == "once"
        val manager = getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(NotificationChannel("wake","Local voice",NotificationManager.IMPORTANCE_DEFAULT))
        val stop = PendingIntent.getService(this,1,Intent(this,javaClass).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        startForeground(45,Notification.Builder(this,"wake").setSmallIcon(R.drawable.notification_cursor)
            .setContentTitle("Dot · on-device microphone").setContentText("Tap to stop listening")
            .setContentIntent(stop).setOngoing(true).build())
        runCatching {
            if (studio.getBoolean("headset",false)) {
                val headset = audio.availableCommunicationDevices.firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET }
                routed = headset != null && audio.setCommunicationDevice(headset)
                if(!routed) Toast.makeText(this,"Headset unavailable · using default microphone",Toast.LENGTH_SHORT).show()
            }
            handler.postDelayed({ finishListening() },if (single) 20000L else if (studio.getBoolean("eco",false)) 60000L else 300000L)
            worker = Thread(::listen, "Dot-TinyASR").apply { start() }
        }.onFailure { finishListening() }
        return START_NOT_STICKY
    }
    private fun allowed() = !stopped && SkydiveForeground.active == null &&
        !studio.getBoolean("private", false) &&
        !getSystemService(KeyguardManager::class.java)!!.isDeviceLocked &&
        getSystemService(PowerManager::class.java)!!.isInteractive

    @android.annotation.SuppressLint("MissingPermission")
    private fun listen() {
        try {
            TinySpeech(this).use { speech ->
                if (!allowed()) return
                val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(32000, AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT)))
                try {
                    mic.startRecording()
                    check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    val data = ShortArray(480)
                    var frames = 0
                    while (allowed()) {
                        val n = mic.read(data, 0, data.size)
                        check(n > 0)
                        if (!allowed()) break
                        if (++frames % 3 == 0) {
                            var power = 0.0
                            for (i in 0 until n) power += data[i].toDouble() * data[i]
                            val level = (10 * kotlin.math.log10(1 + power / n) - 43).toFloat()
                            handler.post { if (!stopped) StudioActivity.visible?.amplitude(level) }
                        }
                        speech.accept(data, n, { words ->
                            handler.post {
                                if (allowed() && !busy && (single || wake(words) != null))
                                    StudioActivity.visible?.previewVoice(words)
                            }
                        }) { words -> handler.post { if (!busy) onFinal(words) } }
                    }
                } finally {
                    mic.release()
                }
            }
        } catch (_: Exception) {
            reportFailure()
        } catch (_: LinkageError) {
            reportFailure()
        } finally {
            handler.post { if (!stopped) finishListening() }
        }
    }

    private fun reportFailure() {
        handler.post {
            if (!stopped) Toast.makeText(this, "Check microphone access and TinyASR models", Toast.LENGTH_LONG).show()
        }
    }

    private fun wake(text: String): String? {
        val phrase = studio.getString("phrase", "Hey Dot")!!
        return LocalCommands.wake(text, phrase) ?: if (phrase.equals("Hey Dot", true))
            LocalCommands.wake(text, "हे डॉट") else null
    }

    private fun onFinal(words: String) {
        if (!allowed()) return finishListening()
        val text = words.trimEnd('.', '!', '?', '।', ' ')
        // TinyASR's end-of-turn probability is not recognition confidence.
        val confidence: Float? = null
        if (text.isBlank()) return
        val wake = wake(text)
        val command = wake ?: if (single) text.trim() else return
        if (command.isBlank()) {
            if (!single && VoiceCommand.reliable(confidence)) {
                awaitingWakeCommand = true
                single = true
                handler.postDelayed({ finishListening() },12000)
                return
            }
            return finishListening()
        }
        StudioActivity.visible?.let {
            it.heard(command,VoiceCommand.reliable(confidence))
            return finishListening()
        }
        busy = true
        val photo = CaptureCommand.parse(command)
        val ax = SkydiveWindows.instance
        val chat = ChatRequest.parse(command)
        val awakened = wake != null || awaitingWakeCommand
        fun resumeWake() {
            if (single || stopped) return finishListening()
            handler.postDelayed({ busy = false },400)
        }
        val call = VoiceCommand.callTarget(command)
        if (awakened && call != null && VoiceCommand.reliable(confidence) &&
            studio.getBoolean("instantVoice",true) && !studio.getBoolean("protective",false) &&
            checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            val requestedAt = SystemClock.elapsedRealtime()
            Thread({
                val match = runCatching { lookupNumber(call,forCall=true) }.getOrNull()
                handler.post {
                    if (stopped || SkydiveForeground.active != null || studio.getBoolean("private",false) ||
                        SystemClock.elapsedRealtime()-requestedAt > 7000) return@post finishListening()
                    val result = VoiceDial.start(ax ?: this,call,match)
                    Toast.makeText(applicationContext,result.message,Toast.LENGTH_SHORT).show()
                    finishListening()
                }
            },"DOT-RecentCall").start()
            return
        }
        if (ax != null && awakened && chat != null && VoiceCommand.reliable(confidence) &&
            studio.getBoolean("instantVoice",true) && !studio.getBoolean("protective",false)) {
            ChatOpener.open(ax,chat,{ !stopped && SkydiveWindows.instance === ax }) { _, detail ->
                Toast.makeText(ax,detail,Toast.LENGTH_SHORT).show()
                resumeWake()
            }
            return
        }
        if (ax != null && awakened && photo != null && photo.op in setOf(CaptureOp.PHOTO,CaptureOp.SHARE_PHOTO) && VoiceCommand.reliable(confidence) &&
            studio.getBoolean("instantVoice",true) && !studio.getBoolean("protective",false)) {
            WindowShot.take(ax,photo,{ !stopped && SkydiveWindows.instance === ax }) { _, detail ->
                Toast.makeText(ax,detail,Toast.LENGTH_LONG).show()
                resumeWake()
            }
            return
        }
        val open = Intent(this,StudioActivity::class.java).putExtra("heard",command).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(this,2,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) getSystemService(NotificationManager::class.java)!!.notify(46,Notification.Builder(this,"wake")
            .setContentTitle("Dot heard you").setContentText("Tap to review your command")
            .setSmallIcon(R.drawable.notification_cursor).setContentIntent(pending).setAutoCancel(true).build())
        finishListening()
    }
    override fun onDestroy() {
        stopped = true
        unregisterReceiver(screenOff)
        StudioActivity.visible?.listeningEnded()
        handler.removeCallbacksAndMessages(null)
        worker?.interrupt()
        if (routed) runCatching { audio.clearCommunicationDevice() }
        super.onDestroy()
    }
}
