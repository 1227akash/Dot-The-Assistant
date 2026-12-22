package com.akash.dot.skydive

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Maps Gemini Live normalized (0..1000) tool calls to DOT's local Accessibility actions. */
internal object GeminiToolMapper {
    sealed class Action {
        data class Dispatch(val method: String, val params: JSONObject) : Action()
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

    fun map(name: String, args: JSONObject, epoch: Long, frameW: Int, frameH: Int): Action {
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
            "type_text" -> {
                val text = args.optString("text", "")
                if (text.isEmpty() || text.length > 8192) return Action.Invalid("text must be 1..8192 characters")
                Action.Dispatch(
                    "type_text",
                    JSONObject()
                        .put("input_window", epoch)
                        .put("text", text)
                )
            }
            "press_key" -> {
                val raw = args.optString("key").lowercase()
                when (raw) {
                    "home" -> Action.GoHome
                    "all_apps", "apps", "spotlight" -> Action.Dispatch(
                        "press_key",
                        JSONObject().put("input_window", epoch).put("key", "spotlight")
                    )
                    "back", "esc", "escape", "enter", "return", "backspace", "delete", "tab" -> Action.Dispatch(
                        "press_key",
                        JSONObject().put("input_window", epoch).put("key", raw)
                    )
                    else -> Action.Invalid("Unsupported key: $raw")
                }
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
            "clear_highlights" -> Action.Dispatch(
                "skydive_ink",
                JSONObject().put("input_window", epoch).put("clear", true)
            )
            "show_message" -> {
                val text = args.optString("text", "").trim()
                if (text.isEmpty()) return Action.Invalid("text is required")
                Action.Dispatch(
                    "skydive_label",
                    JSONObject().put("input_window", epoch).put("text", text.take(240))
                )
            }
            "end_session" -> Action.EndSession
            else -> Action.Invalid("Unknown tool: $name")
        }
    }

    fun functionDeclarations(): JSONArray = JSONArray()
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
