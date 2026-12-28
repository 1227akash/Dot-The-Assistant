package com.akash.dot.skydive

internal object GuidePolicy {
    fun readOnly(action: GeminiToolMapper.Action): Boolean = when (action) {
        GeminiToolMapper.Action.EndSession, GeminiToolMapper.Action.ListScreenElements -> true
        is GeminiToolMapper.Action.Dispatch -> action.method in setOf("skydive_label","skydive_ink")
        else -> false
    }
    fun sensitive(text: String) = Regex(
        """(?i)(?:\b(?:send|delete|erase|transfer|pay|submit|purchase|install|uninstall|approve|allow|confirm|buy|grant|otp|password|pin)\b|भेजें|भेजो|हटाएं|भुगतान|पासवर्ड|अनुमति)"""
    ).containsMatchIn(text)
    fun guarded(action: GeminiToolMapper.Action): Boolean = when (action) {
        is GeminiToolMapper.Action.CallContact -> true
        is GeminiToolMapper.Action.GalleryAction -> action.action in setOf("delete","share")
        is GeminiToolMapper.Action.TapText -> sensitive(action.query)
        is GeminiToolMapper.Action.Dispatch -> action.method == "click" ||
            (action.method == "press_key" && action.params.optString("key") in setOf("enter","return")) ||
            (action.method == "type_text" && sensitive(action.params.optString("text")))
        else -> false
    }
}
