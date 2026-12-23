// Adapted for Skydroid from nOS setup. Copyright 2026 Fun Limited Liability Company.
// SPDX-License-Identifier: Apache-2.0
package com.akash.dot.art

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.text.LineBreaker
import android.media.AudioManager
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.text.style.CharacterStyle
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.accessibility.AccessibilityNodeInfo
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.OvershootInterpolator
import android.widget.*
import androidx.core.net.toUri
import com.akash.dot.AccessGuide
import com.akash.dot.GeminiConfig
import com.akash.dot.R
import kotlin.math.roundToInt

internal fun Context.dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

internal fun Context.isLightTheme(): Boolean = when (GeminiConfig(this).themeMode) {
    GeminiConfig.ThemeMode.LIGHT -> true
    GeminiConfig.ThemeMode.DARK -> false
    GeminiConfig.ThemeMode.SYSTEM ->
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_NO
}

internal fun Context.themeBg(): Int = if (isLightTheme()) 0xfff5f5f7.toInt() else Color.BLACK
internal fun Context.themeCard(): Int = if (isLightTheme()) Color.WHITE else 0xff141416.toInt()
internal fun Context.themeStroke(): Int = if (isLightTheme()) 0x1a000000 else 0x1fffffff
internal fun Context.themeInk(): Int = if (isLightTheme()) 0xff111113.toInt() else 0xffe6e6e6.toInt()
internal fun Context.themeMuted(): Int = if (isLightTheme()) 0xff5e5e66.toInt() else 0xffa1a1a6.toInt()
internal fun Context.themePrimaryBtnBg(): Int = if (isLightTheme()) 0xff111113.toInt() else Color.WHITE
internal fun Context.themePrimaryBtnText(): Int = if (isLightTheme()) Color.WHITE else Color.BLACK
internal fun Context.themeSecondaryBtnBg(): Int = if (isLightTheme()) 0xffe5e5ea.toInt() else 0xff262626.toInt()

private val ink = 0xffe6e6e6.toInt()
private val muted = 0xffa1a1a6.toInt()

// MainActivity already accounts for the system bars and display cutout.
private fun View.setPagePadding(top: Int = 0) {
    val side = context.dp(30)
    setPadding(side, top, side, context.dp(24))
}

private fun Context.label(words: CharSequence, size: Int = 15, color: Int = muted, weight: Int = 500) =
    TextView(this).apply {
        text = words
        textSize = size.toFloat()
        gravity = Gravity.CENTER
        includeFontPadding = false
        setTextColor(color)
        setLineSpacing(dp(2).toFloat(), 1f)
        typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        breakStrategy = LineBreaker.BREAK_STRATEGY_BALANCED
    }

private fun Context.title(words: CharSequence) = label(words, 24, ink).apply {
    letterSpacing = -.008f
    isAccessibilityHeading = true
    minimumHeight = lineHeight
}

private fun Context.pill(words: String, primary: Boolean = true, tap: () -> Unit) =
    object : androidx.appcompat.widget.AppCompatButton(
            android.view.ContextThemeWrapper(this, androidx.appcompat.R.style.Theme_AppCompat)
        ) {
        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            val scale = if (pressed) .97f else 1f
            animate().scaleX(scale).scaleY(scale).alpha(if (pressed) .85f else 1f)
                .setInterpolator(if (pressed) null else OvershootInterpolator())
                .setDuration(if (pressed) 80 else 200).start()
        }
    }.apply {
        text = words
        isAllCaps = false
        textSize = 17f
        letterSpacing = 0f
        includeFontPadding = false
        gravity = Gravity.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, 600, false)
        minimumHeight = dp(60)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        filterTouchesWhenObscured = true
        stateListAnimator = null
        setTextColor(if (primary) themePrimaryBtnText() else themeInk())
        background = GradientDrawable().apply {
            cornerRadius = dp(100).toFloat()
            setColor(if (primary) themePrimaryBtnBg() else themeSecondaryBtnBg())
        }
        setOnClickListener { tap() }
    }

