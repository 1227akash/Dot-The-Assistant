package com.akash.dot

import android.Manifest
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.*
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.*
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.animation.DecelerateInterpolator
import android.widget.*
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.ComponentActivity
import com.akash.dot.art.*
import com.akash.dot.skydive.SkydiveForeground
import com.akash.dot.skydive.SkydiveWindows

class MainActivity : ComponentActivity() {
    private enum class Page { WELCOME, API_KEY, ACCESS, HOME, SETTINGS }
    private val gemini by lazy { GeminiConfig(applicationContext) }
    private val setup by lazy { getSharedPreferences("setup", MODE_PRIVATE) }
    private val live get() = SkydiveForeground.active != null
    private val connected get() = SkydiveWindows.instance != null
    private val controls by lazy { ComponentName(this, SkydiveWindows::class.java) }
    private val accessGuide = AccessGuide.current()
    private val controlsEnabled get() = connected || isServiceEnabled(contentResolver, controls)
    private val controlsWait = ControlsWait()
    private val main = Handler(Looper.getMainLooper())
    private val reconnectTimeout = Runnable { refresh() }
    private val back = OnBackInvokedCallback { goBack() }
    private lateinit var container: ScrollView
    private lateinit var pages: FrameLayout
    private val current get() = pages.getChildAt(pages.childCount - 1)
    private lateinit var page: Page
    private var unwrapped = false
    private enum class AccessStep { INTRO, GUIDE, RETRY }
    private var accessStep = AccessStep.INTRO
    private var keyError: String? = null
    private var widgetStart = false
    private var offerWidget = false
    private var pendingStart = false
    private var popup: PopupMenu? = null
    private var dialog: AlertDialog? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        container = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setOnApplyWindowInsetsListener { v, insets ->
                val safe = insets.getInsets(
                    WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.ime()
                )
                val pad = ((windowManager.currentWindowMetrics.bounds.width() - safe.left - safe.right - dp(520)) / 2)
                    .coerceAtLeast(0)
                v.setPadding(safe.left + pad, safe.top, safe.right + pad, safe.bottom)
                insets
            }
        }
        pages = FrameLayout(this)
        container.addView(pages, MATCH_PARENT, MATCH_PARENT)
        setContentView(container)
        applyThemeChrome()
        unwrapped = state?.getBoolean("unwrapped") == true
        accessStep = state?.getString("accessStep")?.let(AccessStep::valueOf) ?: AccessStep.INTRO
        pendingStart = state?.getBoolean("pendingStart") == true
        controlsWait.deadline = state?.getLong("controlsDeadline") ?: 0L
        widgetStart = state?.getBoolean("widgetStart") ?: isWidgetStart(intent)
        val saved = state?.getString("page")?.let { runCatching { Page.valueOf(it) }.getOrNull() }
        show(
            when {
                live -> Page.HOME
                saved != null -> saved
                !setup.getBoolean("welcomed", false) -> Page.WELCOME
                !gemini.hasKey -> Page.API_KEY
                !setup.getBoolean("finished", false) -> Page.ACCESS
                else -> Page.HOME
            }
        )
    }

    private fun applyThemeChrome() {
        val light = isLightTheme()
        val bg = themeBg()
        container.setBackgroundColor(bg)
        window.decorView.setBackgroundColor(bg)
        window.insetsController?.apply {
            val flag = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            setSystemBarsAppearance(if (light) flag else 0, flag)
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("page", page.name)
        out.putBoolean("unwrapped", (current as? WelcomeView)?.unwrapped ?: unwrapped)
        out.putString("accessStep", accessStep.name)
        out.putBoolean("widgetStart", widgetStart)
        out.putBoolean("pendingStart", pendingStart)
        out.putLong("controlsDeadline", controlsWait.deadline)
    }

    private fun show(next: Page, rebuild: Boolean = false) {
        if (::page.isInitialized && page == next && !rebuild) return
        offerWidget = false
        keyError = null
        page = next
        val intro = (current as? WelcomeView)?.takeIf {
            next == Page.API_KEY && it.width > 0 && ValueAnimator.areAnimatorsEnabled()
        }
        if (intro == null) pages.removeAllViews()
        val versionLabel = "DOT v${AppUpdater.currentVersionName(this)}"
        val screen = when (next) {
            Page.WELCOME -> WelcomeView(this, unwrapped) {
                unwrapped = true
                setup.edit().putBoolean("welcomed", true).apply()
                show(Page.API_KEY)
            }
            Page.API_KEY -> SetupView(this, false, ::goBack, ::saveApiKey) {}
            Page.ACCESS -> SetupView(this, true, ::goBack, ::enableAccess, ::skip)
            Page.HOME -> HomeView(this, versionLabel, {
                if (live) SkydiveForeground.active?.end() else startVoice()
            }, ::options)
            Page.SETTINGS -> SettingsView(
                this,
                versionLabel = versionLabel,
                initialVoiceOn = gemini.voiceOutputEnabled,
                initialCaptionsOn = gemini.captionsEnabled,
                initialCallingGranted = hasCallingPermissions(),
                initialGalleryGranted = hasGalleryPermissions(),
                initialColor = gemini.logoColor,
                initialTheme = gemini.themeMode,
                back = { show(Page.HOME) },
                onVoiceToggle = { enabled ->
                    gemini.voiceOutputEnabled = enabled
                    SkydiveForeground.active?.setVoiceOutputEnabled(enabled)
                },
                onCaptionsToggle = { enabled ->
                    gemini.captionsEnabled = enabled
                    SkydiveForeground.active?.setCaptionsEnabled(enabled)
                },
                onRequestCalling = { requestCallingPermissions() },
                onRequestGallery = { requestGalleryPermissions() },
                onColorPick = { color ->
                    gemini.logoColor = color
                    runCatching { GeminiConfig.applyLauncherIcon(this, color) }
                    Toast.makeText(this, R.string.logo_color_applied, Toast.LENGTH_SHORT).show()
                },
                onThemePick = { mode ->
                    gemini.themeMode = mode
                    applyThemeChrome()
                    show(Page.SETTINGS, rebuild = true)
                },
                onCheckUpdate = { AppUpdater.checkForUpdates(this, manual = true) },
                onChangeKey = { show(Page.API_KEY) },
                onRemoveKey = {
                    gemini.clearKey()
                    setup.edit().remove("finished").apply()
                    message = ""
                    show(Page.API_KEY)
                }
            )
        }
        pages.addView(screen, MATCH_PARENT, MATCH_PARENT)
        if (intro != null) {
            intro.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            screen.setBackgroundColor(Color.BLACK)
            screen.translationX = intro.width.toFloat()
            screen.animate().translationX(0f).setDuration(300).setInterpolator(DecelerateInterpolator())
                .withEndAction { pages.removeView(intro) }.start()
        }
        container.scrollTo(0, 0)
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        if (next == Page.API_KEY || next == Page.ACCESS || next == Page.SETTINGS)
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
        refresh()
    }

    private fun goBack() {
        when (page) {
            Page.SETTINGS -> show(Page.HOME)
            Page.API_KEY -> {
                if (gemini.hasKey && setup.getBoolean("finished", false)) show(Page.HOME)
                else { unwrapped = true; show(Page.WELCOME) }
            }
            Page.ACCESS -> {
                if (accessStep != AccessStep.INTRO && controlsEnabled) return finishSetup()
                when (accessStep) {
                    AccessStep.RETRY -> showAccessGuide()
                    AccessStep.GUIDE -> {
                        accessStep = AccessStep.INTRO
                        show(Page.ACCESS, rebuild = true)
                    }
                    AccessStep.INTRO -> if (pendingStart) skip() else show(Page.API_KEY)
                }
            }
            else -> Unit
        }
    }

    private fun saveApiKey() {
        val view = current as? SetupView ?: return
        val entered = view.enteredKey
        if (entered.isEmpty() && gemini.hasKey) {
            return if (setup.getBoolean("finished", false)) show(Page.HOME) else show(Page.ACCESS)
        }
        if (!GeminiConfig.isValidKey(entered)) {
            keyError = getString(R.string.api_key_invalid)
            return refresh()
        }
        gemini.saveKey(entered)
        keyError = null
        if (setup.getBoolean("finished", false)) show(Page.HOME) else show(Page.ACCESS)
    }

    private fun refresh() {
        if ((page == Page.ACCESS || page == Page.HOME) && !gemini.hasKey && !live) {
            pendingStart = false
            controlsWait.deadline = 0L
            return show(Page.API_KEY)
        }
        if (page == Page.ACCESS && (accessStep != AccessStep.INTRO || pendingStart) && controlsEnabled) {
            return finishSetup()
        }
        when (val view = current) {
            is SetupView -> if (page == Page.API_KEY) {
                val body = keyError ?: getText(R.string.api_key_help)
                view.show(
                    getString(R.string.api_key_title),
                    body,
                    getString(R.string.api_key_save),
                    showKeyInput = true
                )
            } else {
                val title = "I can use any app you ask me to"
                val controls = getString(R.string.controls_name)
                if (controlsEnabled) view.show(title, "You can turn off $controls in Accessibility at any time.", "Continue")
                else if (accessStep != AccessStep.INTRO)
                    view.showAccessHelp(accessStep == AccessStep.RETRY, ::openAppInfo, ::showAccessGuide, accessGuide)
                else view.show(title, getString(R.string.enable_controls, controls), "Enable app access", canSkip = true)
            }
            is HomeView -> {
                if (controlsWait.deadline != 0L && visible === this) {
                    main.removeCallbacks(reconnectTimeout)
                    when (controlsWait.advance(SystemClock.uptimeMillis(), connected, controlsEnabled)) {
                        ControlsWait.Result.ENABLE -> return show(Page.ACCESS)
                        ControlsWait.Result.WAIT -> main.postAtTime(reconnectTimeout, controlsWait.deadline)
                        ControlsWait.Result.READY -> requestVoicePermissions()
                        ControlsWait.Result.TIMEOUT -> {
                            pendingStart = false
                            message = getString(R.string.controls_timeout)
                        }
                        ControlsWait.Result.IDLE -> Unit
                    }
                }
                if (!widgetStart && !live && !pendingStart && message.isEmpty() && visible === this) {
                    offerWidget = offerWidget || StartWidget.takeOffer(this, setup)
                }
                val status = if (controlsWait.deadline != 0L) getString(R.string.controls_wait) else message
                view.show(live, pendingStart, status, if (offerWidget) ::addWidget else null)
            }
        }
    }

    private fun showAccessGuide() {
        accessStep = AccessStep.GUIDE
        refresh()
    }

    private fun openAppInfo() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            accessStep = AccessStep.RETRY
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Touch and hold DOT, then tap App info.", Toast.LENGTH_LONG).show()
        }
    }

    private fun enableAccess() {
        if (controlsEnabled) return finishSetup()
        try {
            startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .putExtra(":settings:fragment_args_key", controls.flattenToString())
            )
            accessStep = AccessStep.GUIDE
            val hint = if (accessGuide == AccessGuide.ANDROID) R.string.controls_hint else R.string.galaxy_hint
            Toast.makeText(this, getString(hint, getString(R.string.controls_name)), Toast.LENGTH_LONG).show()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Open Accessibility in Android Settings.", Toast.LENGTH_LONG).show()
        }
    }

    private fun skip() {
        pendingStart = false
        finishSetup()
    }

    private fun finishSetup() {
        accessStep = AccessStep.INTRO
        setup.edit().putBoolean("finished", true).apply()
        val resumeStart = pendingStart
        pendingStart = false
        show(Page.HOME)
        if (resumeStart) startVoice()
    }

    private fun addWidget() {
        offerWidget = false
        refresh()
        if (!StartWidget.requestPin(this, setup)) {
            dialog = AlertDialog.Builder(this).setTitle(R.string.add_widget).setMessage(R.string.manual_widget)
                .setPositiveButton(android.R.string.ok, null).show()
        }
    }

    private fun addTile() {
        val manager = getSystemService(StatusBarManager::class.java)
        if (manager == null) {
            Toast.makeText(this, R.string.manual_tile, Toast.LENGTH_LONG).show()
            return
        }
        manager.requestAddTileService(
            ComponentName(this, StartTile::class.java),
            getString(R.string.app_name),
            Icon.createWithResource(this, R.drawable.notification_cursor),
            mainExecutor
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                    Toast.makeText(this, R.string.tile_already_added, Toast.LENGTH_SHORT).show()
                else -> Toast.makeText(this, R.string.manual_tile, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun options(anchor: View) {
        if (pendingStart || popup != null) return
        val options = PopupMenu(this, anchor, Gravity.END, 0, R.style.InstantPopupMenu)
        val session = SkydiveForeground.active
        if (session != null) {
            val current = session.muted ?: return
            options.menu.add(if (current) R.string.unmute_microphone else R.string.mute_microphone)
                .setOnMenuItemClickListener {
                    session.setMicrophoneMuted(!current)
                    true
                }
            val voiceOn = session.voiceOutputEnabled
            options.menu.add(if (voiceOn) "Mute assistant voice" else "Unmute assistant voice")
                .setOnMenuItemClickListener {
                    session.setVoiceOutputEnabled(!voiceOn)
                    true
                }
            if (!voiceOn) {
                val captionsOn = session.captionsEnabled
                options.menu.add(if (captionsOn) "Hide captions" else "Show captions")
                    .setOnMenuItemClickListener {
                        session.setCaptionsEnabled(!captionsOn)
                        true
                    }
            }
            options.setOnDismissListener { popup = null }
            popup = options
            return options.show()
        }
        options.menu.add("Dot Studio").setOnMenuItemClickListener { startActivity(Intent(this, StudioActivity::class.java)); true }
        options.menu.add(R.string.settings).setOnMenuItemClickListener { show(Page.SETTINGS); true }
        options.menu.add(R.string.add_widget).setOnMenuItemClickListener { addWidget(); true }
        options.menu.add(R.string.add_tile).setOnMenuItemClickListener { addTile(); true }
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            options.menu.add(R.string.replay_setup).setOnMenuItemClickListener {
                unwrapped = false
                show(Page.WELCOME)
                true
            }
        }
        options.setOnDismissListener { popup = null }
        popup = options
        options.show()
    }

    private fun startVoice() {
        stopService(Intent(this,WakeService::class.java))
        if (gate.locked) return
        if (studio.getBoolean("private",false)) { Toast.makeText(this,"Turn off private mode in Studio",Toast.LENGTH_SHORT).show(); return }
        if (page != Page.HOME || live || pendingStart) return
        offerWidget = false
        message = ""
        if (!gemini.hasKey) return show(Page.API_KEY)
        pendingStart = true
        controlsWait.begin(SystemClock.uptimeMillis())
        refresh()
    }

    private fun hasCallingPermissions(): Boolean =
        checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    private fun hasGalleryPermissions(): Boolean =
        checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED

    private fun requestGalleryPermissions() {
        requestPermissions(
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO),
            GALLERY
        )
    }

    private fun requestCallingPermissions() {
        requestPermissions(
            arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE),
            CALLING
        )
    }

    private fun requestVoicePermissions() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MICROPHONE)
        else share()
    }

    private fun share() {
        val manager = getSystemService(MediaProjectionManager::class.java)!!
        val prompt = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        startActivityForResult(prompt, SCREEN)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, grants: IntArray) {
        super.onRequestPermissionsResult(code, names, grants)
        if (code == CALLING || code == GALLERY) {
            if (page == Page.SETTINGS) show(Page.SETTINGS, rebuild = true)
            return
        }
        if (code != MICROPHONE || !pendingStart) return
        if (grants.firstOrNull() == PackageManager.PERMISSION_GRANTED) share()
        else {
            pendingStart = false
            message = "Allow microphone access to start a voice session."
            refresh()
        }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code != SCREEN || !pendingStart) return
        pendingStart = false
        if (result == RESULT_OK && data != null && gemini.hasKey && !live) {
            if (!connected) message = getString(R.string.controls_timeout)
            else try { startForegroundService(
                Intent(this, SkydiveForeground::class.java)
                    .putExtra("projection", data)
                    .putExtra("task", "")
            ) } catch (_: RuntimeException) { message = "Could not start sharing. Open Dot and try again." }
        }
        refresh()
    }

    private fun isWidgetStart(source: Intent) = source.component?.className == "$packageName.WidgetStart" &&
        source.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        widgetStart = isWidgetStart(intent)
    }

    private val gate = AppGate(this)
    override fun onStart() {
        super.onStart()
        gate.enter { if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) unlocked() }
    }
    override fun onStop() {
        gate.leave()
        super.onStop()
    }
    override fun onResume() {
        super.onResume()
        if (!gate.locked) unlocked()
    }
    private fun unlocked() {
        visible = this
        refresh()
        if (widgetStart) {
            widgetStart = false
            if (page == Page.HOME && !live && !pendingStart) {
                dialog?.dismiss()
                startVoice()
            }
        } else if (!live && !pendingStart && (page == Page.HOME || page == Page.SETTINGS)) {
            AppUpdater.checkForUpdates(this, manual = false)
        }
    }

    override fun onPause() {
        main.removeCallbacks(reconnectTimeout)
        popup?.dismiss()
        offerWidget = false
        if (visible === this) visible = null
        super.onPause()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }

    companion object {
        internal fun isServiceEnabled(resolver: ContentResolver, service: ComponentName): Boolean {
            val enabled = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            return enabled?.split(':')?.any { ComponentName.unflattenFromString(it) == service } == true
        }

        private const val MICROPHONE = 1
        private const val SCREEN = 2
        private const val CALLING = 3
        private const val GALLERY = 4
        private var visible: MainActivity? = null
        private var message = ""

        fun update(text: String? = null) {
            if (text != null) message = text
            visible?.refresh()
        }
    }
}
