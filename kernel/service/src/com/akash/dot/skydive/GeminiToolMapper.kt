package com.akash.dot.skydive

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Maps Gemini Live normalized (0..1000) tool calls to DOT's local Accessibility & app actions. */
internal object GeminiToolMapper {
    data class InstalledApp(val label: String, val packageName: String)

    sealed class Action {
        data class Dispatch(val method: String, val params: JSONObject) : Action()
        object ListApps : Action()
        data class OpenApp(val query: String) : Action()
        object GoHome : Action()
        object EndSession : Action()
        data class Invalid(val reason: String) : Action()
    }

    fun captureSize(width: Int, height: Int): Pair<Int, Int> {
        val longEdge = 270 * maxOf(width, height) / minOf(width, height) * 2
        return if (width > height) longEdge to 540 else 540 to longEdge
    }

    fun scaleCoord(value: Int, size: Int): Int {
        if (size <= 1) return 0
        val clamped = value.coerceIn(0, 1000)
        return ((clamped / 1000.0) * (size - 1)).roundToInt().coerceIn(0, size - 1)
    }

    /** Smart fuzzy lookup for finding installed apps by spoken name (case-insensitive, spaces stripped). */
    fun matchApp(query: String, apps: List<InstalledApp>): InstalledApp? {
        val q = query.trim().lowercase()
        if (q.isEmpty() || apps.isEmpty()) return null
        val qCompact = q.replace(Regex("[^a-z0-9]"), "")

        // 1. Exact label match
        apps.firstOrNull { it.label.lowercase() == q }?.let { return it }
        // 2. Compact exact match (e.g. "whats app" -> "WhatsApp")
        if (qCompact.isNotEmpty()) {
            apps.firstOrNull { it.label.lowercase().replace(Regex("[^a-z0-9]"), "") == qCompact }?.let { return it }
        }
        // 3. Prefix match on label
        apps.firstOrNull { it.label.lowercase().startsWith(q) }?.let { return it }
        // 4. Contains match on label
        apps.filter { it.label.lowercase().contains(q) }
            .minByOrNull { it.label.length }?.let { return it }
        // 5. Compact contains match (handles "playstore", "googlemaps", etc.)
        if (qCompact.length >= 3) {
            apps.filter { it.label.lowercase().replace(Regex("[^a-z0-9]"), "").contains(qCompact) }
                .minByOrNull { it.label.length }?.let { return it }
        }
        // 6. Package name match (e.g. "chrome", "instagram", "youtube")
        if (qCompact.length >= 3) {
            apps.filter { it.packageName.lowercase().contains(qCompact) }
                .minByOrNull { it.packageName.length }?.let { return it }
        }
        return null
    }

    fun map(name: String, args: JSONObject, epoch: Long, frameW: Int, frameH: Int): Action {
        // App launch & session tools do not require a screen frame.
        when (name) {
            "list_apps" -> return Action.ListApps
            "open_app" -> {
                val appName = args.optString("name", "").trim()
                return if (appName.isEmpty()) Action.Invalid("App name is required")
                else Action.OpenApp(appName)
            }
            "end_session" -> return Action.EndSession
            "press_key" -> {
                val raw = args.optString("key").lowercase()
                if (raw == "home") return Action.GoHome
                if (raw in setOf("all_apps", "apps", "spotlight")) {
                    return Action.Dispatch("press_key", JSONObject().put("input_window", epoch).put("key", "spotlight"))
                }
                if (raw in setOf("back", "esc", "escape", "enter", "return", "backspace", "delete", "tab")) {
                    return Action.Dispatch("press_key", JSONObject().put("input_window", epoch).put("key", raw))
                }
                return Action.Invalid("Unsupported key: $raw")
            }
            "type_text" -> {
                val text = args.optString("text", "")
                if (text.isEmpty() || text.length > 8192) return Action.Invalid("text must be 1..8192 characters")
                return Action.Dispatch("type_text", JSONObject().put("input_window", epoch).put("text", text))
            }
            "show_message" -> {
                val text = args.optString("text", "").trim()
                if (text.isEmpty()) return Action.Invalid("text is required")
                return Action.Dispatch("skydive_label", JSONObject().put("input_window", epoch).put("text", text.take(240)))
            }
            "clear_highlights" -> {
                return Action.Dispatch("skydive_ink", JSONObject().put("input_window", epoch).put("clear", true))
            }
        }

        if (frameW <= 0 || frameH <= 0) return Action.Invalid("No screen frame available yet")
        return when (name) {
            "tap" -> {
                if (!args.has("x") || !args.has("y")) return Action.Invalid("Missing x or y")
                val x = scaleCoord(args.optInt("x", -1), frameW)
                val y = scaleCoord(args.optInt("y", -1), frameH)
                val longPress = args.optBoolean("long_press", false)
                Action.Dispatch(
                    "click",
                    JSONObject()
                        .put("input_window", epoch)
                        .put("x", x)
                        .put("y", y)
                        .put("mouse_button", if (longPress) "right" else "left")
                )
            }
            "swipe" -> {
                if (!args.has("from_x") || !args.has("from_y") || !args.has("to_x") || !args.has("to_y"))
                    return Action.Invalid("Missing swipe coordinates")
                val fx = scaleCoord(args.optInt("from_x"), frameW)
                val fy = scaleCoord(args.optInt("from_y"), frameH)
                val tx = scaleCoord(args.optInt("to_x"), frameW)
                val ty = scaleCoord(args.optInt("to_y"), frameH)
                Action.Dispatch(
                    "drag",
                    JSONObject()
                        .put("input_window", epoch)
                        .put("from_x", fx)
                        .put("from_y", fy)
                        .put("to_x", tx)
                        .put("to_y", ty)
                )
            }
            "scroll" -> {
                val cx = frameW / 2
                val cy = frameH / 2
                val dx = (frameW * 0.30).roundToInt()
                val dy = (frameH * 0.32).roundToInt()
                val (fx, fy, tx, ty) = when (args.optString("direction").lowercase()) {
                    "down" -> listOf(cx, (cy + dy).coerceAtMost(frameH - 1), cx, (cy - dy).coerceAtLeast(0))
                    "up" -> listOf(cx, (cy - dy).coerceAtLeast(0), cx, (cy + dy).coerceAtMost(frameH - 1))
                    "right" -> listOf((cx + dx).coerceAtMost(frameW - 1), cy, (cx - dx).coerceAtLeast(0), cy)
                    "left" -> listOf((cx - dx).coerceAtLeast(0), cy, (cx + dx).coerceAtMost(frameW - 1), cy)
                    else -> return Action.Invalid("direction must be up, down, left, or right")
                }
                Action.Dispatch(
                    "drag",
                    JSONObject()
                        .put("input_window", epoch)
                        .put("from_x", fx)
                        .put("from_y", fy)
                        .put("to_x", tx)
                        .put("to_y", ty)
                )
            }
            "draw_highlight" -> {
                if (!args.has("x") || !args.has("y")) return Action.Invalid("Missing x or y")
                val x = scaleCoord(args.optInt("x"), frameW)
                val y = scaleCoord(args.optInt("y"), frameH)
                val color = args.optString("color", "blue").ifBlank { "blue" }
                val text = args.optString("text", "").trim()
                val params = JSONObject()
                    .put("input_window", epoch)
                    .put("xy", JSONArray().put(x).put(y))
                    .put("color", color)
                    .put("size", if (text.isNotEmpty()) 24 else 18)
                if (text.isNotEmpty()) params.put("text", text.take(200))
                Action.Dispatch("skydive_ink", params)
            }
            else -> Action.Invalid("Unknown tool: $name")
        }
    }