private fun Context.supportsArt() =
    getSystemService(ActivityManager::class.java)!!.deviceConfigurationInfo.reqGlEsVersion >= 0x30000

private fun Context.still() = ImageView(this).apply {
    setImageResource(R.drawable.cursor)
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

/** Keep the pouch, floor and landing point fixed while Joy's introduction fades in. */
internal class WelcomeView(context: Context, opened: Boolean, private val next: () -> Unit) :
    LinearLayout(context), SkyView.Listener {
    private fun introLine(text: CharSequence) = context.title(text).apply {
        visibility = INVISIBLE
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    // The nOS “Take me home.” highlight breathes from the tear dot's blue toward white.
    private val glow = object : CharacterStyle() {
        var light = 1f

        override fun updateDrawState(paint: TextPaint) {
            val blue = SetupTokens.COLOR_TEAR_DOT
            fun tint(channel: Int) = (channel + (255 - channel) * .38f * light).toInt()
            paint.color = Color.rgb(tint(Color.red(blue)), tint(Color.green(blue)), tint(Color.blue(blue)))
            val shadow = Color.argb((145 * light).toInt(), Color.red(blue), Color.green(blue), Color.blue(blue))
            paint.setShadowLayer(.16f * paint.textSize, 0f, 0f, shadow)
        }
    }
    private val greeting = introLine(context.getString(R.string.greeting))
    private val description = introLine(SpannableStringBuilder()
        .append("You can ask me to do anything on your phone and I can do it ")
        .append("really, really fast.", glow, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE))
    private val pulse = ValueAnimator.ofFloat(1f, 0f).apply {
        duration = 1600L
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener {
            glow.light = it.animatedValue as Float
            description.invalidate()
        }
    }
    private val copy = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(context.dp(20), 0, context.dp(20), 0)
        addView(greeting, MATCH_PARENT, WRAP_CONTENT)
        addView(description, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(24) })
    }
    private val words = ScrollView(context).apply {
        visibility = INVISIBLE
        addView(copy)
    }
    private val hint = context.label("Drag the blue dot to open the package").apply {
        minimumHeight = context.dp(48)
        gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
    }
    private val action = context.pill("Next", tap = next).apply { visibility = INVISIBLE }
    private val still = context.still()
    private var art: SkyView? = null
    private var ready = false
    var unwrapped = opened
        private set

    private val stage = object : FrameLayout(context) {
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            val gap = minOf(height / 10, context.dp(37))
            val y = maxOf(height / 4 + gap, minOf((this@WelcomeView.height - greeting.lineHeight) / 2,
                height - copy.height - gap))
            words.layout(0, y, width, minOf(height - context.dp(10), y + copy.height))
            val size = minOf(context.dp(179), width / 2, y - gap)
            val bottom = y - gap
            art?.position(bottom - size * .5f, size.toFloat())
            val x = (width - size) / 2
            still.layout(x, bottom - size, x + size, bottom)
        }
    }

    init {
        orientation = VERTICAL
        addView(stage, LayoutParams(MATCH_PARENT, context.dp(180), 1f))
        val foot = FrameLayout(context)
        foot.setPagePadding()
        foot.addView(hint, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        foot.addView(action, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        addView(foot, MATCH_PARENT, WRAP_CONTENT)
        stage.addView(words, MATCH_PARENT, MATCH_PARENT)
        if (context.supportsArt()) {
            val surface = SkyView(context, SkyView.Scene.WELCOME, this)
            art = surface
            stage.addView(surface, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            hint.setOnClickListener { surface.performClick() }
            if (opened) surface.rest()
        } else failed()
        for (target in listOf(stage, copy)) {
            target.setOnClickListener { if (ready) next() else art?.advanceIntro() }
            target.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    override fun failed() {
        art?.let(stage::removeView)
        art = null
        stage.addView(still, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        unwrapped = true
        reveal(UnwrapMotion.READ)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) startGlow() else pulse.cancel()
    }

    private fun startGlow() {
        if (description.isShown && !pulse.isStarted && ValueAnimator.areAnimatorsEnabled()) pulse.start()
    }

    override fun progress(motion: UnwrapMotion) {
        if (!unwrapped) {
            unwrapped = true
            hint.animate().alpha(0f).setDuration(210).start()
        }
        if (motion.introTime() >= 0) reveal(motion.introTime())
    }

    private fun reveal(ms: Float) {
        fun fade(v: View, cue: Float) {
            v.alpha = UnwrapMotion.ease(cue, cue + SetupTokens.REVEAL_MS, ms)
            if (v.alpha > 0) v.visibility = VISIBLE
        }
        hint.visibility = INVISIBLE
        words.visibility = VISIBLE
        fade(greeting, UnwrapMotion.HI)
        fade(description, UnwrapMotion.DESCRIPTION)
        startGlow()
        fade(action, UnwrapMotion.BUTTON)
        ready = ms >= UnwrapMotion.BUTTON
    }

    override fun onDetachedFromWindow() {
        pulse.cancel()
        super.onDetachedFromWindow()
    }
}

private fun Context.illustration(scene: SkyView.Scene) = FrameLayout(this).apply {
    fun fallback() {
        removeAllViews()
        if (scene == SkyView.Scene.HOME) setBackgroundResource(R.drawable.widget_button)
        val size = dp(if (scene == SkyView.Scene.HOME) 104 else 150)
        val gravity = if (scene == SkyView.Scene.HOME) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.CENTER
        addView(still(), FrameLayout.LayoutParams(size, size, gravity).apply {
            if (scene == SkyView.Scene.HOME) topMargin = dp(32)
        })
    }
    if (supportsArt()) {
        addView(SkyView(context, scene, object : SkyView.Listener {
            override fun progress(motion: UnwrapMotion) {}
            override fun failed() = fallback()
        }), MATCH_PARENT, MATCH_PARENT)
    } else fallback()
}

/** The two API-key and access steps share the title, interactive stage and footer. */
internal class SetupView(
    context: Context, access: Boolean, back: () -> Unit, private val primary: () -> Unit, skip: () -> Unit
) : LinearLayout(context) {
    private val heading = context.title("")
    private val detail = context.label("").apply {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        setLinkTextColor(0xff67b3ff.toInt())
        movementMethod = LinkMovementMethod.getInstance()
    }
    private val keyField = EditText(context).apply {
        hint = context.getString(R.string.api_key_hint)
        setHintTextColor(0xff6e6e73.toInt())
        setTextColor(ink)
        textSize = 15f
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        imeOptions = EditorInfo.IME_ACTION_DONE
        isSaveEnabled = false
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(14))
        background = GradientDrawable().apply {
            cornerRadius = context.dp(16).toFloat()
            setColor(0xff1c1c1e.toInt())
            setStroke(context.dp(1), 0x33ffffff)
        }
        setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { primary(); true } else false
        }
        visibility = GONE
    }
    private val action = context.pill("", tap = primary)
    private val later = context.pill("Skip for now", false, skip)
    private val center: FrameLayout

    val enteredKey: String get() = keyField.text?.toString().orEmpty().trim()

    init {
        orientation = VERTICAL
        setPagePadding(top = context.dp(4))
        addView(ImageButton(context).apply {
            setImageResource(R.drawable.back)
            contentDescription = "Back"
            background = null
            setOnClickListener { back() }
        }, LayoutParams(context.dp(48), context.dp(48)).apply { marginStart = -context.dp(18) })
        addView(heading, MATCH_PARENT, WRAP_CONTENT)
        val kind = if (access) SkyView.Scene.ACCESS else SkyView.Scene.SIGN_IN
        center = object : FrameLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                if (getChildAt(0) is VideoView || getChildAt(0) is GalaxyGuideView) return
                val side = minOf(context.dp(if (access) 344 else 220), measuredWidth, measuredHeight)
                val exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)
                getChildAt(0).measure(exact, exact)
            }
        }
        center.addView(context.illustration(kind), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        addView(center, LayoutParams(MATCH_PARENT, context.dp(140), 1f))
        if (!access) addView(context.pill("Dot Studio · Offline tools", primary = false, tap = {
            context.startActivity(android.content.Intent(context, com.akash.dot.StudioActivity::class.java))
        }), LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(12) })
        addView(keyField, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(14) })
        addView(detail, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(20) })
        addView(action, MATCH_PARENT, WRAP_CONTENT)
        addView(later, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(12) })
    }

    fun showAccessHelp(retrying: Boolean, appInfo: () -> Unit, guide: () -> Unit,
                       profile: AccessGuide = AccessGuide.ANDROID) {
        detail.setTextColor(ink)
        detail.textSize = 17f
        val galaxy = profile != AccessGuide.ANDROID
        val artwork = center.getChildAt(0)
        val controls = context.getString(R.string.controls_name)
        if (retrying || galaxy) {
            later.background = null
            later.setTextColor(muted)
            later.textSize = 15f
        }
        if (retrying) {
            if (artwork is VideoView || artwork is GalaxyGuideView) {
                center.removeAllViews()
                center.addView(context.illustration(SkyView.Scene.ACCESS),
                    FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
            }
            val retry = if (galaxy) context.getString(R.string.galaxy_retry, controls)
                else TextUtils.expandTemplate(context.getText(R.string.retry_help), controls)
            show(context.getString(R.string.retry_title), retry,
                context.getString(R.string.open_accessibility), canSkip = true)
            action.setOnClickListener { primary() }
            later.setText(R.string.still_blocked)
            later.setOnClickListener { guide() }
        } else if (galaxy) {
            if (artwork !is GalaxyGuideView) {
                center.removeAllViews()
                center.addView(GalaxyGuideView(context, profile), MATCH_PARENT, MATCH_PARENT)
            }
            show(context.getString(R.string.access_help_title), context.getString(R.string.galaxy_help, controls),
                context.getString(R.string.open_app_info), canSkip = true)
            action.setOnClickListener { appInfo() }
            later.setText(R.string.open_accessibility)
            later.setOnClickListener { primary() }
        } else {
            if (artwork !is VideoView) addGuideVideo()
            show(context.getString(R.string.access_help_title), context.getText(R.string.access_help),
                context.getString(R.string.open_app_info))
            action.setOnClickListener { appInfo() }
        }
    }

    private fun addGuideVideo() {
        center.removeAllViews()
        center.addView(object : VideoView(context) {
            override fun onVisibilityAggregated(isVisible: Boolean) {
                super.onVisibilityAggregated(isVisible)
                if (isVisible) start() else pause()
            }
        }.apply {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, context.dp(20).toFloat())
                }
            }
            clipToOutline = true
            setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE)
            setOnPreparedListener { it.isLooping = true }
            setOnErrorListener { _, _, _ ->
                // Keep the written instructions and Settings shortcut usable.
                visibility = GONE
                true
            }
            setVideoURI("android.resource://${context.packageName}/${R.raw.allow_restricted_settings}".toUri())
        }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
    }

    fun show(title: String, body: CharSequence, button: String, canSkip: Boolean = false,
             busy: Boolean = false, showKeyInput: Boolean = false) {
        heading.text = title
        detail.text = body
        keyField.visibility = if (showKeyInput) VISIBLE else GONE
        action.text = button
        action.isEnabled = !busy
        action.alpha = if (busy) .6f else 1f
        later.visibility = if (canSkip) VISIBLE else GONE
    }
}

