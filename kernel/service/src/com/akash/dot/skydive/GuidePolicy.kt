package com.akash.dot.skydive

internal object GuidePolicy {
    fun readOnly(action: GeminiToolMapper.Action): Boolean = when (action) {
        GeminiToolMapper.Action.EndSession, GeminiToolMapper.Action.ListScreenElements -> true
        is GeminiToolMapper.Action.Dispatch -> action.method in setOf("skydive_label","skydive_ink")
        else -> false
    }
    private val restricted = Regex(
        """(?i)(?:\b(?:send|delete|erase|transfer|pay|submit|purchase|install|uninstall|approve|allow|confirm|buy|grant|otp|password|pin|passcode|cvv|checkout|remove|trash|share|forward|bhejo|bhugtan)\b|भेजें|भेजो|हटाएं|भुगतान|पासवर्ड|अनुमति|पिन|ओटीपी|शेयर|खरीदें)"""
    )
    private val code = Regex("""\d{4,8}""")
    fun sensitive(text: String) = restricted.containsMatchIn(text.replace('_',' ')) || code.matches(text.trim())
    fun guarded(action: GeminiToolMapper.Action): Boolean = when (action) {
        GeminiToolMapper.Action.Capture, is GeminiToolMapper.Action.Video, GeminiToolMapper.Action.SendMessage, is GeminiToolMapper.Action.CallContact -> true
        is GeminiToolMapper.Action.GalleryAction -> action.action in setOf("delete","share")
        is GeminiToolMapper.Action.TapText -> sensitive(action.query)
        is GeminiToolMapper.Action.Dispatch -> action.method == "click" ||
            (action.method == "press_key" && action.params.optString("key") in setOf("enter","return")) ||
            (action.method == "type_text" && sensitive(action.params.optString("text")))
        else -> false
    }
}