    fun functionDeclarations(): JSONArray = JSONArray()
        .put(fn("open_app", "Directly find and open an installed app by its name (ALWAYS prefer this over searching the home screen).", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("name", JSONObject().put("type", "STRING").put("description", "App name such as YouTube, WhatsApp, Instagram, Settings, Chrome, Camera")))
            .put("required", JSONArray().put("name"))))
        .put(fn("list_apps", "List installed launchable app names on this phone if open_app could not find an app.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject())))
        .put(fn("tap", "Tap on the Android screen at normalized coordinates (0..1000).", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("x", numProp("Horizontal coordinate from 0 (left) to 1000 (right)"))
                .put("y", numProp("Vertical coordinate from 0 (top) to 1000 (bottom)"))
                .put("long_press", JSONObject().put("type", "BOOLEAN").put("description", "Set true for a long press")))
            .put("required", JSONArray().put("x").put("y"))))
        .put(fn("swipe", "Swipe or drag on the screen using normalized coordinates (0..1000).", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("from_x", numProp("Start X (0..1000)"))
                .put("from_y", numProp("Start Y (0..1000)"))
                .put("to_x", numProp("End X (0..1000)"))
                .put("to_y", numProp("End Y (0..1000)")))
            .put("required", JSONArray().put("from_x").put("from_y").put("to_x").put("to_y"))))
        .put(fn("scroll", "Scroll the current view up, down, left, or right.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("direction", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("up").put("down").put("left").put("right"))
                    .put("description", "Content direction to scroll toward (down reveals lower content).")))
            .put("required", JSONArray().put("direction"))))
        .put(fn("type_text", "Type text into the currently focused editable field.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("text", JSONObject().put("type", "STRING").put("description", "Text to insert")))
            .put("required", JSONArray().put("text"))))
        .put(fn("press_key", "Press a navigation or editing key.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("key", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("back").put("home").put("all_apps").put("enter").put("backspace").put("delete").put("tab"))
                    .put("description", "Key name")))
            .put("required", JSONArray().put("key"))))
        .put(fn("draw_highlight", "Place a visual highlight or short caption on the screen without tapping.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("x", numProp("Horizontal coordinate (0..1000)"))
                .put("y", numProp("Vertical coordinate (0..1000)"))
                .put("color", JSONObject().put("type", "STRING").put("description", "Color name like blue, red, green, yellow, white"))
                .put("text", JSONObject().put("type", "STRING").put("description", "Optional short label")))
            .put("required", JSONArray().put("x").put("y"))))
        .put(fn("clear_highlights", "Clear any highlights drawn on the screen.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject())))
        .put(fn("show_message", "Show a brief status message pill at the top of the screen.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("text", JSONObject().put("type", "STRING").put("description", "Short status message")))
            .put("required", JSONArray().put("text"))))
        .put(fn("end_session", "End the voice assistant session when the user says goodbye or asks to stop.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject())))

    private fun fn(name: String, desc: String, parameters: JSONObject) = JSONObject()
        .put("name", name)
        .put("description", desc)
        .put("parameters", parameters)

    private fun numProp(desc: String) = JSONObject()
        .put("type", "INTEGER")
        .put("description", desc)
}