internal class HomeView(context: Context, versionLabel: String, start: () -> Unit, options: (View) -> Unit) :
    FrameLayout(context) {
    private val art = context.illustration(SkyView.Scene.HOME)
    private val control = FrameLayout(context)
    private val footer = LinearLayout(context)
    private val status = context.label("", color = context.themeMuted()).apply {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val menu = ImageButton(context).apply {
        setImageResource(R.drawable.more)
        if (context.isLightTheme()) {
            setColorFilter(0xff111113.toInt())
            val circle = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x14000000)
                setStroke(context.dp(1), 0x22000000)
            }
            val ripple = RippleDrawable(ColorStateList.valueOf(0x28000000), circle, circle)
            background = InsetDrawable(ripple, context.dp(6))
        } else {
            setBackgroundResource(R.drawable.more_background)
        }
        contentDescription = context.getString(R.string.more_options)
        filterTouchesWhenObscured = true
        setOnClickListener { options(it) }
    }
    private val button = object : androidx.appcompat.widget.AppCompatButton(
            android.view.ContextThemeWrapper(context, androidx.appcompat.R.style.Theme_AppCompat)
        ) {
        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            if (isLongClickable) info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                AccessibilityNodeInfo.ACTION_LONG_CLICK, context.getString(R.string.more_options)))
        }

        override fun setPressed(pressed: Boolean) {
            super.setPressed(pressed)
            val scale = if (pressed) .94f else 1f
            (parent as? View)?.animate()?.scaleX(scale)?.scaleY(scale)
                ?.setInterpolator(if (pressed) null else OvershootInterpolator())
                ?.setDuration(if (pressed) 80 else 240)?.start()
        }
    }.apply {
        background = null
        isAllCaps = false
        letterSpacing = -.02f
        includeFontPadding = false
        stateListAnimator = null
        setTextColor(Color.WHITE)
        textSize = 23f
        typeface = Typeface.create(Typeface.DEFAULT, 600, false)
        gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
        setPadding(0, 0, 0, context.dp(32))
        filterTouchesWhenObscured = true
        setOnClickListener { start() }
        setOnLongClickListener { options(menu); true }
    }

    init {
        val size = context.dp(208)
        val light = context.isLightTheme()
        val accent = GeminiConfig(context).logoColor.accentHex
        val brandPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(12), context.dp(7), context.dp(14), context.dp(7))
            background = GradientDrawable().apply {
                cornerRadius = context.dp(100).toFloat()
                setColor(context.themeCard())
                setStroke(context.dp(1), context.themeStroke())
            }
            val dotView = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent)
                }
            }
            addView(dotView, LinearLayout.LayoutParams(context.dp(8), context.dp(8)).apply {
                marginEnd = context.dp(7)
            })
            addView(context.label("DOT", size = 14, color = context.themeInk(), weight = 700).apply {
                letterSpacing = 0.06f
            }, WRAP_CONTENT, WRAP_CONTENT)
        }
        addView(brandPill, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
            topMargin = context.dp(14)
            marginStart = context.dp(18)
        })
        addView(menu, LayoutParams(context.dp(48), context.dp(48), Gravity.TOP or Gravity.END).apply {
            topMargin = context.dp(8)
            marginEnd = context.dp(14)
        })
        control.addView(art, MATCH_PARENT, MATCH_PARENT)
        control.addView(button, MATCH_PARENT, MATCH_PARENT)
        addView(control, LayoutParams(size, size, Gravity.CENTER))
        status.setPadding(context.dp(24), 0, context.dp(24), 0)
        addView(status, MATCH_PARENT, WRAP_CONTENT)
        footer.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPagePadding()
            addView(context.label(context.getText(R.string.home_credit), size = 13, color = context.themeMuted()).apply {
                setLinkTextColor(context.themeInk())
                movementMethod = LinkMovementMethod.getInstance()
            })
            val versionChip = context.label(versionLabel, size = 11, color = context.themeMuted(), weight = 600).apply {
                setPadding(context.dp(12), context.dp(4), context.dp(12), context.dp(4))
                background = GradientDrawable().apply {
                    cornerRadius = context.dp(100).toFloat()
                    setColor(if (light) 0x10000000 else 0x14ffffff)
                }
            }
            addView(versionChip, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = context.dp(10) })
        }
        addView(footer, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
    }

    // Keep the button centered unless the footer or a multi-line error would overlap it.
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        super.onMeasure(widthSpec, heightSpec)
        val required = control.measuredHeight + status.measuredHeight + footer.measuredHeight + context.dp(96)
        if (measuredHeight < required) super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(required, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val room = footer.top - status.measuredHeight - context.dp(32)
        control.offsetTopAndBottom(minOf(0, room - control.bottom))
        status.offsetTopAndBottom(control.bottom + context.dp(16) - status.top)
    }

    fun show(live: Boolean, pending: Boolean, message: String, addWidget: (() -> Unit)? = null) {
        (art.getChildAt(0) as? SkyView)?.setLive(live)
        button.text = if (live) "Stop" else "Start"
        button.contentDescription = context.getString(if (live) R.string.stop_session else R.string.start_voice)
        button.isEnabled = live || !pending
        button.isLongClickable = !live && !pending
        menu.visibility = if (pending) INVISIBLE else VISIBLE
        if (addWidget != null && !live && !pending && message.isEmpty()) {
            status.setText(R.string.add_widget)
            status.setTextColor(0xff67b3ff.toInt())
            status.minimumHeight = context.dp(48)
            status.setOnClickListener { addWidget() }
            status.isFocusable = true
            status.visibility = VISIBLE
        } else {
            status.setOnClickListener(null)
            status.isClickable = false
            status.isFocusable = false
            status.minimumHeight = 0
            val hint = if (message.isEmpty() && !live && !pending) "Tap Start and speak naturally" else message
            status.setTextColor(context.themeMuted())
            status.text = hint
            status.visibility = if (hint.isEmpty()) GONE else VISIBLE
        }
    }
}

