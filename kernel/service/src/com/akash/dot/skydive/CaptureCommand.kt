package com.akash.dot.skydive

internal enum class CaptureOp { PHOTO, START, STOP, SHARE_PHOTO, SHARE_VIDEO, PAUSE }
internal enum class Destination { WHATSAPP, INSTAGRAM, CHATGPT, CURRENT, PICK }
internal data class CaptureCommand(val op: CaptureOp, val recipient: String? = null, val destination: Destination? = null) {
    val outbound get() = recipient != null || destination != null || op in setOf(CaptureOp.SHARE_PHOTO,CaptureOp.SHARE_VIDEO)
    companion object {
        private const val SHOT = """(?:(?:screen|स्क्रीन)[ -]?(?:shot|शॉट|शोट|सॉट|शाट))"""
        private const val REC = """(?:(?:screen|स्क्रीन|video|वीडियो)\s*)?(?:recording|रिकॉर्डिंग|रिकार्डिंग|रिकॉर्डिंग्स)"""
        private const val START = """(?:start|on|शुरू|चालू|स्टार्ट|ऑन|shuru|chalu)"""
        private const val STOP = """(?:stop|off|बंद|ऑफ|स्टॉप|band|rok|रोको)"""
        private const val DO = """(?:\s+(?:kar|karo|kar\s*(?:do|de)|कर|करो|कर\s*(?:दो|दे)))?"""
        private const val NAME = """([\p{L}\p{M}][\p{L}\p{M}\d .'’-]{0,70}?)"""
        private const val ITEM = """($SHOT|$REC|video|वीडियो)"""
        private const val SEND = """(?:send|share|भेजो|भेज\s*(?:दे|दो|दें)|bhej\s*(?:de|do)|bhejo|शेयर करो|सेंड कर दो|सेंड करो)"""
        private val photo = Regex("""(?i)(?:(?:take|capture)(?: a| the)?\s+)?$SHOT(?:\s+(?:lo|le lo|le le|le lena|le do|le|ले|लो|ले लो|ले लीजिए|ले दो|ले दे|ले ले|ले लेना|खींचो|खींच ले|खींच दो|कैप्चर करो|कैप्चर कर दो|सेव करो|सेव कर दो|लें))?""")
        private val start = Regex("""(?i)(?:$START\s+$REC|$REC\s+$START$DO|record (?:my |the )?screen|स्क्रीन रिकॉर्ड करो)""")
        private val stop = Regex("""(?i)(?:$STOP\s+$REC|$REC\s+$STOP$DO)""")
        private val pause = Regex("""(?i)(?:(?:pause|पॉज़|पॉज|पॉज़)(?: (?:the )?(?:video|वीडियो|playback))?|(?:video|वीडियो)(?:\s+(?:को|ko))?\s+(?:pause|पॉज़|पॉज|पॉज़|rok do|rok|रोक दो|रोक|रोको)$DO)""")
        private val share = Regex("""(?i)$SEND\s+(?:(?:the|my|last|latest|this)\s+)*$ITEM(?:\s+to\s+$NAME)?""")
        private val hindi = Regex("""(?i)(?:$NAME\s+(?:ko|को)\s+)?$ITEM\s+$SEND$DO""")
        private val inverted = Regex("""(?i)$ITEM\s+$NAME\s+(?:ko|को)\s+$SEND$DO""")
        private val channel = Regex("""(?i)(?:^|\s)(?:(?:(?:on|to) )?whats\s?app|व्हाट्स एप|व्हाट्स ऐप|व्हाट्सएप|व्हाट्सऐप|वॉट्सऐप|वाट्सएप|व्हाट्सअप|वाट्सऐप)(?:\s+(?:में|पे|पर|par|pe|me|mein))?(?=\s|$)""")
        private val instagram = Regex("""(?i)(?:^|\s)(?:(?:on|to) )?(?:insta(?:gram)?|इंस्टा(?:ग्राम)?|इन्स्टा(?:ग्राम)?)(?:\s+(?:में|पे|पर|par|pe|me|mein))?(?=\s|$)""")
        private val here = Regex("""(?i)(?:^|\s)(?:यहाँ|यहां|यहीं|यही|here|yaha[n]?|इसी ऐप में|इस ऐप में)(?=\s|$)""")
        private val chat = Regex("""(?i)(?:^|\s)(?:(?:on|to) )?(?:chat\s?gpt|चैट\s?जीपीटी)(?:\s+(?:में|पे|पर|par|pe|me|mein))?(?=\s|$)""")
        private val takeShare = Regex("""(?i)(?:$SHOT\s+(?:लेकर|लेके|ले के|ले कर|ले लो और|ले और|लो और|lekar|le ke|le kar)\s+$SEND$DO|take (?:a )?$SHOT and (?:send|share)(?: it)?)""")
        private val follow = Regex("""(?i)(?:(?:इसे|इसको|ये|वो|वह|उसे|उसको|इसे भी|isko|ise|usse)\s+$SEND$DO|(?:send|share) (?:it|this))""")
        private val whitespace = Regex("""\s+""")
        private val prefix = Regex("""(?i)^(?:hey dot|dot|डॉट|हे डॉट|please|प्लीज)[ ,]+""")
        private val freshHindi = Regex("""(?i)$SHOT\s+(?:लेकर|लेके|ले के|ले कर|लो और|ले और|lekar|le ke|le kar|lo aur|le aur)\s+$NAME\s+(?:ko|को)\s+$SEND$DO""")
        private val freshFirst = Regex("""(?i)$NAME\s+(?:को|ko)\s+$SHOT\s+(?:लेकर|लेके|ले के|ले कर|lekar|le ke)\s+$SEND$DO""")
        private val takeSend = Regex("""(?i)take (?:a )?$SHOT and (?:send|share) (?:it )?to $NAME""")
        private val negative = Regex("""(?i)(?:^|\s)(?:don't|not|never|mat|मत|नहीं|nahi|cancel|do not|no)(?:\s|$)""")
        fun parse(raw: String): CaptureCommand? {
            if (raw.length > 250) return null
            val words = raw.trim().trimEnd('.','!','।',',').replace(',',' ').replace(whitespace," ").trim()
                .replaceFirst(prefix,"")
            val routes = listOf(channel to Destination.WHATSAPP, instagram to Destination.INSTAGRAM, chat to Destination.CHATGPT, here to Destination.CURRENT)
                .filter { it.first.containsMatchIn(words) }
            if (routes.size > 1) return null
            val route = routes.singleOrNull()
            val s = (route?.first?.replace(words," ") ?: words).replace(whitespace," ").trim()
            fun send(op: CaptureOp, name: String? = null): CaptureCommand {
                val destination = route?.second?.takeUnless { it == Destination.WHATSAPP && name != null }
                return CaptureCommand(op,name,destination)
            }
            if (s.length !in 2..180 || negative.containsMatchIn(s)) return null
            if (takeShare.matches(s)) return send(CaptureOp.PHOTO).let {
                if (it.outbound) it else it.copy(destination=Destination.PICK)
            }
            if (route != null && (follow.matches(s) || Regex("(?i)$SEND$DO").matches(s))) return send(CaptureOp.SHARE_PHOTO)
            if (stop.matches(s)) return CaptureCommand(CaptureOp.STOP)
            if (start.matches(s)) return CaptureCommand(CaptureOp.START)
            if (pause.matches(s)) return CaptureCommand(CaptureOp.PAUSE)
            val shotWords = s.replaceFirst(Regex("""(?i)^(?:इस स्क्रीन का|इसका|इस पेज का|स्क्रीन का|एक|iska|is screen ka|ek|please) """),"")
                .replaceFirst(Regex("""^(?:एक|ek) """),"")
            if (photo.matches(shotWords)) return CaptureCommand(CaptureOp.PHOTO)
            (freshHindi.matchEntire(shotWords) ?: freshFirst.matchEntire(s) ?: takeSend.matchEntire(s))?.let { return send(CaptureOp.PHOTO,it.groupValues[1]) }
            val direct = share.matchEntire(s) ?: inverted.matchEntire(s)
            val match = direct ?: hindi.matchEntire(s) ?: return null
            val name = match.groupValues[if (direct == null) 1 else 2].trim().ifBlank { null }
            val kind = match.groupValues[if (direct == null) 2 else 1]
            return send(if (photo.matches(kind)) CaptureOp.SHARE_PHOTO else CaptureOp.SHARE_VIDEO,name)
        }
    }
}
