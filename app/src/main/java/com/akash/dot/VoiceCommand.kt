package com.akash.dot

internal data class Dictation(val recipient: String, val body: String, val sms: Boolean)

internal object VoiceCommand {
    private const val NAME = """([\p{L}\p{M}][\p{L}\p{M}0-9.'’-]*(?:[ \t]+[\p{L}\p{M}0-9.'’-]+){0,5}?)"""
    private const val WA = """(?:whats\s?app|वॉट्सऐप|व्हाट्सएप|व्हाट्सऐप|वाट्सएप)"""
    private const val SMS = """(?:sms|एसएमएस|एस एम एस)"""
    private const val MSG = """(?:message|msg|मैसेज|मेसेज|संदेश)"""
    private const val CHANNEL = """((?:$WA|$SMS)(?:\s+(?:pe|par|पर|पे))?(?:\s+$MSG)?|$MSG)"""
    private const val SEND = """(?:bhej(?:o|\s*do)|भेज(?:ो|\s*दो|ें)|send(?:\s+(?:karo|kar\s*do))?|सेंड\s*करो)"""
    private const val BODY = """(?:\s*[:,।-]\s*|\s+)(?:(?:ki|कि|saying|that)\s+)?([\s\S]+)"""
    private val hindi = Regex("""(?i)^$NAME\s+(?:ko|को)\s+$CHANNEL\s+$SEND$BODY$""")
    // Without an explicit boundary, "message Aman Verma" might send "Verma" to Aman.
    private const val MARKED = """(?:\s*[:,]\s*|\s+(?:saying|that|कि|ki)\s+)([\s\S]+)"""
    private val english = Regex("""(?i)^send\s+(?:an?\s+)?$CHANNEL\s+to\s+$NAME$MARKED$""")
    private val reverse = Regex("""(?i)^send\s+$NAME\s+(?:an?\s+)?$CHANNEL$BODY$""")
    private val short = Regex("""(?i)^($WA|$MSG|$SMS)\s+$NAME$MARKED$""")
    private val prefix = Regex("""(?i)^($WA|$SMS)\s+(?:par|pe|पर|पे)\s+$NAME\s+(?:ko|को)\s+(?:$MSG\s+)?$SEND$BODY$""")
    private val negative = Regex("""(?i)(?:^|\s)(?:a|an|don't|don’t|pe|par|पर|पे|likho|लिखो|no|dont|never|not|mat|मत|नहीं|nahi|cancel|please|draft|write|to|को|ko|send|call|then|phir|फिर)(?:\s|$)""")
    private val smsChannel = Regex("(?i)^$SMS")
    private val incomplete = Regex("""(?i)^(?:ki|कि|saying|that|bhejo|भेजो|send)[.!?।]*$""")
    fun message(raw: String): Dictation? {
        val text = raw.trim().removePrefix("Please ").removePrefix("please ")
        if (text.length !in 5..2000) return null
        val channelFirst = prefix.matchEntire(text) ?: english.matchEntire(text) ?: short.matchEntire(text)
        val m = if (channelFirst == null) hindi.matchEntire(text) ?: reverse.matchEntire(text) else null
        val values = (m ?: channelFirst)?.groupValues ?: return null
        val recipient = values[if (m != null) 1 else 2]
        val channel = values[if (m != null) 2 else 1]
        val body = values[3].trim()
        if (negative.containsMatchIn(recipient) || body.isEmpty() || incomplete.matches(body)) return null
        return Dictation(recipient,body,smsChannel.containsMatchIn(channel))
    }

    private val call = Regex("""(?i)^(?:call|phone|dial|ring|कॉल|फोन|फ़ोन)\s+(?:(?:to|karo|kar\s*(?:do|de)|kar|lagao|laga(?:\s*(?:do|de))?|milao|करो|कर\s*(?:दो|दे)|कर|लगाओ|लगा(?:\s*(?:दो|दे))?|मिलाओ)\s+)?$NAME(?:\s+(?:ko|को|please|pls|now))?$""")
    private val callLast = Regex("""(?i)^$NAME\s+(?:ko|को)\s+(?:call|phone|कॉल|फोन|फ़ोन)(?:\s*(?:karo|kar\s*(?:do|de)|kar|lagao|laga(?:\s*(?:do|de))?|milao|करो|कर\s*(?:दो|दे)|कर|लगाओ|लगा(?:\s*(?:दो|दे))?|मिलाओ))?$""")
    private val shortCall = Regex("""(?i)^$NAME\s+(?:call|phone|कॉल|फोन|फ़ोन)\s+(?:karo|kar(?: do| de)?|lagao|laga(?: do| de)?|करो|कर(?: दो| दे)?|लगाओ|लगा(?: दो| दे)?)$""")
    fun callTarget(raw: String): String? {
        val text = raw.trim().trimEnd('.', '!', '?', '।', ',').trim()
            .replaceFirst(Regex("""(?i)^(?:(?:hey dot|हे डॉट|dot|डॉट|please|प्लीज)[ ,]+)+"""),"")
            .replace(Regex("""\s+""")," ")
        if (text.length > 120 || message(text) != null ||
            Regex("""(?i)(?:^| )(?:नही|न|मत|नहीं|नहीं करना|नहीं करो|nahi|mat|never|cancel|रद्द|don't|do not|not|और|and|then|फिर|message|मैसेज|sms|whatsapp|व्हाट्सएप|video|वीडियो)(?: |$)""").containsMatchIn(text)) return null
        val target = (callLast.matchEntire(text) ?: shortCall.matchEntire(text) ?: call.matchEntire(text))?.groupValues?.get(1) ?: return null
        return target.takeUnless { negative.containsMatchIn(it) || it.lowercase() in setOf("volume","speaker","karo","करो","me","कर","कर दे","कर दो","दे","दो","de","do","लगा","लगाओ","लगा दो","kar","kar do","kar de","history","log","back","recording","लिस्ट","रिकॉर्डिंग","बंद","settings","contacts","list","सेटिंग","सेटिंग्स","कॉल","फोन","phone","call","को","ko","milao","मिलाओ") }
    }

    fun reliable(confidence: Float?) = confidence == null || confidence == -1f || confidence in 0.65f..1f
}