/** Dark minimal settings screen matching DOT's setup aesthetic. */
internal class SettingsView(
    context: Context,
    versionLabel: String,
    initialVoiceOn: Boolean,
    initialCaptionsOn: Boolean,
    initialCallingGranted: Boolean,
    initialGalleryGranted: Boolean,
    initialColor: GeminiConfig.LogoColor,
    initialTheme: GeminiConfig.ThemeMode,
    back: () -> Unit,
    onVoiceToggle: (Boolean) -> Unit,
    onCaptionsToggle: (Boolean) -> Unit,
    onRequestCalling: () -> Unit,
    onRequestGallery: () -> Unit,
    onColorPick: (GeminiConfig.LogoColor) -> Unit,
    onThemePick: (GeminiConfig.ThemeMode) -> Unit,
    onCheckUpdate: () -> Unit,
    onChangeKey: () -> Unit,
    onRemoveKey: () -> Unit
) : LinearLayout(context) {
    private var selectedColor = initialColor
    private var selectedTheme = initialTheme
    private val swatches = mutableMapOf<GeminiConfig.LogoColor, View>()
    private val swatchLabels = mutableMapOf<GeminiConfig.LogoColor, TextView>()
    private val themeButtons = mutableMapOf<GeminiConfig.ThemeMode, TextView>()
    private val fgInk = context.themeInk()
    private val fgMuted = context.themeMuted()
    private val previewBg = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(initialColor.accentHex)
    }
    private val captionsSwitch = Switch(context).apply {
        isChecked = initialCaptionsOn
        contentDescription = context.getString(R.string.captions_title)
        setOnCheckedChangeListener { _, checked -> onCaptionsToggle(checked) }
    }
    private val voiceSwitch = Switch(context).apply {
        isChecked = initialVoiceOn
        contentDescription = context.getString(R.string.voice_output_title)
        setOnCheckedChangeListener { _, checked -> onVoiceToggle(checked) }
    }

    init {
        orientation = VERTICAL
        setPagePadding(top = context.dp(4))
        addView(ImageButton(context).apply {
            setImageResource(R.drawable.back)
            setColorFilter(fgInk)
            contentDescription = "Back"
            background = null
            setOnClickListener { back() }
        }, LayoutParams(context.dp(48), context.dp(48)).apply { marginStart = -context.dp(18) })
        addView(context.title(context.getString(R.string.settings_title)).apply {
            setTextColor(fgInk)
            gravity = Gravity.START
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(20) })

        // Appearance (Dark / Light / System) card
        val themeCard = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(context.dp(20), context.dp(16), context.dp(20), context.dp(16))
            background = cardBackground()
            addView(context.label(context.getString(R.string.appearance_title), size = 17, color = fgInk, weight = 600).apply {
                gravity = Gravity.START
            }, MATCH_PARENT, WRAP_CONTENT)
            addView(context.label(context.getString(R.string.appearance_desc), size = 13, color = fgMuted).apply {
                gravity = Gravity.START
            }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(4); bottomMargin = context.dp(12) })
            val segRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                for (mode in GeminiConfig.ThemeMode.entries) {
                    val btn = context.label(mode.label, size = 14, color = fgInk, weight = 600).apply {
                        setPadding(context.dp(8), context.dp(10), context.dp(8), context.dp(10))
                        setOnClickListener {
                            if (selectedTheme != mode) {
                                selectedTheme = mode
                                onThemePick(mode)
                            }
                        }
                    }
                    themeButtons[mode] = btn
                    addView(btn, LayoutParams(0, WRAP_CONTENT, 1f).apply {
                        val m = context.dp(4)
                        setMargins(m, 0, m, 0)
                    })
                }
            }
            addView(segRow, MATCH_PARENT, WRAP_CONTENT)
        }
        addView(themeCard, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(12) })

        // Voice ON/OFF card
        addView(toggleCard(
            context.getString(R.string.voice_output_title),
            context.getString(R.string.voice_output_desc),
            voiceSwitch
        ), LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(12) })

        // Captions ON/OFF card
        addView(toggleCard(
            context.getString(R.string.captions_title),
            context.getString(R.string.captions_desc),
            captionsSwitch
        ), LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(12) })

        // Contacts & calling permission card
        addView(permissionCard(
            context.getString(R.string.calling_title),
            context.getString(if (initialCallingGranted) R.string.calling_desc_on else R.string.calling_desc_off),
            initialCallingGranted,
            onRequestCalling
        ), LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(12) })

        // Photos & gallery permission card
        addView(permissionCard(
            context.getString(R.string.gallery_title),
            context.getString(if (initialGalleryGranted) R.string.gallery_desc_on else R.string.gallery_desc_off),
            initialGalleryGranted,
            onRequestGallery
        ), LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(16) })

        // Logo color picker card (2 rows × 3 columns so every color fits cleanly on all phones)
        val colorCard = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(context.dp(18), context.dp(18), context.dp(18), context.dp(18))
            background = cardBackground()
            val header = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val preview = FrameLayout(context).apply {
                    background = previewBg
                    addView(context.still(), FrameLayout.LayoutParams(context.dp(28), context.dp(28), Gravity.CENTER))
                }
                addView(preview, LayoutParams(context.dp(48), context.dp(48)).apply { marginEnd = context.dp(14) })
                val labels = LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(context.label(context.getString(R.string.logo_color_title), size = 17, color = fgInk, weight = 600).apply {
                        gravity = Gravity.START
                    }, MATCH_PARENT, WRAP_CONTENT)
                    addView(context.label(context.getString(R.string.logo_color_desc), size = 13, color = fgMuted).apply {
                        gravity = Gravity.START
                    }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(4) })
                }
                addView(labels, LayoutParams(0, WRAP_CONTENT, 1f))
            }
            addView(header, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(18) })

            val colors = GeminiConfig.LogoColor.entries
            for (rowStart in colors.indices step 3) {
                val row = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER
                }
                for (i in rowStart until minOf(rowStart + 3, colors.size)) {
                    val color = colors[i]
                    val cell = LinearLayout(context).apply {
                        orientation = VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(context.dp(4), context.dp(8), context.dp(4), context.dp(8))
                        setOnClickListener {
                            if (selectedColor != color) {
                                selectedColor = color
                                updateSelection()
                                onColorPick(color)
                            }
                        }
                        val dot = View(context).apply {
                            contentDescription = color.label
                            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                        }
                        val name = context.label(color.label, size = 12, color = muted, weight = 500)
                        swatches[color] = dot
                        swatchLabels[color] = name
                        addView(dot, LayoutParams(context.dp(40), context.dp(40)))
                        addView(name, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = context.dp(6) })
                    }
                    row.addView(cell, LayoutParams(0, WRAP_CONTENT, 1f))
                }
                addView(row, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    if (rowStart > 0) topMargin = context.dp(6)
                })
            }
        }
        addView(colorCard, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(24) })

        addView(context.pill(context.getString(R.string.check_updates), primary = false, tap = onCheckUpdate),
            LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(12) })
        addView(context.pill(context.getString(R.string.change_key), primary = false, tap = onChangeKey),
            LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(12) })
        addView(context.pill(context.getString(R.string.clear_key), primary = false, tap = onRemoveKey).apply {
            setTextColor(0xffff6b6b.toInt())
        }, MATCH_PARENT, WRAP_CONTENT)
        addView(context.label(versionLabel, size = 12, color = fgMuted).apply {
            alpha = 0.75f
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(18) })

        updateSelection()
    }

    private fun permissionCard(titleText: String, descText: String, granted: Boolean, onTap: () -> Unit) =
        LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(20), context.dp(16), context.dp(18), context.dp(16))
            background = cardBackground()
            val textCol = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(context.label(titleText, size = 17, color = fgInk, weight = 600).apply {
                    gravity = Gravity.START
                }, MATCH_PARENT, WRAP_CONTENT)
                addView(context.label(descText, size = 13, color = if (granted) 0xff22c55e.toInt() else fgMuted).apply {
                    gravity = Gravity.START
                }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(4) })
            }
            addView(textCol, LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = context.dp(8) })
            addView(
                context.label(
                    if (granted) "On" else "Allow",
                    size = 14,
                    color = if (granted) 0xff22c55e.toInt() else 0xff67b3ff.toInt(),
                    weight = 600
                ),
                WRAP_CONTENT, WRAP_CONTENT
            )
            if (!granted) setOnClickListener { onTap() }
        }

    private fun toggleCard(titleText: String, descText: String, toggle: Switch) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(context.dp(20), context.dp(16), context.dp(16), context.dp(16))
        background = cardBackground()
        val textCol = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(context.label(titleText, size = 17, color = fgInk, weight = 600).apply {
                gravity = Gravity.START
            }, MATCH_PARENT, WRAP_CONTENT)
            addView(context.label(descText, size = 13, color = fgMuted).apply {
                gravity = Gravity.START
            }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(4) })
        }
        addView(textCol, LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = context.dp(12) })
        addView(toggle, WRAP_CONTENT, WRAP_CONTENT)
        setOnClickListener { toggle.isChecked = !toggle.isChecked }
    }

    private fun cardBackground() = GradientDrawable().apply {
        cornerRadius = context.dp(20).toFloat()
        setColor(context.themeCard())
        setStroke(context.dp(1), context.themeStroke())
    }

    private fun updateSelection() {
        previewBg.setColor(selectedColor.accentHex)
        val ringColor = if (context.isLightTheme()) 0xff111113.toInt() else Color.WHITE
        for ((color, view) in swatches) {
            val active = color == selectedColor
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color.accentHex)
                if (active) setStroke(context.dp(3), ringColor)
            }
            val scale = if (active) 1.08f else 0.94f
            view.animate().scaleX(scale).scaleY(scale).setDuration(160).start()
            swatchLabels[color]?.setTextColor(if (active) fgInk else fgMuted)
        }
        for ((mode, btn) in themeButtons) {
            val active = mode == selectedTheme
            btn.setTextColor(if (active) context.themePrimaryBtnText() else fgInk)
            btn.background = GradientDrawable().apply {
                cornerRadius = context.dp(12).toFloat()
                setColor(if (active) context.themePrimaryBtnBg() else context.themeSecondaryBtnBg())
            }
        }
    }
}
