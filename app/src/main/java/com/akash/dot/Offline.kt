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
import android.provider.ContactsContract
import android.speech.*
import android.widget.Toast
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

    fun calculate(input: String): String? {
        val match = Regex("""(-?\d+(?:\.\d+)?)\s*([+*/×÷-])\s*(-?\d+(?:\.\d+)?)""").matchEntire(input.trim()) ?: return null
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

    fun minutes(text: String) = Regex("""timer (\d{1,4})(?: minutes?)?""").matchEntire(text)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..1440 }

    /** Extracts a contact name from English, Hindi, or Hinglish calling commands. */
    fun extractCallTarget(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val patterns = listOf(
            Regex("""(?i)^(?:call|phone)\s+(?:karo|kardo|kar\s*do|lagao|laga\s*do|milao)\s+(.+?)(?:\s+ko)?$"""),
            Regex("""(?i)^(.+?)\s+ko\s+(?:call|phone)\s*(?:karo|kardo|kar\s*do|lagao|laga\s*do|milao)?$"""),
            Regex("""(?i)^(?:call|dial|phone|ring)\s+(?:to\s+)?(.+?)(?:\s+(?:please|pls|now))?$"""),
            Regex("""^(.+?)\s+को\s+(?:कॉल|फोन)\s*(?:करो|करदो|लगाओ|मिलाओ)?$"""),
            Regex("""^(?:कॉल|फोन)\s*(?:करो|लगाओ)?\s+(.+?)(?:\s+को)?$""")
        )
        for (p in patterns) {
            val m = p.matchEntire(s) ?: continue
            val candidate = m.groupValues[1].trim()
            if (candidate.isNotEmpty() && !candidate.equals("volume", true) && !candidate.equals("speaker", true)) {
                return candidate
            }
        }
        return null
    }

    /** Parses English, Hindi, or Hinglish speakerphone commands. */
    fun speakerCommand(raw: String): Boolean? {
        val t = raw.trim().lowercase().replace(Regex("""\s+"""), " ")
        if (t.isEmpty()) return null
        val hasSpeaker = t.contains("speaker") || t.contains("specker") || t.contains("spacker") ||
            t.contains("स्पीकर") || t.contains("handsfree") || t.contains("hands-free")
        if (t in setOf("earpiece", "normal mode", "handset")) return false
        if (!hasSpeaker) return null
        return when {
            listOf("off", "band", "bando", "disable", "hata", "बंद", "हटाओ").any { t.contains(it) } -> false
            listOf("on", "me", "mein", "par", "pe", "karo", "kardo", "put", "enable", "चालू", "ऑन", "पर", "करो").any { t.contains(it) } -> true
            else -> null
        }
    }

    /** Parses English, Hindi, or Hinglish volume commands including percentages and stream selection. */
    fun volumeCommand(raw: String): VolumeRequest? {
        val t = raw.trim().lowercase().replace(Regex("""\s+"""), " ")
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
        val hasVol = t.contains("volume") || t.contains("vol") || t.contains("awaaz") || t.contains("aawaz") || t.contains("awaz") || t.contains("आवाज़") || t.contains("आवाज") || t.contains("वॉल्यूम")
        if (!hasVol) return null
        val pctMatch = Regex("""(\d{1,3})\s*%?""").find(t)
        return when {
            pctMatch != null && pctMatch.groupValues[1].toIntOrNull() in 0..100 ->
                VolumeRequest(DeviceControls.VolumeAction.SET, stream, pctMatch.groupValues[1].toInt())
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

internal fun Activity.runLocal(raw: String, batch: Boolean = false, next: () -> Unit = {}): String {
    val text = raw.trim().lowercase()
    localAnswer(raw)?.let { next(); return it }
    when {
        text.startsWith("note ") -> {
            val notes = GeminiConfig(this,"local_notes")
            val value = listOfNotNull(notes.apiKey(),raw.trim().drop(5)).joinToString("\n")
            if (value.length>4000) return "Notes full. Edit in Memory first."
            notes.saveKey(value)
            next()
            return "Note saved"
        }
    }
    LocalCommands.speakerCommand(raw)?.let { on ->
        val ok = DeviceControls.setSpeakerphone(this, on)
        if (ok) next()
        return if (ok) (if (on) "Speaker turned ON" else "Speaker turned OFF")
        else "Could not switch speaker (Android may require tapping Speaker on the call screen)"
    }
    LocalCommands.volumeCommand(raw)?.let { req ->
        return DeviceControls.adjustVolume(this, req.action, req.stream, req.level).also { if (it != "Audio unavailable") next() }
    }
    LocalCommands.extractCallTarget(raw)?.let { target ->
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), 31)
            return "Allow Contacts & Calling permission, then try again"
        }
        val contacts = ArrayList<GeminiToolMapper.ContactEntry>()
        runCatching {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ), null, null, null
            )?.use { c ->
                val ni = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val pi = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext() && contacts.size < 2000) {
                    val n = if (ni >= 0) c.getString(ni)?.trim().orEmpty() else ""
                    val num = if (pi >= 0) c.getString(pi)?.trim().orEmpty() else ""
                    if (n.isNotEmpty() && num.isNotEmpty()) contacts.add(GeminiToolMapper.ContactEntry(n, num))
                }
            }
        }
        val match = GeminiToolMapper.matchContact(target, contacts)
            ?: return "Contact '$target' not found"
        val cleaned = match.phone.replace(Regex("[^+0-9*#]"), "")
        if (cleaned.isEmpty()) return "No valid phone number for ${match.name}"
        val direct = !batch && !studio.getBoolean("protective",false) && checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL
        startActivity(Intent(action, Uri.parse("tel:$cleaned")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (batch || studio.getBoolean("protective",false)) return "Review number in dialer · " + match.name
        return if (direct) "Calling ${match.name}…" else "Opened dialer for ${match.name} (allow Direct Calling for instant dial)"
    }
    val minutes = LocalCommands.minutes(text)
    when {
        text == "alarm" -> startActivity(Intent(AlarmClock.ACTION_SET_ALARM))
        minutes != null -> startActivity(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH,minutes*60))
        text.startsWith("open ") -> {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val info = packageManager.queryIntentActivities(launcher,0).singleOrNull {
                it.loadLabel(packageManager).toString().equals(text.drop(5),true)
            } ?: return "Use the exact, unique app name"
            startActivity(launcher.setClassName(info.activityInfo.packageName,info.activityInfo.name))
        }
        text in listOf("torch on","torch off") -> {
            if(checkSelfPermission("android.permission.CAMERA") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf("android.permission.CAMERA"),30)
                return "Grant camera permission, then retry"
            }
            val camera = getSystemService(CameraManager::class.java)!!
            val id = camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE)==true } ?: return "No flash"
            camera.setTorchMode(id,text.endsWith("on"))
            next()
        }
        else -> return "Try a command shown above"
    }
    return "Done · complete any system prompt"
}

