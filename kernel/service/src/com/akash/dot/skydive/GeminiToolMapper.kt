package com.akash.dot.skydive

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Maps Gemini Live normalized (0..1000) tool calls to DOT's local Accessibility, media, app & calling actions. */
internal object GeminiToolMapper {
    data class InstalledApp(val label: String, val packageName: String)
    data class ContactEntry(val name: String, val phone: String, val spokenAlias: String? = null)

    sealed class Action {
        data class Dispatch(val method: String, val params: JSONObject) : Action()
        data class TapText(val query: String, val longPress: Boolean) : Action()
        object ListScreenElements : Action()
        object ListApps : Action()
        data class OpenApp(val query: String) : Action()
        object Capture : Action()
        object SendMessage : Action()
        data class CallContact(val query: String) : Action()
        data class SetSpeakerphone(val enabled: Boolean) : Action()
        data class SetVolume(val action: String, val stream: String, val level: Int?) : Action()
        data class CameraAction(val action: String) : Action()
        data class OpenLatestMedia(val kind: String) : Action()
        data class GalleryAction(val action: String, val kind: String) : Action()
        data class Video(val title: String, val index: Int, val search: Boolean) : Action()
        data class MediaControl(val action: String) : Action()
        object OpenNotifications : Action()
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

    private fun compact(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    /** Resolves common system/built-in app names directly to canonical keys so DOT never
     * opens the wrong app (e.g. Amazon/Flipkart instead of Settings, or Settings instead of Browser). */
    fun systemAppRoute(query: String): String? {
        val q = query.trim().lowercase().replace(Regex("\\s+"), " ")
        return when {
            q.contains("developer option") || q.contains("usb debugging") || q.contains("wireless debugging") -> "protected_developer"
            q in setOf("settings", "setting", "mobile settings", "phone settings", "system settings", "device settings", "android settings", "seting", "setings") -> "settings"
            q in setOf("wifi", "wi-fi", "wifi settings", "wi-fi settings") -> "wifi"
            q in setOf("bluetooth", "bluetooth settings", "bt") -> "bluetooth"
            q in setOf("display", "display settings", "brightness", "screen settings") -> "display"
            q in setOf("sound", "sound settings", "volume settings", "audio settings") -> "sound"
            q in setOf("battery", "battery settings", "power settings") -> "battery"
            q in setOf("storage", "storage settings") -> "storage"
            q in setOf("app settings", "apps settings", "manage apps", "all apps settings") -> "apps"
            q in setOf("browser", "web browser", "internet", "internet browser", "net browser") -> "browser"
            q in setOf("camera", "cam", "photo camera") -> "camera"
            q in setOf("video camera", "video recorder") -> "video_camera"
            q in setOf("phone", "dialer", "keypad", "phone app") -> "phone"
            q in setOf("contacts", "contact", "phonebook", "contact list") -> "contacts"
            q in setOf("gallery", "photos", "photo gallery") -> "gallery"
            q in setOf("messages", "message", "sms") -> "messages"
            q in setOf("calculator", "calc") -> "calculator"
            q in setOf("calendar", "calender") -> "calendar"
            q in setOf("clock", "alarm", "alarms") -> "clock"
            else -> null
        }
    }

    /** Hard safety guard preventing accidental toggling of sensitive OS settings. */
    fun isProtectedSetting(text: String): Boolean {
        val low = text.trim().lowercase()
        return low.contains("developer option") ||
            low.contains("usb debugging") ||
            low.contains("wireless debugging") ||
            low.contains("factory reset") ||
            low.contains("erase all data")
    }

    /** Strict fuzzy lookup for finding installed apps by spoken name without opening wrong apps. */
    fun matchApp(query: String, apps: List<InstalledApp>): InstalledApp? {
        val q = query.trim().lowercase()
        if (q.isEmpty() || apps.isEmpty()) return null
        val qCompact = compact(q)

        // 1. Exact label match
        apps.firstOrNull { it.label.lowercase() == q }?.let { return it }
        // 2. Compact exact match ("whats app" -> "WhatsApp")
        if (qCompact.isNotEmpty()) {
            apps.firstOrNull { compact(it.label) == qCompact }?.let { return it }
        }
        // 3. Exact whole word match in label ("amazon" -> "Amazon Shopping")
        apps.firstOrNull { app ->
            app.label.lowercase().split(Regex("[^a-z0-9]+")).any { it == q }
        }?.let { return it }
        // 4. Prefix match (min 3 chars)
        if (q.length >= 3) {
            apps.firstOrNull { it.label.lowercase().startsWith(q) }?.let { return it }
        }
        // 5. Strict contains match (min 4 chars AND meaningful portion of label)
        if (qCompact.length >= 4) {
            apps.filter { app ->
                val cLabel = compact(app.label)
                cLabel.contains(qCompact) && qCompact.length * 100 / maxOf(1, cLabel.length) >= 45
            }.minByOrNull { it.label.length }?.let { return it }
            // 6. Exact package segment match (e.g. "chrome" matches "com.android.chrome")
            apps.firstOrNull { app ->
                app.packageName.lowercase().split('.').any { it == qCompact }
            }?.let { return it }
        }
        return null
    }

    private val callWords = Regex("""(?i)\b(please|pls|plz|ko|ka|ki|call|phone|ring|dial|karo|kardo|karna|lagao|laga\s*do|milao|कॉल|फोन|को|करो|करदो|लगाओ|मिलाओ|प्लीज)\b""")
    private val spaces = Regex("""\s+""")
    private val phoneLayout = Regex("""[\s().-]""")
    private val normalNumber = Regex("""\+?[0-9]{3,15}""")
    fun phone(raw: String): String? = raw.replace(phoneLayout,"").takeIf { normalNumber.matches(it) }

    /** A tie across numbers must never be resolved by address book order. */
    fun matchContact(query: String, contacts: List<ContactEntry>): ContactEntry? {
        val raw = query.trim().lowercase()
        val q = raw.replace(callWords, " ").replace(spaces," ").trim().ifEmpty { raw }
        if (q.isEmpty()) return null
        val joined = q.replace(" ","")
        val first = q.substringBefore(" ")
        var rank = 0
        var best: ContactEntry? = null
        var tied = false
        for (entry in contacts) {
            val name = entry.name.trim().lowercase()
            val score = when {
                name == raw -> 6
                name == q -> 5
                name.replace(" ","") == joined -> 4
                q in name.split(' ') -> 3
                q.length >= 3 && name.contains(q) -> 2
                first != q && first.length >= 3 && first in name.split(' ') -> 1
                else -> continue
            }
            if (score > rank) {
                rank = score
                best = entry
                tied = false
            } else if (score == rank && phone(best!!.phone) != phone(entry.phone)) tied = true
        }
        return best.takeUnless { tied }
    }

    fun exactContact(query: String, entry: ContactEntry) =
        query.trim().equals(entry.name.trim(), ignoreCase = true)

    // Only after matchContact has ruled out ties across distinct numbers.
    fun directMatch(query: String, entry: ContactEntry): Boolean {
        val name = query.trim()
        return entry.spokenAlias?.equals(name,true) == true || exactContact(name,entry) || (name.length >= 3 && !name.contains(' ') &&
            entry.name.trim().substringBefore(' ').equals(name,true))
    }

    fun map(name: String, args: JSONObject, epoch: Long, frameW: Int, frameH: Int): Action {
        when (name) {
            "list_apps" -> return Action.ListApps
            "open_app" -> {
                val appName = args.optString("name", "").trim()
                return if (appName.isEmpty()) Action.Invalid("App name is required")
                else Action.OpenApp(appName)
            }
            "screen_capture" -> return Action.Capture
            "send_message" -> return Action.SendMessage
            "call_contact" -> {
                val contactName = args.optString("name", "").trim()
                return if (contactName.isEmpty()) Action.Invalid("Contact name is required")
                else Action.CallContact(contactName)
            }
            "set_speakerphone" -> {
                return if (!args.has("enabled")) Action.Invalid("enabled (true/false) is required")
                else Action.SetSpeakerphone(args.optBoolean("enabled", true))
            }
            "set_volume" -> {
                val act = args.optString("action", "").trim().lowercase()
                val stream = args.optString("stream", "auto").trim().lowercase().ifBlank { "auto" }
                val validAct = setOf("up", "down", "mute", "unmute", "toggle_mute", "max", "set")
                val validStream = setOf("auto", "media", "call", "ring", "alarm", "notification")
                val level = if (args.has("level")) args.optInt("level", 50).coerceIn(0, 100) else null
                return when {
                    act !in validAct -> Action.Invalid("Invalid volume action: $act")
                    stream !in validStream -> Action.Invalid("Invalid volume stream: $stream")
                    act == "set" && level == null -> Action.Invalid("level (0..100) is required for set")
                    else -> Action.SetVolume(act, stream, level)
                }
            }
            "camera_action" -> {
                val act = args.optString("action", "").trim().lowercase()
                val valid = setOf(
                    "open_camera", "open_video_camera", "take_photo",
                    "flip_camera", "photo_mode", "video_mode", "start_recording", "stop_recording"
                )
                return if (act in valid) Action.CameraAction(act)
                else Action.Invalid("Invalid camera action: $act")
            }
            "open_latest_photo" -> {
                val kind = args.optString("kind", "photo").trim().lowercase().ifBlank { "photo" }
                val valid = setOf("photo", "video", "screenshot", "any")
                return if (kind in valid) Action.OpenLatestMedia(kind)
                else Action.Invalid("kind must be photo, video, screenshot, or any")
            }
            "gallery_action" -> {
                val act = args.optString("action", "").trim().lowercase()
                val kind = args.optString("kind", "photo").trim().lowercase().ifBlank { "photo" }
                val validAct = setOf("open", "share", "delete", "favorite", "info", "edit")
                val validKind = setOf("photo", "video", "screenshot", "any")
                return when {
                    act !in validAct -> Action.Invalid("Invalid gallery action: $act")
                    kind !in validKind -> Action.Invalid("kind must be photo, video, screenshot, or any")
                    else -> Action.GalleryAction(act, kind)
                }
            }
            "select_video" -> {
                val title = args.optString("title").trim()
                val index = args.optInt("index",1)
                val search = args.optBoolean("youtube_search",false)
                return if (index !in 1..12 || title.length > 180 || (search && title.isBlank()))
                    Action.Invalid("Provide a video title for search or a visible position from 1 to 12")
                else Action.Video(title,index,search)
            }
            "media_control" -> {
                val act = args.optString("action", "").trim().lowercase()
                val valid = setOf("play_pause", "pause", "play", "next", "previous", "volume_up", "volume_down", "mute")
                return if (act in valid) Action.MediaControl(act)
                else Action.Invalid("Invalid media action: $act")
            }
            "tap_text" -> {
                val text = args.optString("text", "").trim()
                return if (text.isEmpty()) Action.Invalid("text is required")
                else Action.TapText(text, args.optBoolean("long_press", false))
            }
            "get_screen_elements" -> return Action.ListScreenElements
            "end_session" -> return Action.EndSession
            "press_key" -> {
                val raw = args.optString("key").lowercase()
                return when (raw) {
                    "home" -> Action.GoHome
                    "notifications", "notification_shade", "shade" -> Action.OpenNotifications
                    "all_apps", "apps", "spotlight" ->
                        Action.Dispatch("press_key", JSONObject().put("input_window", epoch).put("key", "spotlight"))
                    "back", "esc", "escape", "enter", "return", "backspace", "delete", "tab" ->
                        Action.Dispatch("press_key", JSONObject().put("input_window", epoch).put("key", raw))
                    else -> Action.Invalid("Unsupported key: $raw")
                }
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
                        .put("duration_ms", 380L)
                )
            }
            "scroll" -> {
                val cx = frameW / 2
                val cy = frameH / 2
                val topY = (frameH * 0.24).roundToInt()
                val botY = (frameH * 0.76).roundToInt()
                val leftX = (frameW * 0.16).roundToInt()
                val rightX = (frameW * 0.84).roundToInt()
                val (fx, fy, tx, ty) = when (args.optString("direction").lowercase()) {
                    // Content scroll down / next reel: finger moves UP (bot -> top)
                    "down" -> listOf(cx, botY, cx, topY)
                    // Content scroll up / previous reel: finger moves DOWN (top -> bot)
                    "up", "pull_down" -> listOf(cx, topY, cx, botY)
                    "right" -> listOf(rightX, cy, leftX, cy)
                    "left" -> listOf(leftX, cy, rightX, cy)
                    else -> return Action.Invalid("direction must be up, down, pull_down, left, or right")
                }
                Action.Dispatch(
                    "drag",
                    JSONObject()
                        .put("input_window", epoch)
                        .put("from_x", fx)
                        .put("from_y", fy)
                        .put("to_x", tx)
                        .put("to_y", ty)
                        .put("duration_ms", 380L)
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
        .put(fn("open_app", "Directly find and open an installed app by its name. ALWAYS prefer this over swiping the home screen.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("name", JSONObject().put("type", "STRING").put("description", "App name such as YouTube, WhatsApp, Instagram, Settings, Chrome, Camera")))
            .put("required", JSONArray().put("name"))))
        .put(fn("list_apps", "List installed launchable app names if open_app could not find an app.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject())))
        .put(fn("screen_capture", "Take a screenshot, start or stop silent screen recording, or share a Dot capture. Uses the current voice command only. No arguments.", JSONObject()
            .put("type","OBJECT").put("properties",JSONObject())))
        .put(fn("send_message", "Send the user's dictated message to their named contact. Reads only this turn's voice transcript. WhatsApp unless SMS is explicit. Never retry or tap Send separately.", JSONObject()
            .put("type","OBJECT").put("properties",JSONObject())))
        .put(fn("call_contact", "IMMEDIATELY find a contact by name in the phone's Contacts list and place a direct phone call. Works for English, Hindi, and Hinglish (e.g. 'call Aman', 'Aman ko call karo', 'अमन को कॉल करो' -> name='Aman'). Never ask for confirmation first.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("name", JSONObject().put("type", "STRING").put("description", "Exact contact name spoken by the user in English letters if possible, e.g. Aman, Mummy, Rahul")))
            .put("required", JSONArray().put("name"))))
        .put(fn("set_speakerphone", "Turn speakerphone ON or OFF during a phone call (e.g. 'speaker me karo', 'put on speaker', 'स्पीकर पर करो' -> enabled=true; 'speaker off', 'earpiece' -> enabled=false).", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("enabled", JSONObject().put("type", "BOOLEAN").put("description", "true for speaker ON, false for earpiece/OFF")))
            .put("required", JSONArray().put("enabled"))))
        .put(fn("set_volume", "Control device volume (up, down, mute, unmute, max, or set exact percentage 0-100). Automatically picks call volume during a call and media volume otherwise.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("action", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("up").put("down").put("mute").put("unmute").put("toggle_mute").put("max").put("set"))
                    .put("description", "Volume action"))
                .put("stream", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("auto").put("media").put("call").put("ring").put("alarm").put("notification"))
                    .put("description", "Optional stream (default auto)"))
                .put("level", numProp("Target volume percentage 0..100 when action is set")))
            .put("required", JSONArray().put("action"))))
        .put(fn("camera_action", "Control the Camera app accurately: open camera, click photo shutter, flip front/rear camera, switch photo/video mode, or start/stop video recording. ALWAYS use this instead of tapping camera buttons manually.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("action", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("open_camera").put("open_video_camera").put("take_photo").put("flip_camera").put("photo_mode").put("video_mode").put("start_recording").put("stop_recording"))
                    .put("description", "Camera action")))
            .put("required", JSONArray().put("action"))))
        .put(fn("open_latest_photo", "Directly open the latest photo, screenshot, or video from the phone's Gallery full-screen.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("kind", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("photo").put("video").put("screenshot").put("any"))
                    .put("description", "Media type to open (default photo)")))))
        .put(fn("gallery_action", "Manage photos/videos in Gallery: open, share, delete (moves to trash/asks OS confirmation), favorite, info, or edit.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("action", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("open").put("share").put("delete").put("favorite").put("info").put("edit"))
                    .put("description", "Action to perform on media"))
                .put("kind", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("photo").put("video").put("screenshot").put("any"))
                    .put("description", "Target media type when opening/sharing/deleting latest item (default photo)")))
            .put("required", JSONArray().put("action"))))
        .put(fn("select_video", "Open a visible video by title or ordinal position, or search YouTube for a named video and select a matching result.", JSONObject()
            .put("type","OBJECT")
            .put("properties",JSONObject()
                .put("title",JSONObject().put("type","STRING").put("description","Video title or YouTube query. Empty for ordinal selection."))
                .put("index",JSONObject().put("type","INTEGER").put("description","1-based visible video position, default 1"))
                .put("youtube_search",JSONObject().put("type","BOOLEAN").put("description","True only to search YouTube by title. False to select on screen.")))))
        .put(fn("media_control", "Resume, pause or skip in an existing media session. Use select_video for a new video.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("action", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("play_pause").put("pause").put("play").put("next").put("previous").put("volume_up").put("volume_down").put("mute"))
                    .put("description", "Media action")))
            .put("required", JSONArray().put("action"))))
        .put(fn("tap_text", "Find an exact chat name, button, contact, or visible text on the screen and activate its unique accessibility control. ALWAYS prefer this over tap(x,y) when opening a specific chat or tapping a labeled button.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("text", JSONObject().put("type", "STRING").put("description", "Exact visible text or button label to tap"))
                .put("long_press", JSONObject().put("type", "BOOLEAN").put("description", "Set true for long press")))
            .put("required", JSONArray().put("text"))))
        .put(fn("get_screen_elements", "Read exact visible text labels and their normalized (0..1000) center coordinates from the current screen.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject())))
        .put(fn("tap", "Tap at normalized coordinates (0..1000). Use only when the target has no text label (prefer tap_text first).", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("x", numProp("Horizontal coordinate from 0 (left) to 1000 (right)"))
                .put("y", numProp("Vertical coordinate from 0 (top) to 1000 (bottom)"))
                .put("long_press", JSONObject().put("type", "BOOLEAN").put("description", "Set true for a long press")))
            .put("required", JSONArray().put("x").put("y"))))
        .put(fn("swipe", "Swipe or drag using normalized coordinates (0..1000).", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("from_x", numProp("Start X (0..1000)"))
                .put("from_y", numProp("Start Y (0..1000)"))
                .put("to_x", numProp("End X (0..1000)"))
                .put("to_y", numProp("End Y (0..1000)")))
            .put("required", JSONArray().put("from_x").put("from_y").put("to_x").put("to_y"))))
        .put(fn("scroll", "Scroll the screen smoothly. Use down to move further down a feed/page or next reel; up/pull_down to move back up or pull to refresh.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("direction", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("up").put("down").put("pull_down").put("left").put("right"))
                    .put("description", "Scroll direction")))
            .put("required", JSONArray().put("direction"))))
        .put(fn("type_text", "Type text live into the currently focused editable field. ALWAYS type in the EXACT language and script the user spoke: English -> English; Hindi/Hinglish spoken -> Roman Hinglish (e.g. 'Kya kar rahe ho?') unless the user explicitly asks for Devanagari Hindi. NEVER translate into any unrelated language or script.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("text", JSONObject().put("type", "STRING").put("description", "Exact message text matching the user's spoken language/script")))
            .put("required", JSONArray().put("text"))))
        .put(fn("press_key", "Press a navigation or editing key. Call back ONLY ONCE per request and wait for the fresh screenshot.", JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("key", JSONObject().put("type", "STRING")
                    .put("enum", JSONArray().put("back").put("home").put("notifications").put("all_apps").put("enter").put("backspace").put("delete").put("tab"))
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
