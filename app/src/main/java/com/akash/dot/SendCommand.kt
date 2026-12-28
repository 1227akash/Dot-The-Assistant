package com.akash.dot

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.telephony.PhoneNumberUtils
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.akash.dot.skydive.GeminiToolMapper
import com.akash.dot.skydive.GeminiToolMapper.ContactEntry
import com.akash.dot.skydive.SkydiveWindows
import java.util.Locale

internal fun Context.canAct() = getSystemService(PowerManager::class.java)?.isInteractive == true &&
    getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false

internal object SendCommand {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var pending = false
    val inProgress get() = pending
    private var last: Pair<String,Dictation>? = null
    private var lastAt = 0L

    fun matches(title: String?, draft: String?, contact: ContactEntry, number: String, body: String) =
        !title.isNullOrBlank() && (title.trim().equals(contact.name.trim(),true) ||
            GeminiToolMapper.phone(title) == number) && draft == body && body.isNotBlank()

    // Called only on the main thread after the worker has resolved one contact.
    @SuppressLint("MissingPermission")
    fun start(context: Context, message: Dictation, contact: ContactEntry, review: Boolean,
              active: () -> Boolean = { true }, done: (Boolean,String) -> Unit = { _,_ -> }): StepResult {
        fun fail(reason: String) = StepResult(reason,Outcome.FAILED)
        val number = GeminiToolMapper.phone(contact.phone) ?: return fail("Invalid number")
        if (!context.canAct() || !active()) return fail("Unlock your phone and try again")
        if (!GeminiToolMapper.directMatch(message.recipient,contact)) return fail("Say the full contact name")
        val now = SystemClock.elapsedRealtime()
        if (pending || (last == (number to message) && now - lastAt < 5000)) return fail("Already handled. Check the conversation.")
        val app = context.applicationContext
        val manual = review || app.studio.getBoolean("protective",false) || app.studio.getBoolean("private",false)
        val body = message.body
        if (message.sms) {
            if (!manual && app.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
                val manager = app.getSystemService(SmsManager::class.java) ?: return fail("SMS unavailable")
                val parts = manager.divideMessage(body)
                if (parts.size > 1) manager.sendMultipartTextMessage(number,null,parts,null,null)
                else manager.sendTextMessage(number,null,body,null,null)
                lastAt = now
                last = number to message
                main.postDelayed({ if (lastAt == now) last = null },5000)
                return StepResult("SMS submitted to phone · delivery unconfirmed")
            }
            context.startActivity(Intent(Intent.ACTION_SENDTO,Uri.fromParts("smsto",number,null))
                .putExtra("sms_body",body).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return StepResult("SMS draft · tap Send yourself",Outcome.OPENED)
        }
        val region = app.getSystemService(TelephonyManager::class.java)?.simCountryIso.orEmpty()
            .ifBlank { Locale.getDefault().country }.uppercase(Locale.ROOT)
        val international = PhoneNumberUtils.formatNumberToE164(number,region)
            ?: return fail("Save the WhatsApp number with country code")
        val intent = Intent(Intent.ACTION_VIEW,Uri.Builder().scheme("https").authority("wa.me")
            .appendPath(international.drop(1)).appendQueryParameter("text",body).build())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pkg = listOf("com.whatsapp","com.whatsapp.w4b").firstOrNull {
            intent.setPackage(it).resolveActivity(app.packageManager) != null
        } ?: return fail("WhatsApp unavailable. No SMS sent.")
        val service = SkydiveWindows.instance
        context.startActivity(intent)
        if (manual || service == null || protectedApp(pkg,app.studio.getString("protected","").orEmpty()))
            return StepResult("WhatsApp draft · tap Send yourself",Outcome.OPENED)
        pending = true
        last = number to message
        lastAt = now
        val deadline = now + 5000
        val initialTouches = service.touchSequence
        var entered = false
        fun finish(clicked: Boolean) {
            pending = false
            main.postDelayed({ if (lastAt == now) last = null },5000)
            val result = if (clicked) "WhatsApp Send tapped · delivery unconfirmed" else "Check WhatsApp and tap Send if needed"
            Toast.makeText(app,result,Toast.LENGTH_SHORT).show()
            done(clicked,result)
        }
        fun checkChat() {
            if (!pending) return
            if (SystemClock.elapsedRealtime() >= deadline || !active() || !app.canAct() ||
                initialTouches != service.touchSequence || service !== SkydiveWindows.instance || app.studio.getBoolean("protective",false) ||
                app.studio.getBoolean("private",false)) return finish(false)
            val target = service.target()
            if (target?.app == pkg) {
                entered = true
                val root = service.rootInActiveWindow
                if (root != null && root.windowId == target.id && root.packageName == pkg) {
                    fun visible(id: String) = root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
                        .singleOrNull { it.isVisibleToUser && it.packageName == pkg && it.windowId == target.id }
                    val title = visible("conversation_contact_name")?.text?.toString()
                    val draft = visible("entry")?.text?.toString()
                    if (matches(title,draft,contact,international,body)) {
                        val send = visible("send")
                        if (send != null && send.isEnabled && send.isClickable)
                            return finish(send.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    } else if (!draft.isNullOrBlank() && title != null) return finish(false)
                }
            } else if (entered) return finish(false)
            main.postDelayed({ try { checkChat() } catch (_: Exception) { if (pending) finish(false) } },150)
        }
        main.postDelayed({ try { checkChat() } catch (_: Exception) { if (pending) finish(false) } },150)
        return StepResult("Checking WhatsApp recipient and text…",Outcome.OPENED)
    }
}
