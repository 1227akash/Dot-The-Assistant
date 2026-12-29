package com.akash.dot.skydive

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo as Node

internal object ExactTarget {
    private val spaces = Regex("""\s+""")
    private val tabs = setOf("tab","tabs","टैब","टैब्स","टैब स्विचर","tab switcher","show tabs","switch tabs","सभी टैब")
    private val newTab = setOf("new tab","नया टैब","नई टैब","naya tab")
    private val tabIds = setOf("tab_switcher_button","tab_switcher","toolbar_tab_switcher_button","tab_switcher_button_view","tab_switcher_button_container")
    private val tabCount = Regex("""(?:switch tabs|show tabs|tabs|tab switcher)[,. ]+\d+(?: open)? tabs?\.?""")
    private val brave = Regex("""(?:brave|ब्रेव)(?: browser| ब्राउज़र| ब्राउजर)?""")
    private val verbs = Regex("""(?:open|show|tap(?: on)?|click(?: on)?|press|select|खोलो|खोलना|खोल|खोल दो|खोल दे|खोल कर|खोल के|खोलकर|खोलके|दिखाओ|khol(?:o| do| de| ke|kar)?|(?:ओपन|क्लिक|टैप|open|click|tap) (?:कर|करो|कर दे|कर दो|karo|kar|kar do))""")
    private fun norm(input: String) = input.trim().lowercase().replace(spaces," ")
    fun isTab(label: String) = norm(label) in tabs || norm(label) in newTab
    fun wantsBrave(input: String) = brave.containsMatchIn(norm(input))
    fun spoken(input: String): String? {
        val s = norm(input).trimEnd('।','.',',','!').replaceFirst(Regex("""^(?:hey dot|dot|डॉट|please)[ ,]+"""),"")
        if (s.length !in 2..110 || Regex("""(?:^| )(?:मत|नहीं|not|don't|no|mat|nahi|never)(?: |$)""").containsMatchIn(s)) return null
        val browser = s.replace(brave," ").replace(verbs," ")
            .replace(Regex("""(?:^|\s)(?:में|का|के|को|पर|पे|in|on|and|then|aur|और|me|mein|par|ko|कर|के|do|karo|करो|दो|दे)(?=\s|$)""")," ")
        val label = norm(browser)
        if (isTab(label) && (verbs.containsMatchIn(s) || s == label || wantsBrave(s))) return label
        return Regex("""(?:tap(?: on)?|click(?: on)?|press|select|open) (.+)""").matchEntire(s)?.groupValues?.get(1)
            ?: Regex("""(.+?)(?: (?:पर|पे|को|par|pe|ko))? (?:क्लिक करो|टैप करो|खोलो|खोल दो|खोल दे|khol do|kholo|click karo|tap karo|open karo)""").matchEntire(s)?.groupValues?.get(1)
    }
    fun matches(query: String, text: String, description: String, id: String, browser: Boolean): Boolean {
        val q = norm(query).removePrefix("#")
        if (q.isBlank()) return false
        val labels = listOf(norm(text),norm(description))
        if (browser && q in tabs) {
            if (labels.any { "download" in it || "डाउनलोड" in it || it in newTab }) return false
            return id in tabIds || labels.any { it in tabs || tabCount.matches(it) }
        }
        if (browser && q in newTab) return id in setOf("new_tab_button","new_tab_menu_id") || labels.any { it in newTab }
        return q in labels || (id.isNotEmpty() && (id == q || (labels.all { it.isBlank() } && id.replace('_',' ') == q)))
    }

    data class Hit(val node: Node, val label: String, val bounds: Rect, val source: Node, val query: String, val browser: Boolean)
    private fun match(n: Node, query: String, browser: Boolean) = matches(query,n.text?.toString().orEmpty(),
        n.contentDescription?.toString().orEmpty(),n.viewIdResourceName?.substringAfterLast('/').orEmpty(),browser)

    fun find(ax: SkydiveWindows, query: String, screen: Rect, long: Boolean): Hit? {
        val target = ax.target() ?: return null
        val root = ax.windows.firstOrNull { it.id == target.id }?.root ?: return null
        val browser = target.app in setOf("com.brave.browser","com.brave.browser_beta","com.brave.browser_nightly","com.android.chrome")
        val queue = ArrayDeque<Node>()
        queue.add(root)
        var visited = 0
        var hit: Hit? = null
        while (queue.isNotEmpty()) {
            if (++visited > 1200) return null
            val n = queue.removeFirst()
            if (n.isPassword || n.windowId != target.id) continue
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::addLast)
            if (!n.isVisibleToUser || !n.isEnabled || !match(n,query,browser)) continue
            val b = Rect().also(n::getBoundsInScreen)
            if (!b.intersect(screen) || b.isEmpty) continue
            fun clickable(node: Node) = if (long) node.isLongClickable else node.isClickable
            val button = if (clickable(n)) n else n.parent?.takeIf { clickable(it) && it.childCount <= 4 } ?: continue
            if (!button.isEnabled || !button.isVisibleToUser || button.windowId != target.id) continue
            if (hit != null && hit.node != button) return null
            hit = Hit(button,n.contentDescription?.toString() ?: n.text?.toString() ?: query,b,n,query,browser)
        }
        return hit
    }

    fun click(ax: SkydiveWindows, hit: Hit, long: Boolean): Boolean = with(hit) {
        if (ax.target()?.id != node.windowId || !source.refresh() || !node.refresh() ||
            !source.isVisibleToUser || !node.isVisibleToUser || !node.isEnabled || source.isPassword ||
            !match(source,query,browser) || (source != node && source.parent != node)) return false
        node.performAction(if (long) Node.ACTION_LONG_CLICK else Node.ACTION_CLICK)
    }
}