/** Device-only speech. Never dispatch a command from background audio. */
class WakeService : Service(), RecognitionListener {
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { stopSelf() }
    }
    override fun onCreate() {
        super.onCreate()
        registerReceiver(screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF),RECEIVER_NOT_EXPORTED)
    }
    private val handler = Handler(Looper.getMainLooper())
    private var speech: SpeechRecognizer? = null
    private var stopped = false
    private var single = false
    private var routed = false
    private var idleRetries = 0
    private val audio by lazy { getSystemService(AudioManager::class.java)!! }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop" || SkydiveForeground.active != null || studio.getBoolean("private",false)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (speech != null) return START_NOT_STICKY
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
            speech = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply { setRecognitionListener(this@WakeService) }
            handler.postDelayed({ stopSelf() },if (single) 20000L else if (studio.getBoolean("eco",false)) 60000L else 300000L)
            listen()
        }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }
    private fun listen() {
        if (stopped) return
        if(getSystemService(KeyguardManager::class.java)!!.isDeviceLocked || !getSystemService(PowerManager::class.java)!!.isInteractive) return stopSelf()
        if (SkydiveForeground.active != null) return stopSelf()
        runCatching {
            speech?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true).apply {
                    val lang = studio.getString("locale",null)
                    if (lang != null && lang in VoiceStyle.languages.drop(1)) putExtra(RecognizerIntent.EXTRA_LANGUAGE,lang)
                })
        }.onFailure { stopSelf() }
    }
    private fun retry() {
        val eco = studio.getBoolean("eco", false)
        val delay = when {
            eco -> 3000L
            idleRetries == 0 -> 900L
            idleRetries == 1 -> 2000L
            else -> 3500L
        }
        idleRetries = (idleRetries + 1).coerceAtMost(3)
        handler.postDelayed({ listen() }, delay)
    }
    override fun onResults(results: Bundle?) {
        if (stopped) return
        if(getSystemService(KeyguardManager::class.java)!!.isDeviceLocked || !getSystemService(PowerManager::class.java)!!.isInteractive) return stopSelf()
        idleRetries = 0
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        val command = if(single) text else LocalCommands.wake(text, studio.getString("phrase","Hey Dot")!!)
        if(command == null) return retry()
        val open = Intent(this,StudioActivity::class.java).putExtra("heard",command).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(this,2,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (StudioActivity.visible != null) StudioActivity.visible?.heard(command)
        else if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) getSystemService(NotificationManager::class.java)!!.notify(46,Notification.Builder(this,"wake")
            .setContentTitle("Dot heard you").setContentText("Tap to review your command")
            .setSmallIcon(R.drawable.notification_cursor).setContentIntent(pending).setAutoCancel(true).build())
        stopSelf()
    }
    override fun onError(error: Int) {
        if (stopped) return
        if(getSystemService(KeyguardManager::class.java)!!.isDeviceLocked || !getSystemService(PowerManager::class.java)!!.isInteractive) return stopSelf()
        if (!single && error in listOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) retry()
        else {
            Toast.makeText(this,"Local speech unavailable ($error). Check your voice language pack.",Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }
    override fun onDestroy() {
        stopped = true
        unregisterReceiver(screenOff)
        StudioActivity.visible?.listeningEnded()
        handler.removeCallbacksAndMessages(null)
        speech?.destroy()
        if (routed) runCatching { audio.clearCommunicationDevice() }
        super.onDestroy()
    }
    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onEndOfSpeech() {}
    override fun onBufferReceived(data: ByteArray?) {}
    override fun onRmsChanged(level: Float) { StudioActivity.visible?.amplitude(level) }
    override fun onPartialResults(data: Bundle?) {}
    override fun onEvent(type: Int,data: Bundle?) {}
}
