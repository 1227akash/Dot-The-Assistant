package com.akash.dot.skydive

import android.content.*
import android.graphics.Bitmap
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.net.Uri
import android.provider.MediaStore
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.view.Surface
import com.akash.dot.lookupNumber
import com.akash.dot.studio
import java.util.Locale

/** Owned by DOT-Screen. Publish only finished files, including when the session ends. */
internal class ScreenFiles(private val app: Context) {
    private val resolver = app.contentResolver
    private data class Clip(val uri: Uri, val recorder: MediaRecorder, val surface: Surface)
    private var clip: Clip? = null
    val recording get() = clip != null

    private fun pending(video: Boolean): Uri {
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            val suffix = if (video) ".mp4" else ".png"
            put(MediaStore.MediaColumns.DISPLAY_NAME,"Dot-" + System.currentTimeMillis() + suffix)
            put(MediaStore.MediaColumns.MIME_TYPE,if (video) "video/mp4" else "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH,if (video) "Movies/Dot" else "Pictures/Screenshots/Dot")
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }
        return checkNotNull(resolver.insert(collection,values))
    }

    private fun publish(uri: Uri, video: Boolean) {
        val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING,0) }
        check(resolver.update(uri,ready,null,null) == 1)
        app.studio.edit().putString(if (video) "lastDotClip" else "lastDotShot",uri.toString()).apply()
    }
    private fun discard(uri: Uri) { runCatching { resolver.delete(uri,null,null) } }

    fun save(bitmap: Bitmap): Uri {
        val uri = pending(false)
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
            publish(uri,false)
            return uri
        } catch (e: Exception) { discard(uri); throw e }
    }

    fun start(display: VirtualDisplay, width: Int, height: Int, onError: () -> Unit) {
        check(!recording)
        val recorder = MediaRecorder(app)
        var surface: Surface? = null
        var uri: Uri? = null
        try {
            val output = pending(true)
            uri = output
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            recorder.setVideoSize(width,height)
            recorder.setVideoFrameRate(30)
            recorder.setVideoEncodingBitRate(4_000_000)
            recorder.setOnErrorListener { source,_,_ -> if (clip?.recorder === source) onError() }
            checkNotNull(resolver.openFileDescriptor(output,"rw")).use {
                recorder.setOutputFile(it.fileDescriptor)
                recorder.prepare()
            }
            val input = recorder.surface
            surface = input
            recorder.start()
            display.surface = input
            clip = Clip(output,recorder,input)
        } catch (e: Exception) {
            runCatching { recorder.release() }
            surface?.release()
            uri?.let(::discard)
            throw e
        }
    }

    fun stop(): Boolean {
        val current = clip ?: return false
        clip = null
        return try {
            current.recorder.stop()
            publish(current.uri,true)
            true
        } catch (_: Exception) {
            discard(current.uri)
            false
        } finally {
            runCatching { current.recorder.release() }
            current.surface.release()
        }
    }

    /** Resolve on a worker. Never substitute an unrelated gallery item. */
    fun share(command: CaptureCommand, fresh: Uri? = null): Intent {
        val video = command.op == CaptureOp.SHARE_VIDEO
        val uri = fresh ?: Uri.parse(checkNotNull(app.studio.getString(if (video) "lastDotClip" else "lastDotShot",null)))
        check(uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY)
        checkNotNull(resolver.openFileDescriptor(uri,"r")).close()
        val send = Intent(Intent.ACTION_SEND).apply {
            type = if (video) "video/mp4" else "image/png"
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData = ClipData.newRawUri("Dot",uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val target = command.recipient
        if (target != null) {
            val entry = checkNotNull(app.lookupNumber(target))
            check(GeminiToolMapper.directMatch(target,entry))
            val region = app.getSystemService(TelephonyManager::class.java)?.simCountryIso.orEmpty()
                .ifBlank { Locale.getDefault().country }.uppercase(Locale.ROOT)
            val number = checkNotNull(PhoneNumberUtils.formatNumberToE164(entry.phone,region))
            check(listOf("com.whatsapp","com.whatsapp.w4b").any {
                send.setPackage(it).resolveActivity(app.packageManager) != null
            })
            send.putExtra("jid",number.drop(1) + "@s.whatsapp.net")
        }
        return (if (target == null) Intent.createChooser(send,"Share Dot capture") else send)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
