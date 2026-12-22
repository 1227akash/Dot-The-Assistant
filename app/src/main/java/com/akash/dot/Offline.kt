package com.akash.dot

import android.app.*
import android.content.*
import android.hardware.camera2.*
import android.media.AudioManager
import android.os.*
import android.provider.AlarmClock
import android.speech.*
import android.widget.Toast
import com.akash.dot.skydive.SkydiveForeground

internal object LocalCommands {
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
}

internal fun Activity.runLocal(raw: String): String {
    val text = raw.trim().lowercase()
    LocalCommands.calculate(text)?.let { return it }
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
        text in listOf("volume up","volume down") -> getSystemService(AudioManager::class.java)!!.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,if(text.endsWith("up")) 1 else -1,AudioManager.FLAG_SHOW_UI)
        text in listOf("torch on","torch off") -> {
            if(checkSelfPermission("android.permission.CAMERA") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf("android.permission.CAMERA"),30)
                return "Grant camera permission, then retry"
            }
            val camera = getSystemService(CameraManager::class.java)!!
            val id = camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE)==true } ?: return "No flash"
            camera.setTorchMode(id,text.endsWith("on"))
        }
        text.startsWith("note ") -> {
            val notes = GeminiConfig(this,"local_notes")
            val value = listOfNotNull(notes.apiKey(),raw.trim().drop(5)).joinToString("\n")
            if (value.length>4000) return "Notes full. Edit in Memory first."
            notes.saveKey(value)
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
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true))
        }.onFailure { stopSelf() }
    }
    private fun retry() { handler.postDelayed({ listen() }, if (studio.getBoolean("eco",false)) 2500L else 700L) }
    override fun onResults(results: Bundle?) {
        if (stopped) return
        if(getSystemService(KeyguardManager::class.java)!!.isDeviceLocked || !getSystemService(PowerManager::class.java)!!.isInteractive) return stopSelf()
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
    override fun onRmsChanged(level: Float) {}
    override fun onPartialResults(data: Bundle?) {}
    override fun onEvent(type: Int,data: Bundle?) {}
}
