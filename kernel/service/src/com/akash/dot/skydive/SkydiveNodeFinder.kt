package com.akash.dot.skydive

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlin.math.roundToInt

/** Exact Accessibility tree lookup (text, contentDescription, and viewIdResourceName)
 * so DOT taps the exact chat/camera/gallery button center instead of guessing pixels. */
internal object SkydiveNodeFinder {
    data class NodeMatch(
        val label: String,
        val centerX: Int,
        val centerY: Int,
        val score: Int,
        val clickable: Boolean = false
    )

    private val punctuation = Regex("""[^\p{L}\p{M}\p{N}]""")
    private fun compact(s: String): String = s.lowercase().replace(punctuation, "")

    private fun nodeTextOrDesc(node: AccessibilityNodeInfo): String {
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val text = node.text?.toString()?.trim().orEmpty()
        return when {
            text.isNotEmpty() -> text
            desc.isNotEmpty() -> desc
            else -> ""
        }
    }

    private fun nodeIdTail(node: AccessibilityNodeInfo): String {
        val id = node.viewIdResourceName ?: return ""
        return id.substringAfterLast('/').trim()
    }

    private fun safeRoot(ax: SkydiveWindows): AccessibilityNodeInfo? {
        val target = runCatching { ax.target() }.getOrNull() ?: return null
        val window = ax.windows.firstOrNull { it.id == target.id } ?: return null
        if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
            window.type != AccessibilityWindowInfo.TYPE_SYSTEM) return null
        return window.root
    }

    /** Score a node against one or more candidate keywords (supports text, contentDescription & resource IDs). */
    fun scoreNode(label: String, resourceIdTail: String, candidates: List<String>): Int {
        var best = 0
        val lowLabel = label.lowercase()
        val compLabel = compact(label)
        val lowId = resourceIdTail.lowercase().replace('_', ' ')
        val compId = compact(resourceIdTail)
        for (raw in candidates) {
            val q = raw.trim().lowercase()
            if (q.isEmpty()) continue
            val qComp = compact(q)
            val s = when {
                lowLabel.isNotEmpty() && lowLabel == q -> 100
                compLabel.isNotEmpty() && qComp.isNotEmpty() && compLabel == qComp -> 96
                lowId.isNotEmpty() && lowId == q -> 92
                compId.isNotEmpty() && qComp.isNotEmpty() && compId == qComp -> 88
                lowLabel.isNotEmpty() && lowLabel.startsWith(q) -> 82
                lowLabel.isNotEmpty() && lowLabel.contains(q) -> 70 - minOf(20, label.length / 5)
                qComp.length >= 3 && compLabel.contains(qComp) -> 56 - minOf(15, label.length / 5)
                lowId.isNotEmpty() && lowId.contains(q) -> 52
                qComp.length >= 4 && compId.contains(qComp) -> 48
                else -> 0
            }
            if (s > best) best = s
        }
        return best
    }

    /** Finds the exact physical screen (centerX, centerY) for a single label/chat name. */
    fun findBestMatch(ax: SkydiveWindows, query: String, screen: Rect): NodeMatch? =
        findByAny(ax, listOf(query), screen)

    /** Finds the best visible node matching any of the provided synonym/ID candidates. */
    fun findByAny(
        ax: SkydiveWindows,
        candidates: List<String>,
        screen: Rect,
        preferClickable: Boolean = true,
        minTopFraction: Float = 0f,
        maxTopFraction: Float = 1f
    ): NodeMatch? {
        val root = safeRoot(ax) ?: return null
        if (candidates.isEmpty()) return null

        var best: NodeMatch? = null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        val bounds = Rect()
        val minY = (screen.top + screen.height() * minTopFraction).toInt()
        val maxY = (screen.top + screen.height() * maxTopFraction).toInt()

        while (queue.isNotEmpty() && visited < 500) {
            val node = queue.removeFirst()
            visited++
            if (!node.isVisibleToUser || node.isPassword) continue

            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val idTail = nodeIdTail(node)
            val label = text.ifEmpty { desc }

            var score = scoreNode(label, idTail, candidates)
            if (score == 0 && desc.isNotEmpty() && desc != label) {
                score = scoreNode(desc, "", candidates)
            }
            if (score > 0) {
                node.getBoundsInScreen(bounds)
                val cx = bounds.centerX()
                val cy = bounds.centerY()
                if (bounds.width() > 6 && bounds.height() > 6 && screen.contains(cx, cy) && cy in minY..maxY) {
                    val isClick = node.isClickable || node.parent?.isClickable == true
                    val adjusted = score + if (preferClickable && isClick) 6 else 0
                    val display = label.ifEmpty { idTail }.take(80)
                    val candidate = NodeMatch(display, cx, cy, adjusted, isClick)
                    if (best == null || candidate.score > best.score ||
                        (candidate.score == best.score && display.length < best.label.length)) {
                        best = candidate
                    }
                }
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(queue::addLast)
            }
        }
        return best
    }

    /** Fallback: clicks a node directly via Accessibility ACTION_CLICK if a custom view ignores gestures. */
    fun performClickByAny(ax: SkydiveWindows, candidates: List<String>, screen: Rect): String? {
        val root = safeRoot(ax) ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = 0
        var bestLabel = ""
        val bounds = Rect()

        while (queue.isNotEmpty() && visited < 500) {
            val node = queue.removeFirst()
            visited++
            if (!node.isVisibleToUser || node.isPassword) continue
            val label = nodeTextOrDesc(node)
            val idTail = nodeIdTail(node)
            val score = scoreNode(label, idTail, candidates)
            if (score > bestScore) {
                node.getBoundsInScreen(bounds)
                if (bounds.width() > 6 && bounds.height() > 6 && screen.contains(bounds.centerX(), bounds.centerY())) {
                    bestScore = score
                    bestNode = node
                    bestLabel = label.ifEmpty { idTail }.take(60)
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(queue::addLast)
            }
        }
        var target: AccessibilityNodeInfo? = bestNode ?: return null
        var depth = 0
        while (target != null && depth < 4) {
            if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return bestLabel
            }
            target = target.parent
            depth++
        }
        return null
    }

    /** Read headings, labels and actionable controls independently, including icon descriptions. */
    fun listElements(ax: SkydiveWindows, screen: Rect, limit: Int = 70): String {
        val root = safeRoot(ax) ?: return "No accessible screen elements available."
        val groups = linkedMapOf("Headings" to linkedSetOf<String>(), "Controls" to linkedSetOf(),
            "Fields" to linkedSetOf(), "Text" to linkedSetOf())
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        val bounds = Rect()
        while (queue.isNotEmpty() && visited++ < 700) {
            val node = queue.removeFirst()
            if (node.isPassword) continue
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
            if (!node.isVisibleToUser) continue
            node.getBoundsInScreen(bounds)
            if (!bounds.intersect(screen)) continue
            val group = when {
                node.isHeading -> "Headings"
                node.isEditable -> "Fields"
                node.isClickable || node.isCheckable || node.isLongClickable -> "Controls"
                else -> "Text"
            }
            val label = listOfNotNull(if (node.isEditable) node.hintText else node.text,
                node.contentDescription).map { it.toString().trim().take(80) }.filter { it.isNotBlank() }
                .distinct().joinToString(" / ")
            val id = if (group == "Controls") nodeIdTail(node).take(48) else ""
            if (label.isBlank() && id.isBlank()) continue
            val state = when {
                !node.isEnabled -> "disabled"
                node.isSelected -> "selected"
                node.isCheckable -> if (node.isChecked) "checked" else "unchecked"
                else -> ""
            }
            val entry = listOf(label,if (id.isEmpty()) "" else "#$id",state).filter { it.isNotEmpty() }.joinToString(" ")
            val x = ((bounds.centerX()-screen.left)*1000.0/screen.width()).roundToInt()
            val y = ((bounds.centerY()-screen.top)*1000.0/screen.height()).roundToInt()
            groups.getValue(group).add("$entry ($x,$y)")
        }
        var remaining = limit
        return groups.mapNotNull { (name,items) ->
            val entries = items.take(minOf(remaining,if (name == "Headings") 12 else limit))
            remaining -= entries.size
            if (entries.isEmpty()) null else "$name: " + entries.joinToString("; ")
        }.joinToString("\n").ifEmpty { "No labeled elements found." }
    }
}
