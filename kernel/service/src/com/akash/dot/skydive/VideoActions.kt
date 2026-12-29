package com.akash.dot.skydive

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import com.akash.dot.canAct
import com.akash.dot.studio

internal object VideoActions {
    private var searchId = 0L
    private const val YOUTUBE = "com.google.android.youtube"
    private val search = listOf(
        Regex("""(?i)^play\s+(.+?)\s+on\s+you\s?tube$"""),
        Regex("""(?i)^(?:youtube|you tube|यूट्यूब|यूट्यूब पर|यूट्यूब पे)\s+(?:(?:pe|par|पर|पे)\s+)?(?:play\s+(.+)|(.+?)\s+(?:chalao|chala do|play karo|चलाओ|चला दो|प्ले करो))$""")
    )
    fun query(words: String) = search.firstNotNullOfOrNull { regex ->
        regex.matchEntire(words.trim().trimEnd('.','!','।'))?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.trim()
    }?.takeIf { it.length in 1..180 }

    private val ordinal = Regex("""(?i)^(?:(?:play|open|click|tap|click on|tap on)\s+)?(?:the\s+)?(first|second|third|fourth|1st|2nd|3rd|4th|पहला|पहली|दूसरा|दूसरी|तीसरा|तीसरी|चौथा|चौथी|pehla|dusra|teesra|chautha)\s+(?:video|वीडियो)(?:\s+(?:चलाओ|चला दो|खोलो|प्ले करो|पर क्लिक करो|chalao|play karo|kholo))?[.!।]?$""")
    fun position(words: String): Int? = when (ordinal.matchEntire(words.trim())?.groupValues?.get(1)?.lowercase()) {
        "first","1st","पहला","पहली","pehla" -> 1
        "second","2nd","दूसरा","दूसरी","dusra" -> 2
        "third","3rd","तीसरा","तीसरी","teesra" -> 3
        "fourth","4th","चौथा","चौथी","chautha" -> 4
        else -> null
    }

    private val split = Regex("""[^\p{L}\p{M}\p{N}]+""")
    private val video = Regex("""(?i)(?:\b(?:video|views|shorts|thumbnail|watch|reel)\b|वीडियो|व्यू|बार देखा|देखे गए|शॉर्ट्स|\d+:\d\d|\b\d+ (?:minutes?|seconds?)\b)""")
    private val excluded = Regex("""(?i)(?:^(?:ad|ads|sponsored|promoted)\b|\bsponsored\b|विज्ञापन|प्रायोजित|subscribe|more options|play all|watch later|add to queue|download|share video|report video|delete|खरीदें|विकल्प|सब्सक्राइब)""")
    private fun words(s: String) = s.lowercase().split(split).filter { it.isNotBlank() }
    fun score(label: String, id: String, title: String, youtube: Boolean): Int {
        if (label.isBlank() || excluded.containsMatchIn(label) || excluded.containsMatchIn(id.replace('_',' '))) return 0
        val tokens = words(label)
        val wanted = words(title)
        val marker = video.containsMatchIn("$label ${id.replace('_',' ')}")
        if (!marker && (!youtube || wanted.isEmpty() || tokens != wanted)) return 0
        if (wanted.isEmpty()) return if (tokens.size >= 3) 1 else 0
        val hits = wanted.count { it in tokens }
        if (hits == 0 || hits * 3 < wanted.size * 2) return 0
        return hits * 10 + (if (marker) 4 else 0) + (if (tokens.take(wanted.size) == wanted) 3 else 0)
    }

