package com.akash.dot.skydive

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.akash.dot.canAct
import com.akash.dot.studio

/** A named share may tap Send once, only inside the newly opened media preview. */
internal object MediaPreview {
    data class Share(val intent: Intent, val name: String?, val number: String?)
    private val titles = listOf("recipient_name","recipient","recipients","contact_name","conversation_contact_name",
        "media_caption_recipient","media_caption_recipient_name","recipient_chip","recipient_text")
    private val previews = listOf("media_preview","media_preview_image","photo_view","media_view","media_caption",
        "caption","caption_text","media_caption_text","caption_edit_text","media_picker_preview")
    private val buttons = listOf("send","send_button","media_send","media_send_button")

    fun matches(labels: Set<String>, name: String, number: String): Boolean =
        labels.isNotEmpty() && labels.all { it.trim().equals(name.trim(),true) || GeminiToolMapper.phone(it) == number }

    fun open(ax: SkydiveWindows, item: Share, active: () -> Boolean, done: (Boolean,String) -> Unit) {
        val pkg = item.intent.getPackage()
        val previous = ax.rootInActiveWindow?.windowId
        val touches = ax.touchSequence
        if (runCatching { ax.startActivity(item.intent) }.isFailure) return done(false,"Could not open WhatsApp or share sheet")
        if (item.name == null || item.number == null || pkg !in listOf("com.whatsapp","com.whatsapp.w4b"))
            return done(true,when (pkg) {
                "com.openai.chatgpt" -> "Check the ChatGPT conversation and tap Send."
                "com.instagram.android" -> "Choose Direct, verify the recipient and tap Send."
                else -> "Choose the recipient and confirm sharing."
            })
        val main = Handler(Looper.getMainLooper())
        val deadline = SystemClock.elapsedRealtime() + 7500
        var previewWindow: Int? = null
        var stable = 0
        val poll = object : Runnable {
            fun manual() = done(false,"Automatic send stopped. Check the recipient and preview. Do not retry automatically.")
            override fun run() {
                if (!active() || ax !== SkydiveWindows.instance || !ax.canAct() ||
                    ax.touchSequence != touches || SystemClock.elapsedRealtime() >= deadline ||
                    ax.studio.getBoolean("private",false) || ax.studio.getBoolean("protective",false)) return manual()
                try {
                    val target = ax.target()
                    if (previewWindow != null && target?.id != previewWindow) return manual()
                    val root = ax.rootInActiveWindow
                    if (target != null && target.app == pkg && root != null && root.packageName == pkg &&
                        target.id == root.windowId && target.id != previous) {
                        fun nodes(ids: List<String>) = ids.asSequence().flatMap {
                            root.findAccessibilityNodeInfosByViewId("$pkg:id/$it").asSequence()
                        }.filter { it.packageName == pkg && it.isVisibleToUser && it.windowId == target.id && !it.isPassword }
                        val send = nodes(buttons).distinct().singleOrNull { it.isClickable && it.isEnabled }
                        if (send != null && nodes(previews).any() && nodes(listOf("entry")).none()) {
                            previewWindow = target.id
                            val labels = nodes(titles).mapNotNull { (it.text ?: it.contentDescription)?.toString()?.trim() }
                                .filter { it.isNotBlank() }.toSet()
                            if (labels.isNotEmpty() && !matches(labels,item.name,item.number)) return manual()
                            if (labels.isEmpty()) stable = 0 else if (++stable >= 2) {
                                if (ax.target()?.id != target.id || !send.refresh() || !send.isVisibleToUser ||
                                    !send.isEnabled || ax.touchSequence != touches || !active()) return manual()
                                if (!send.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return manual()
                                return done(true,"WhatsApp Send tapped once. Delivery unconfirmed.")
                            }
                        } else stable = 0
                    }
                } catch (_: Exception) { return manual() }
                main.postDelayed(this,220)
            }
        }
        main.postDelayed(poll,280)
    }
}
