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

    /** Compact list of visible labeled (or camera/gallery id-bearing) items with normalized (0..1000) centers. */
    fun listElements(ax: SkydiveWindows, screen: Rect, limit: Int = 50): String {
        val root = safeRoot(ax) ?: return "No accessible screen elements available."
        val items = ArrayList<String>()
        val seen = HashSet<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        val bounds = Rect()
        val w = maxOf(1, screen.width() - 1)
        val h = maxOf(1, screen.height() - 1)

        while (queue.isNotEmpty() && visited < 400 && items.size < limit) {
            val node = queue.removeFirst()
            visited++
            if (!node.isVisibleToUser || node.isPassword) continue

            val text = nodeTextOrDesc(node)
            val idTail = nodeIdTail(node)
            val label = when {
                text.isNotEmpty() && text.length <= 60 -> text
                node.isClickable && idTail.isNotEmpty() && idTail.length <= 40 -> "#$idTail"
                else -> ""
            }
            if (label.isNotEmpty()) {
                node.getBoundsInScreen(bounds)
                val cx = bounds.centerX()
                val cy = bounds.centerY()
                if (bounds.width() > 8 && bounds.height() > 8 && screen.contains(cx, cy)) {
                    val nx = ((cx * 1000.0) / w).roundToInt().coerceIn(0, 1000)
                    val ny = ((cy * 1000.0) / h).roundToInt().coerceIn(0, 1000)
                    val key = "${label.lowercase()}@${nx / 20},${ny / 20}"
                    if (seen.add(key)) {
                        items.add("\"${label.replace("\"", "'")}\"($nx,$ny)")
                    }
                }
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(queue::addLast)
            }
        }
        return if (items.isEmpty()) "No labeled elements found." else items.joinToString("; ")
    }
}
