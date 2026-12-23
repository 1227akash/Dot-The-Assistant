package com.akash.dot

import com.akash.dot.skydive.GeminiToolMapper
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GeminiToolMapperTest {
    @Test
    fun captureSizeKeepsShortEdge540() {
        val portrait = GeminiToolMapper.captureSize(1080, 2400)
        assertEquals(540, portrait.first)
        assertTrue(portrait.second % 2 == 0)
        val landscape = GeminiToolMapper.captureSize(2400, 1080)
        assertEquals(540, landscape.second)
        assertTrue(landscape.first % 2 == 0)
    }

    @Test
    fun scaleCoordClampsToFrameBounds() {
        assertEquals(0, GeminiToolMapper.scaleCoord(-50, 540))
        assertEquals(539, GeminiToolMapper.scaleCoord(1500, 540))
        assertEquals(270, GeminiToolMapper.scaleCoord(500, 540))
    }

    @Test
    fun mapsTapAndLongPress() {
        val tap = GeminiToolMapper.map("tap", JSONObject().put("x", 500).put("y", 500), 7L, 540, 1200)
        assertTrue(tap is GeminiToolMapper.Action.Dispatch)
        tap as GeminiToolMapper.Action.Dispatch
        assertEquals("click", tap.method)
        assertEquals("left", tap.params.getString("mouse_button"))
        assertEquals(7L, tap.params.getLong("input_window"))

        val lp = GeminiToolMapper.map(
            "tap",
            JSONObject().put("x", 100).put("y", 200).put("long_press", true),
            7L, 540, 1200
        ) as GeminiToolMapper.Action.Dispatch
        assertEquals("right", lp.params.getString("mouse_button"))
    }

    @Test
    fun mapsScrollDirections() {
        val down = GeminiToolMapper.map("scroll", JSONObject().put("direction", "down"), 1L, 540, 1000)
            as GeminiToolMapper.Action.Dispatch
        assertEquals("drag", down.method)
        assertTrue(down.params.getInt("from_y") > down.params.getInt("to_y"))

        val bad = GeminiToolMapper.map("scroll", JSONObject().put("direction", "sideways"), 1L, 540, 1000)
        assertTrue(bad is GeminiToolMapper.Action.Invalid)
    }

    @Test
    fun mapsHomeBackAndEndSession() {
        assertEquals(
            GeminiToolMapper.Action.GoHome,
            GeminiToolMapper.map("press_key", JSONObject().put("key", "home"), 1L, 540, 1000)
        )
        assertEquals(
            GeminiToolMapper.Action.EndSession,
            GeminiToolMapper.map("end_session", JSONObject(), 1L, 540, 1000)
        )
    }

    @Test
    fun rejectsEmptyTextAndMissingFrame() {
        assertTrue(GeminiToolMapper.map("type_text", JSONObject().put("text", ""), 1L, 540, 1000) is GeminiToolMapper.Action.Invalid)
        assertTrue(GeminiToolMapper.map("tap", JSONObject().put("x", 10).put("y", 10), 1L, 0, 0) is GeminiToolMapper.Action.Invalid)
    }

    @Test
    fun validatesApiKeyFormat() {
        assertFalse(GeminiConfig.isValidKey(""))
        assertFalse(GeminiConfig.isValidKey("too-short"))
        assertFalse(GeminiConfig.isValidKey("AIzaSy with spaces inside key value"))
        assertTrue(GeminiConfig.isValidKey("AIzaSyDummyKeyForUnitTest1234567890"))
    }

    @Test
    fun functionDeclarationsHaveValidNames() {
        val fns = GeminiToolMapper.functionDeclarations()
        assertTrue(fns.length() >= 8)
        for (i in 0 until fns.length()) {
            val fn = fns.getJSONObject(i)
            assertTrue(fn.getString("name").isNotBlank())
            assertTrue(fn.getJSONObject("parameters").getString("type") == "OBJECT")
        }
    }

    @Test
    fun logoColorDefaultsAndResolvesAllAliases() {
        assertEquals(GeminiConfig.LogoColor.BLUE, GeminiConfig.LogoColor.fromId("unknown"))
        assertEquals(GeminiConfig.LogoColor.EMERALD, GeminiConfig.LogoColor.fromId("emerald"))
        assertEquals(6, GeminiConfig.LogoColor.entries.size)
        assertEquals(6, GeminiConfig.LogoColor.entries.map { it.aliasClass }.toSet().size)
    }

    @Test
    fun matchesInstalledAppsByFuzzyName() {
        val apps = listOf(
            GeminiToolMapper.InstalledApp("WhatsApp", "com.whatsapp"),
            GeminiToolMapper.InstalledApp("YouTube", "com.google.android.youtube"),
            GeminiToolMapper.InstalledApp("Instagram", "com.instagram.android"),
            GeminiToolMapper.InstalledApp("Google Maps", "com.google.android.apps.maps"),
            GeminiToolMapper.InstalledApp("Chrome", "com.android.chrome")
        )
        assertEquals("com.whatsapp", GeminiToolMapper.matchApp("whats app", apps)?.packageName)
        assertEquals("com.google.android.youtube", GeminiToolMapper.matchApp("youtube", apps)?.packageName)
        assertEquals("com.instagram.android", GeminiToolMapper.matchApp("insta", apps)?.packageName)
        assertEquals("com.google.android.apps.maps", GeminiToolMapper.matchApp("maps", apps)?.packageName)
        assertNull(GeminiToolMapper.matchApp("nonexistent_app_xyz", apps))
    }

    @Test
    fun openAppAndListAppsWorkWithoutFrame() {
        assertEquals(
            GeminiToolMapper.Action.ListApps,
            GeminiToolMapper.map("list_apps", JSONObject(), 0L, 0, 0)
        )
        assertEquals(
            GeminiToolMapper.Action.OpenApp("YouTube"),
            GeminiToolMapper.map("open_app", JSONObject().put("name", "YouTube"), 0L, 0, 0)
        )
        assertTrue(
            GeminiToolMapper.map("open_app", JSONObject().put("name", "   "), 0L, 0, 0) is GeminiToolMapper.Action.Invalid
        )
    }

    @Test
    fun matchesContactsByExactFirstWordAndPartial() {
        val contacts = listOf(
            GeminiToolMapper.ContactEntry("Rahul Sharma", "+919876543210"),
            GeminiToolMapper.ContactEntry("Mummy", "+919811111111"),
            GeminiToolMapper.ContactEntry("Akash Office", "+919822222222")
        )
        assertEquals("+919811111111", GeminiToolMapper.matchContact("mummy", contacts)?.phone)
        assertEquals("+919876543210", GeminiToolMapper.matchContact("rahul", contacts)?.phone)
        assertEquals("+919822222222", GeminiToolMapper.matchContact("office", contacts)?.phone)
        assertEquals("+919876543210", GeminiToolMapper.matchContact("rahul ko call karo", contacts)?.phone)
        assertEquals("+919876543210", GeminiToolMapper.matchContact("rahul bhai", contacts)?.phone)
        assertNull(GeminiToolMapper.matchContact("unknownperson", contacts))
    }

    @Test
    fun mapsSpeakerphoneAndSetVolumeTools() {
        assertEquals(
            GeminiToolMapper.Action.SetSpeakerphone(true),
            GeminiToolMapper.map("set_speakerphone", JSONObject().put("enabled", true), 0L, 0, 0)
        )
        assertEquals(
            GeminiToolMapper.Action.SetSpeakerphone(false),
            GeminiToolMapper.map("set_speakerphone", JSONObject().put("enabled", false), 0L, 0, 0)
        )
        assertTrue(
            GeminiToolMapper.map("set_speakerphone", JSONObject(), 0L, 0, 0) is GeminiToolMapper.Action.Invalid
        )
        val vol = GeminiToolMapper.map(
            "set_volume",
            JSONObject().put("action", "set").put("stream", "call").put("level", 80),
            0L, 0, 0
        ) as GeminiToolMapper.Action.SetVolume
        assertEquals("set", vol.action)
        assertEquals("call", vol.stream)
        assertEquals(80, vol.level)
        assertTrue(
            GeminiToolMapper.map("set_volume", JSONObject().put("action", "set"), 0L, 0, 0)
                is GeminiToolMapper.Action.Invalid
        )
    }

    @Test
    fun mapsMediaControlTapTextAndPullDownScroll() {
        assertEquals(
            GeminiToolMapper.Action.MediaControl("pause"),
            GeminiToolMapper.map("media_control", JSONObject().put("action", "pause"), 0L, 0, 0)
        )
        assertTrue(
            GeminiToolMapper.map("media_control", JSONObject().put("action", "explode"), 0L, 0, 0) is GeminiToolMapper.Action.Invalid
        )
        val tapText = GeminiToolMapper.map("tap_text", JSONObject().put("text", "Rahul"), 0L, 0, 0)
            as GeminiToolMapper.Action.TapText
        assertEquals("Rahul", tapText.query)

        val pullDown = GeminiToolMapper.map("scroll", JSONObject().put("direction", "pull_down"), 1L, 540, 1000)
            as GeminiToolMapper.Action.Dispatch
        assertTrue(pullDown.params.getInt("from_y") < pullDown.params.getInt("to_y"))
        assertEquals(380L, pullDown.params.getLong("duration_ms"))

        assertEquals(
            GeminiToolMapper.Action.OpenNotifications,
            GeminiToolMapper.map("press_key", JSONObject().put("key", "notifications"), 0L, 0, 0)
        )
    }

    @Test
    fun mapsCameraActionsAndOpenLatestPhoto() {
        assertEquals(
            GeminiToolMapper.Action.CameraAction("take_photo"),
            GeminiToolMapper.map("camera_action", JSONObject().put("action", "take_photo"), 0L, 0, 0)
        )
        assertEquals(
            GeminiToolMapper.Action.CameraAction("flip_camera"),
            GeminiToolMapper.map("camera_action", JSONObject().put("action", "flip_camera"), 0L, 0, 0)
        )
        assertTrue(
            GeminiToolMapper.map("camera_action", JSONObject().put("action", "invalid_cam"), 0L, 0, 0) is GeminiToolMapper.Action.Invalid
        )
        assertEquals(
            GeminiToolMapper.Action.OpenLatestMedia("photo"),
            GeminiToolMapper.map("open_latest_photo", JSONObject(), 0L, 0, 0)
        )
        assertEquals(
            GeminiToolMapper.Action.OpenLatestMedia("screenshot"),
            GeminiToolMapper.map("open_latest_photo", JSONObject().put("kind", "screenshot"), 0L, 0, 0)
        )
    }

    @Test
    fun mapsGalleryActionsAndUpdaterSemver() {
        val del = GeminiToolMapper.map(
            "gallery_action",
            JSONObject().put("action", "delete").put("kind", "photo"),
            0L, 0, 0
        ) as GeminiToolMapper.Action.GalleryAction
        assertEquals("delete", del.action)
        assertEquals("photo", del.kind)

        assertTrue(
            GeminiToolMapper.map("gallery_action", JSONObject().put("action", "burn"), 0L, 0, 0)
                is GeminiToolMapper.Action.Invalid
        )

        assertTrue(AppUpdater.isNewerVersion("v1.4.0", "1.3.0"))
        assertTrue(AppUpdater.isNewerVersion("v2.0.0", "1.9.9"))
        assertFalse(AppUpdater.isNewerVersion("v1.3.0", "1.3.0"))
        assertFalse(AppUpdater.isNewerVersion("v1.2.1", "1.3.0"))

        assertEquals(GeminiConfig.ThemeMode.DARK, GeminiConfig.ThemeMode.fromId("unknown"))
        assertEquals(GeminiConfig.ThemeMode.LIGHT, GeminiConfig.ThemeMode.fromId("light"))
        assertEquals(GeminiConfig.ThemeMode.SYSTEM, GeminiConfig.ThemeMode.fromId("system"))
    }

    @Test
    fun routesSystemAppsAndBlocksDeveloperOptions() {
        assertEquals("settings", GeminiToolMapper.systemAppRoute("settings"))
        assertEquals("settings", GeminiToolMapper.systemAppRoute("mobile settings"))
        assertEquals("browser", GeminiToolMapper.systemAppRoute("browser"))
        assertEquals("wifi", GeminiToolMapper.systemAppRoute("Wi-Fi settings"))
        assertEquals("bluetooth", GeminiToolMapper.systemAppRoute("bluetooth"))
        assertEquals("protected_developer", GeminiToolMapper.systemAppRoute("developer options"))
        assertTrue(GeminiToolMapper.isProtectedSetting("Developer options"))
        assertTrue(GeminiToolMapper.isProtectedSetting("USB debugging"))
        assertFalse(GeminiToolMapper.isProtectedSetting("Display & brightness"))

        val apps = listOf(
            GeminiToolMapper.InstalledApp("Amazon Shopping", "in.amazon.mShop.android.shopping"),
            GeminiToolMapper.InstalledApp("Flipkart", "com.flipkart.android"),
            GeminiToolMapper.InstalledApp("Chrome", "com.android.chrome")
        )
        assertNull(GeminiToolMapper.matchApp("settings", apps))
        assertEquals("com.android.chrome", GeminiToolMapper.matchApp("chrome", apps)?.packageName)
        assertEquals("in.amazon.mShop.android.shopping", GeminiToolMapper.matchApp("amazon", apps)?.packageName)
    }

    @Test
    fun extractsShortReleaseHighlightsForUpdatePopup() {
        val body = """
            ## DOT v1.5.0
            ### What's Fixed
            - **Light mode border:** Fixed black square around Start circle.
            - **Live typing:** Types messages word-by-word in the exact language spoken.
            - **Size:** 0.90 MB
            - **SHA-256:** `abcdef`
            - **Tests:** 46/46 passed
        """.trimIndent()
        val items = AppUpdater.shortHighlights(body)
        assertEquals(2, items.size)
        assertTrue(items[0].contains("Light mode border"))
        assertTrue(items[1].contains("Live typing"))
    }
}
