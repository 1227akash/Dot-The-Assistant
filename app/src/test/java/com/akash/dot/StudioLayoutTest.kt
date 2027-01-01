package com.akash.dot

import android.widget.*
import android.view.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], qualifiers="w320dp-h568dp-mdpi")
class StudioLayoutTest {
    @Test fun setupHasOfflineEntryAndHomeBuilds() {
        val controller = Robolectric.buildActivity(StudioActivity::class.java).setup()
        val host = controller.get()
        val setup = com.akash.dot.art.SetupView(host,false,{},{},{})
        val button = (0 until setup.childCount).map { setup.getChildAt(it) }.filterIsInstance<Button>().single { it.text.contains("Dot Studio") }
        button.performClick()
        assertEquals(StudioActivity::class.java.name,org.robolectric.Shadows.shadowOf(host as android.app.Activity).nextStartedActivity.component?.className)
        assertTrue(com.akash.dot.art.HomeView(host,"2.5.0",{},{ }).childCount > 0)
        controller.pause().stop().destroy()
    }
    @Test fun dailyLimitAndPrivateMode() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.studio.edit().putInt("limit",1).apply()
        val meter = Usage(app)
        assertTrue(meter.begin("test"))
        meter.finish()
        assertFalse(Usage(app).begin("blocked"))
        app.studio.edit().putInt("limit",0).putBoolean("private",true).apply()
        assertFalse(Usage(app).begin("blocked"))
        assertFalse(app.studio.getString("history","")!!.contains("blocked"))
    }
    @Test fun onlyFinalForegroundSpeechRunsWithoutTap() {
        val controller = Robolectric.buildActivity(StudioActivity::class.java).setup().windowFocusChanged(true)
        val host = controller.get()
        val root = host.findViewById<ViewGroup>(android.R.id.content)
        fun children(): List<View> {
            val panel = (root.getChildAt(0) as ScrollView).getChildAt(0) as LinearLayout
            return (0 until panel.childCount).map { panel.getChildAt(it) }
        }
        children().filterIsInstance<Button>().single { it.text.startsWith("Quick Commands") }.performClick()
        fun displayed(value: String) = children().filterIsInstance<TextView>().any { it.text.toString() == value }
        host.beginListening(children().filterIsInstance<DotOrb>().single())
        // Newly installed TinyASR has no recognition confidence score.
        // Require review until the user explicitly enables immediate execution.
        host.heard("7 × 8", true)
        assertFalse(displayed("56"))
        assertEquals("7 × 8", children().filterIsInstance<EditText>().first().text.toString())
        host.studio.edit().putBoolean("instantVoice", true).apply()
        host.beginListening(children().filterIsInstance<DotOrb>().single())
        host.previewVoice("24 × 8")
        assertFalse(displayed("192"))
        host.heard("24 × 8",true)
        assertTrue(displayed("192"))
        host.heard("12 × 8")
        assertFalse(displayed("96"))
        controller.pause().stop().destroy()
    }
    @Test fun offlineCommandFromUi() {
        val controller = Robolectric.buildActivity(StudioActivity::class.java).setup()
        val root = controller.get().findViewById<ViewGroup>(android.R.id.content)
        fun children(): List<View> {
            val panel = (root.getChildAt(0) as ScrollView).getChildAt(0) as LinearLayout
            return (0 until panel.childCount).map { panel.getChildAt(it) }
        }
        fun click(name: String) = children().filterIsInstance<Button>().single { it.text.toString().startsWith(name) }.performClick()
        click("Quick Commands")
        children().filterIsInstance<EditText>().first().setText("24 × 8")
        click("Run command")
        assertTrue(children().filterIsInstance<TextView>().any { it.text.toString() == "192" })
        controller.pause().stop().destroy()
    }
    @Test fun planWaitsForReviewAndCanPauseAndResume() {
        val controller = Robolectric.buildActivity(StudioActivity::class.java).setup()
        val runner = PlanRunner(controller.get(), listOf("7 × 6", "4 + 5"))
        runner.show()
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        val button = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        val clock = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        fun message() = dialog.findViewById<TextView>(android.R.id.message).text.toString()
        assertFalse(message().contains("42"))
        button.performClick()
        clock.idle()
        assertTrue(message().contains("42"))
        button.performClick()
        clock.idleFor(2, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals("Resume", button.text.toString())
        button.performClick()
        clock.idle()
        assertEquals("Done", button.text.toString())
        assertTrue(message().contains("9"))
        runner.close()
        controller.pause().stop().destroy()
    }

    @Test fun dailyScheduleCanBeCancelledAndPrivateSkipsDelivery() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val whenToRun = java.time.LocalTime.of(7,30)
        app.studio.edit().putBoolean("private",true).apply()
        DailyRoutine.schedule(app,"Study",whenToRun)
        assertEquals("07:30",app.studio.getString("daily_Study",null))
        val due = System.currentTimeMillis() - 10000
        app.studio.edit().putLong("expected_Study",due).apply()
        DailyRoutine().onReceive(app,android.content.Intent("com.akash.dot.DAILY").putExtra("routine","Study").putExtra("expected",due))
        assertTrue(app.studio.getLong("expected_Study",0) > due)
        assertTrue(app.getSystemService(android.app.NotificationManager::class.java)!!.activeNotifications.isEmpty())
        DailyRoutine.schedule(app,"Study",null)
        assertFalse(app.studio.contains("daily_Study"))
    }

    @Test fun developerModeRespectsPrivateMode() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.studio.edit().putBoolean("private",true).apply()
        assertTrue(kotlinx.coroutines.runBlocking { Developer.check(app,"commits","1227akash/Dot-The-Assistant") }.startsWith("Private mode"))
        assertTrue(app.briefing().isNotBlank())
    }
    @Test fun failedStepStaysOnRetryAndDoesNotRunNextAction() {
        val controller = Robolectric.buildActivity(StudioActivity::class.java).setup()
        val runner = PlanRunner(controller.get(),listOf("unknown action","72 + 5"))
        runner.show()
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        val button = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        val clock = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        repeat(2) {
            button.performClick()
            clock.idleFor(1,java.util.concurrent.TimeUnit.SECONDS)
            assertEquals("Retry",button.text.toString())
            assertFalse(dialog.findViewById<TextView>(android.R.id.message).text.contains("77"))
        }
        runner.close()
        controller.pause().stop().destroy()
    }

    @Test fun localPlanRunsWithinShortGap() {
        val controller = Robolectric.buildActivity(StudioActivity::class.java).setup()
        val runner = PlanRunner(controller.get(),listOf("3 + 2","24 × 8","7 + 8"))
        runner.show()
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        val button = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        button.performClick()
        val clock = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        clock.idleFor(350,java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("Done",button.text.toString())
        assertTrue(dialog.findViewById<TextView>(android.R.id.message).text.contains("192"))
        runner.close()
        controller.pause().stop().destroy()
    }

    @Test fun everyPanelFitsSmallPhone() = checkWidth(320)
    @Test fun widePhone() = checkWidth(640)
    private fun checkWidth(width: Int) {
        val controller = Robolectric.buildActivity(StudioActivity::class.java).setup()
        val activity = controller.get()
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        fun panel() = (root.getChildAt(0) as ScrollView).getChildAt(0) as LinearLayout
        fun buttons() = panel().run { (0 until childCount).map { getChildAt(it) }.filterIsInstance<Button>() }
        val titles = buttons().map { it.text.toString() }
        assertEquals(7, titles.size)
        assertFalse(titles.any { it.contains("Messages", true) })
        titles.forEach { title ->
            buttons().first { it.text.toString() == title }.performClick()
            val container = panel()
            assertTrue("$title did not open",buttons().first().text.toString() == "‹  Dot Studio")
            if (title.startsWith("AI & Vision")) {
                assertFalse("Task/Ask must be removed from AI & Vision",
                    buttons().any { it.text.toString().startsWith("Task ·") })
            }
            container.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
            container.layout(0,0,width,container.measuredHeight)
            var end = 0
            for(i in 0 until container.childCount) {
                val child = container.getChildAt(i)
                if (child.visibility == View.GONE) continue
                assertTrue("$title child $i",child.left >= 0 && child.right<=width && child.top>=end)
                end = child.bottom
            }
            buttons().first().performClick()
        }
        controller.pause().stop().destroy()
    }
}
