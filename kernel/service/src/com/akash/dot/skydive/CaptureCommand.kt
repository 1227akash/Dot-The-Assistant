package com.akash.dot.skydive

internal enum class CaptureOp { PHOTO, START, STOP, SHARE_PHOTO, SHARE_VIDEO, PAUSE }
internal data class CaptureCommand(val op: CaptureOp, val recipient: String? = null) {
    companion object {
        private const val SHOT = """(?:screen\s?shot|स्क्रीन\s?शॉट)"""
        private const val REC = """(?:(?:screen|स्क्रीन|video|वीडियो)\s*)?(?:recording|रिकॉर्डिंग|रिकार्डिंग)"""
        private const val START = """(?:start|on|शुरू|चालू|स्टार्ट|ऑन|shuru|chalu)"""
        private const val STOP = """(?:stop|off|बंद|ऑफ|स्टॉप|band|rok|रोको)"""
        private const val DO = """(?:\s+(?:kar|karo|kar\s*do|कर|करो|कर\s*दो))?"""
        private const val NAME = """([\p{L}\p{M}][\p{L}\p{M}\d .'’-]{0,70}?)"""
        private const val ITEM = """($SHOT|$REC|video|वीडियो)"""
        private const val SEND = """(?:send|share|भेजो|भेज\s*दो|bhej\s*do|bhejo|शेयर करो)"""
        private val photo = Regex("""(?i)(?:(?:take|capture)(?: a)?\s+)?$SHOT(?:\s+(?:lo|le lo|le|ले|लो|ले लो|खींचो|लें))?""")
        private val start = Regex("""(?i)(?:$START\s+$REC|$REC\s+$START$DO|record (?:my |the )?screen|स्क्रीन रिकॉर्ड करो)""")
        private val stop = Regex("""(?i)(?:$STOP\s+$REC|$REC\s+$STOP$DO)""")
        private val pause = Regex("""(?i)(?:(?:pause|पॉज़|पॉज|पॉज़)(?: (?:the )?(?:video|वीडियो|playback))?|(?:video|वीडियो)(?:\s+(?:को|ko))?\s+(?:pause|पॉज़|पॉज|पॉज़|rok do|rok|रोक दो|रोक|रोको)$DO)""")
        private val share = Regex("""(?i)$SEND\s+(?:(?:the|my|last|latest|this)\s+)*$ITEM(?:\s+to\s+$NAME)?""")
        private val hindi = Regex("""(?i)(?:$NAME\s+(?:ko|को)\s+)?$ITEM\s+$SEND$DO""")
        private val inverted = Regex("""(?i)$ITEM\s+$NAME\s+(?:ko|को)\s+$SEND$DO""")
        private val takeSend = Regex("""(?i)(?:take (?:a )?$SHOT and send (?:it )?to |$SHOT (?:लेकर|ले के|lekar|le ke) )$NAME(?:\s+(?:ko|को)\s+$SEND)?""")
        private val negative = Regex("""(?i)(?:^|\s)(?:don't|not|never|mat|मत|नहीं|nahi|cancel|do not|no)(?:\s|$)""")
        fun parse(raw: String): CaptureCommand? {
            val s = raw.trim().trimEnd('.','!','।').trim().removePrefix("Please ").removePrefix("please ")
            if (s.length !in 2..180 || negative.containsMatchIn(s)) return null
            if (stop.matches(s)) return CaptureCommand(CaptureOp.STOP)
            if (start.matches(s)) return CaptureCommand(CaptureOp.START)
            if (pause.matches(s)) return CaptureCommand(CaptureOp.PAUSE)
            if (photo.matches(s)) return CaptureCommand(CaptureOp.PHOTO)
            takeSend.matchEntire(s)?.let { return CaptureCommand(CaptureOp.PHOTO,it.groupValues[1]) }
            val direct = share.matchEntire(s) ?: inverted.matchEntire(s)
            val match = direct ?: hindi.matchEntire(s) ?: return null
            val name = match.groupValues[if (direct == null) 1 else 2].trim().ifBlank { null }
            val kind = match.groupValues[if (direct == null) 2 else 1]
            return CaptureCommand(if (photo.matches(kind)) CaptureOp.SHARE_PHOTO else CaptureOp.SHARE_VIDEO,name)
        }
    }
}