    private data class Card(val node: AccessibilityNodeInfo, val bounds: Rect, val rank: Int)
    private fun find(root: AccessibilityNodeInfo, title: String, index: Int, youtube: Boolean): Card? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val cards = linkedMapOf<Rect,Card>()
        val screen = Rect().also { root.getBoundsInScreen(it) }
        var count = 0
        while (queue.isNotEmpty() && count++ < 400) {
            val node = queue.removeFirst()
            if (node.isPassword || node.isEditable) continue
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
            if (!node.isVisibleToUser || !node.isEnabled) continue
            val label = listOfNotNull(node.text,node.contentDescription).joinToString(" ").trim()
            if (label.isEmpty()) continue
            val rank = score(label,node.viewIdResourceName.orEmpty().substringAfterLast('/'),title,youtube)
            if (rank == 0) continue
            if (node.viewIdResourceName?.contains("search",true) == true) continue
            var button = node
            var depth = 0
            while (!button.isClickable && depth++ < 5) button = button.parent ?: break
            if (!button.isClickable) {
                if (!youtube || !video.containsMatchIn(label)) continue
                button = node
            }
            if (!button.isEnabled || !button.isVisibleToUser ||
                button.windowId != root.windowId || button.packageName != root.packageName ||
                excluded.containsMatchIn(button.contentDescription?.toString().orEmpty())) continue
            val rect = Rect().also { button.getBoundsInScreen(it) }
            if (!rect.intersect(screen) || rect.width() < screen.width()/5 || rect.height() < 28 ||
                rect.height() >= screen.height() || rect == screen) continue
            if (rank > (cards[rect]?.rank ?: 0)) cards[rect] = Card(button,rect,rank)
        }
        val sorted = cards.values.sortedWith(compareByDescending<Card> { it.rank }.thenBy { it.bounds.top }.thenBy { it.bounds.left })
        return sorted.getOrNull(index - 1)
    }

    private val pauseLabels = setOf("pause","pause video","pause playback","पॉज़","पॉज","वीडियो रोकें")
    fun pauseControl(label: String, id: String) = label.trim().lowercase() in pauseLabels &&
        (id.substringAfterLast('/').lowercase() in setOf("pause","play_pause","play_pause_button","exo_pause","exo_play_pause","player_control_play_pause_replay_button") ||
            label.trim().lowercase() in setOf("pause video","pause playback","वीडियो रोकें"))

    fun pauseVisible(ax: SkydiveWindows): Boolean {
        val target = ax.target() ?: return false
        val root = ax.rootInActiveWindow ?: return false
        if (root.windowId != target.id || root.packageName != target.app) return false
        val buttons = listOf("pause","पॉ","वीडियो रोकें").flatMap { root.findAccessibilityNodeInfosByText(it) }.distinct()
        val button = buttons.singleOrNull {
            it.windowId == target.id && it.packageName == target.app && it.isVisibleToUser &&
                it.isEnabled && it.isClickable && !it.isEditable && !it.isPassword &&
                pauseControl((it.contentDescription ?: it.text)?.toString().orEmpty(),it.viewIdResourceName.orEmpty())
        } ?: return false
        return ax.target()?.id == target.id && button.refresh() &&
            pauseControl((button.contentDescription ?: button.text)?.toString().orEmpty(),button.viewIdResourceName.orEmpty()) &&
            button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun select(ax: SkydiveWindows, title: String, index: Int, searchResults: Boolean): Boolean {
        val target = ax.target() ?: return false
        if (searchResults && target.app != YOUTUBE) return false
        val root = ax.rootInActiveWindow ?: return false
        if (root.windowId != target.id || root.packageName != target.app) return false
        val card = find(root,title,index,target.app == YOUTUBE) ?: return false
        if (ax.target()?.id != target.id || !card.node.refresh() || !card.node.isVisibleToUser) return false
        val current = Rect().also { card.node.getBoundsInScreen(it) }
        if (!current.contains(card.bounds.centerX(),card.bounds.centerY())) return false
        if (card.node.isClickable && card.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        // Some YouTube cards expose bounds and a description but no working click action.
        if (target.app != YOUTUBE || ax.target()?.id != target.id) return false
        val path = Path().apply { moveTo(card.bounds.exactCenterX(),card.bounds.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path,0,70)).build()
        return ax.dispatchGesture(gesture,null,null)
    }

    fun launch(context: Context, title: String, auto: Boolean, active: () -> Boolean = { true }, done: (Boolean,String) -> Unit) {
        val id = ++searchId
        val ax = SkydiveWindows.instance
        val app = context.applicationContext
        val uri = Uri.parse("https://www.youtube.com/results").buildUpon().appendQueryParameter("search_query",title).build()
        val intent = Intent(Intent.ACTION_VIEW,uri).setPackage(YOUTUBE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!context.canAct() || !active()) return done(false,"Unlock to search")
        if (runCatching { context.startActivity(intent) }.isFailure) {
            val opened = runCatching { context.startActivity(intent.setPackage(null)) }.isSuccess
            return done(false,if (opened) "Opened results in browser. Choose the video." else "YouTube unavailable")
        }
        if (!auto) return done(true,"Opened results for manual selection.")
        if (ax == null) return done(false,"Opened results. Enable DOT Controls for automatic selection.")
        val start = SystemClock.elapsedRealtime()
        val touches = ax.touchSequence
        val main = Handler(Looper.getMainLooper())
        var entered = false
        val poll = object : Runnable {
            override fun run() {
                val elapsed = SystemClock.elapsedRealtime() - start
                if (id != searchId || !active() || ax !== SkydiveWindows.instance || !app.canAct() || elapsed > 7000 ||
                    ax.touchSequence != touches || app.studio.getBoolean("protective",false) ||
                    app.studio.getBoolean("private",false)) return done(false,"Automatic selection stopped. Check results.")
                val here = runCatching { ax.target()?.app == YOUTUBE }.getOrDefault(false)
                if (here) {
                    entered = true
                    if (runCatching { select(ax,title,1,true) }.getOrDefault(false))
                        return done(true,"Selected matching video. Check playback.")
                } else if (entered) return done(false,"Left YouTube")
                main.postDelayed(this,if (elapsed < 2000) 320 else 650)
            }
        }
        main.postDelayed(poll,600)
    }
}
