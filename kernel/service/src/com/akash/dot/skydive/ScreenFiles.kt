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
    private data class Clip(val uri: Uri, val recorder: MediaRecorder, val surface: Surface, val descriptor: android.os.ParcelFileDescriptor)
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
            // Verify the actual PNG before recording the URI or announcing success.
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            checkNotNull(resolver.openInputStream(uri)).use {
                android.graphics.BitmapFactory.decodeStream(it,null,options)
            }
            check(options.outWidth == bitmap.width && options.outHeight == bitmap.height && options.outMimeType == "image/png")
            publish(uri,false)
            return uri
        } catch (e: Exception) { discard(uri); throw e }
    }

    fun start(display: VirtualDisplay, width: Int, height: Int, onError: () -> Unit) {
        check(!recording)
        val output = pending(true)
        try {
            val descriptor = checkNotNull(resolver.openFileDescriptor(output,"rw"))
            try {
                for ((w,h) in CaptureBuffers.sizes(width,height)) {
                    val recorder = MediaRecorder(app)
                    var surface: Surface? = null
                    try {
                        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
                        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                        recorder.setVideoSize(w,h)
                        recorder.setVideoFrameRate(24)
                        recorder.setVideoEncodingBitRate(3_000_000)
                        recorder.setOnErrorListener { source,_,_ -> if (clip?.recorder === source) onError() }
                        recorder.setOutputFile(descriptor.fileDescriptor)
                        recorder.prepare()
                        val input = recorder.surface
                        surface = input
                        recorder.start()
                        display.setSurface(input)
                        clip = Clip(output,recorder,input,descriptor)
                        return
                    } catch (_: Exception) {
                        runCatching { recorder.release() }
                        surface?.release()
                    }
                }
                error("No available screen encoder")
            } catch (e: Exception) { descriptor.close(); throw e }
        } catch (e: Exception) { discard(output); throw e }
    }

    fun stop(): Boolean {
        val current = clip ?: return false
        clip = null
        val complete = try {
            current.recorder.stop()
            current.descriptor.statSize != 0L
        } catch (_: Exception) {
            false
        } finally {
            runCatching { current.recorder.release() }
            runCatching { current.surface.release() }
            runCatching { current.descriptor.close() }
        }
        if (!complete) {
            discard(current.uri)
            return false
        }
        // A provider failure must not delete an already finalized MP4.
        app.studio.edit().putString("unpublishedClip",current.uri.toString()).apply()
        return publishClip(current.uri)
    }

    private fun publishClip(uri: Uri) = runCatching {
        publish(uri,true)
        app.studio.edit().remove("unpublishedClip").apply()
        true
    }.getOrDefault(false)

    fun retryClip(): Boolean {
        val raw = app.studio.getString("unpublishedClip",null) ?: return true
        return publishClip(Uri.parse(raw))
    }


    /** Resolve on a worker. Never substitute an unrelated gallery item. */
    fun share(command: CaptureCommand, fresh: Uri? = null, currentApp: String? = null): MediaPreview.Share {
        val video = command.op == CaptureOp.SHARE_VIDEO
        if (video) check(retryClip())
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
        val packages = when (command.destination) {
            Destination.CURRENT -> listOfNotNull(currentApp)
            Destination.INSTAGRAM -> listOf("com.instagram.android")
            Destination.CHATGPT -> listOf("com.openai.chatgpt")
            Destination.WHATSAPP -> listOf("com.whatsapp","com.whatsapp.w4b")
            else -> emptyList()
        }
        if (packages.isNotEmpty()) {
            // Never translate an Instagram handle into a WhatsApp contact.
            if (packages.any { send.setPackage(it).resolveActivity(app.packageManager) != null }) {
                return MediaPreview.Share(send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),target,null)
            }
            send.setPackage(null)
            return MediaPreview.Share(Intent.createChooser(send,"App unavailable · choose where to share")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),null,null)
        }
        if (target != null) {
            val entry = checkNotNull(app.lookupNumber(target,forMedia=true))
            check(entry.spokenAlias != null || GeminiToolMapper.exactContact(target,entry))
            val region = app.getSystemService(TelephonyManager::class.java)?.simCountryIso.orEmpty()
                .ifBlank { Locale.getDefault().country }.uppercase(Locale.ROOT)
            val number = checkNotNull(PhoneNumberUtils.formatNumberToE164(entry.phone,region))
            check(listOf("com.whatsapp","com.whatsapp.w4b").any {
                send.setPackage(it).resolveActivity(app.packageManager) != null
            })
            send.putExtra("jid",number.drop(1) + "@s.whatsapp.net")
            return MediaPreview.Share(send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),entry.name,number)
        }
        return MediaPreview.Share(Intent.createChooser(send,"Share Dot capture")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),null,null)
    }
}
