package com.akash.dot.skydive

import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.view.accessibility.AccessibilityNodeInfo as Node
import com.akash.dot.*
import java.util.Locale
import java.util.concurrent.Executors

internal object ChatOpener {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val packages = listOf("com.whatsapp","com.whatsapp.w4b")
    private var sequence = 0L

    fun open(ax: SkydiveWindows, request: ChatRequest, active: () -> Boolean, done: (Boolean,String) -> Unit) {
        val serial = ++sequence
        val touches = ax.touchSequence
        val deadline = SystemClock.elapsedRealtime()+7500
        var ended = false
        fun finish(ok: Boolean, detail: String) {
            if (!ended) { ended = true; done(ok,detail) }
        }
        fun valid() = !ended && serial == sequence && active() && ax === SkydiveWindows.instance &&
            touches == ax.touchSequence && ax.canAct() && !ax.studio.getBoolean("private",false) &&
            !ax.studio.getBoolean("protective",false) && SystemClock.elapsedRealtime() < deadline
        val pkg = ax.target()?.app?.takeIf { it in packages } ?: packages.firstOrNull {
            ax.packageManager.getLaunchIntentForPackage(it) != null
        } ?: return finish(false,"WhatsApp unavailable")
        if (protectedApp(pkg,ax.studio.getString("protected","").orEmpty())) return finish(false,"Protected app")
        main.postDelayed({ finish(false,"Timed out waiting for WhatsApp. Check Contacts permission and the chat name.") },8000)
        worker.execute {
            val contact = request.contact?.let { q ->
                runCatching { ax.lookupNumber(q,forMedia=true) }.getOrNull()?.takeIf { GeminiToolMapper.directMatch(q,it) }
            }
            val number = runCatching { contact?.let {
                val region = ax.getSystemService(TelephonyManager::class.java)?.simCountryIso.orEmpty()
                    .ifBlank { Locale.getDefault().country }.uppercase(Locale.ROOT)
                PhoneNumberUtils.formatNumberToE164(it.phone,region)
            } }.getOrNull()
            main.post {
                var expected = contact?.name ?: request.contact
                var launched = false
                var clicked = false
                var matches = 0
                fun checkChat() {
                    if (!valid()) return finish(false,"Chat not verified. Check the screen or say the full name.")
                    val target = ax.target()
                    val root = ax.rootInActiveWindow?.takeIf { target?.app == pkg && it.windowId == target.id && it.packageName == pkg }
                    fun visible(id: String) = root?.findAccessibilityNodeInfosByViewId("$pkg:id/$id").orEmpty()
                        .filter { it.isVisibleToUser && !it.isPassword && it.packageName == pkg && it.windowId == root?.windowId }
                    val title = visible("conversation_contact_name").singleOrNull()?.text?.toString()
                    val inChat = visible("entry").isNotEmpty() || visible("conversation_panel").isNotEmpty() ||
                        visible("conversation_contact").isNotEmpty()
                    if (expected != null && ChatRequest.verified(title,expected!!,number,inChat)) {
                        if (++matches >= 2) return finish(true,"WhatsApp chat verified")
                    } else {
                        matches = 0
                        if (!clicked && !inChat && root != null) {
                            val rows = visible("conversations_row_contact_name").filter { !it.text.isNullOrBlank() }
                                .sortedBy { Rect().also(it::getBoundsInScreen).top }
                            val candidates = rows.filter { it.text.toString().trim().equals(expected,true) }
                            if (candidates.size > 1) return finish(false,"Multiple matching chats. Say the full name.")
                            val row = if (request.position != null) rows.getOrNull(request.position-1) else candidates.singleOrNull()
                            if (row != null) {
                                val selected = row.text.toString().trim()
                                if (rows.count { it.text.toString().trim().equals(selected,true) } != 1)
                                    return finish(false,"Multiple matching chats")
                                var button: Node? = row
                                for (depth in 0..4) {
                                    val node = button ?: break
                                    if (node.isClickable && node.isEnabled && node.isVisibleToUser) {
                                        if (!row.refresh() || row.text.toString().trim() != selected || !valid() ||
                                            !node.performAction(Node.ACTION_CLICK)) return finish(false,"Chat row changed")
                                        expected = selected
                                        clicked = true
                                        break
                                    }
                                    button = node.parent
                                }
                            }
                        }
                        if (request.position != null && inChat && !clicked)
                            return finish(false,"Open the WhatsApp Chats list first, then say the position.")
                        if (!launched && !clicked) {
                            val intent = if (number != null) Intent(Intent.ACTION_VIEW,Uri.parse("https://wa.me/"+number.drop(1))).setPackage(pkg)
                                else if (root == null) ax.packageManager.getLaunchIntentForPackage(pkg) else null
                            if (intent != null) ax.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            launched = true
                        }
                    }
                    main.postDelayed({ runCatching { checkChat() }.onFailure { finish(false,"Unable to verify WhatsApp") } },180)
                }
                runCatching { checkChat() }.onFailure { finish(false,"Unable to open WhatsApp") }
            }
        }
    }
}
