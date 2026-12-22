package com.akash.dot.skydive

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlin.math.roundToInt

/** Exact Accessibility tree lookup so DOT taps the exact chat/button center instead of guessing pixels. */
internal object SkydiveNodeFinder {
    data class NodeMatch(val label: String, val centerX: Int, val centerY: Int, val score: Int)

    private fun compact(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    private fun nodeLabel(node: AccessibilityNodeInfo): String {
        val t = node.text?.toString()?.trim().orEmpty()
        if (t.isNotEmpty()) return t
        return node.contentDescription?.toString()?.trim().orEmpty()
    }

    private fun safeRoot(ax: SkydiveWindows): AccessibilityNodeInfo? {
        val target = runCatching { ax.target() }.getOrNull() ?: return null
        val window = ax.windows.firstOrNull { it.id == target.id } ?: return null
        if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
            window.type != AccessibilityWindowInfo.TYPE_SYSTEM) return null
        return window.root
    }

    /** Finds the exact physical screen (centerX, centerY) for a visible label/chat name. */
    fun findBestMatch(ax: SkydiveWindows, query: String, screen: Rect): NodeMatch? {
        val root = safeRoot(ax) ?: return null
        val q = query.trim().lowercase()
        val qCompact = compact(q)
        if (q.isEmpty()) return null

        var best: NodeMatch? = null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        val bounds = Rect()

        while (queue.isNotEmpty() && visited < 400) {
            val node = queue.removeFirst()
            visited++
            if (!node.isVisibleToUser || node.isPassword) continue

            val label = nodeLabel(node)
            if (label.isNotEmpty()) {
                val low = label.lowercase()
                val lowCompact = compact(label)
                val score = when {
                    low == q -> 100
                    qCompact.isNotEmpty() && lowCompact == qCompact -> 95
                    low.startsWith(q) -> 80
                    low.contains(q) -> 60 - minOf(20, label.length / 5)
                    qCompact.length >= 3 && lowCompact.contains(qCompact) -> 45 - minOf(15, label.length / 5)
                    else -> 0
                }
                if (score > 0) {
                    node.getBoundsInScreen(bounds)
                    val cx = bounds.centerX()
                    val cy = bounds.centerY()
                    if (bounds.width() > 4 && bounds.height() > 4 && screen.contains(cx, cy)) {
                        val candidate = NodeMatch(label.take(80), cx, cy, score)
                        if (best == null || candidate.score > best.score ||
                            (candidate.score == best.score && label.length < best.label.length)) {
                            best = candidate
                        }
                    }
                }
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(queue::addLast)
            }
        }
        return best
    }

    /** Compact list of visible labeled items with exact normalized (0..1000) center coordinates. */
    fun listElements(ax: SkydiveWindows, screen: Rect, limit: Int = 45): String {
        val root = safeRoot(ax) ?: return "No accessible screen elements available."
        val items = ArrayList<String>()
        val seen = HashSet<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        val bounds = Rect()
        val w = maxOf(1, screen.width() - 1)
        val h = maxOf(1, screen.height() - 1)

        while (queue.isNotEmpty() && visited < 350 && items.size < limit) {
            val node = queue.removeFirst()
            visited++
            if (!node.isVisibleToUser || node.isPassword) continue

            val label = nodeLabel(node)
            if (label.isNotEmpty() && label.length <= 60) {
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
