package com.akash.dot.skydive

/** An open request is never a message to send. Ordinals refer to visible chat rows. */
internal data class ChatRequest(val contact: String? = null, val position: Int? = null) {
    companion object {
        private val channel = Regex("""(?i)(?:^| )(?:(?:in|on|from) )?(?:whats ?app|(?:व्हाट्स|वाट्स|वॉट्स) ?(?:एप|ऐप|अप))(?: (?:में|पे|पर|का|की|के|mein|me|pe|par|ka|ki))?(?= |$)""")
        private const val ITEM = """(?:chat|messages?|msg|चैट|मैसेज|मेसेज|संदेश)"""
        private const val OPEN = """(?:खोल(?:ो|ना| दे| दो)?|दिखाओ|खोलिए|khol(?:o| do| de)?|dikhao|(?:ओपन|open)(?: करो| कर दो| कर दे| karo| kar do)?)"""
        private val byName = Regex("""(?i)(.+?)(?: (?:का|की|के|ka|ki|ke)|['’]s)? $ITEM(?: को)? $OPEN""")
        private val english = Regex("""(?i)(?:open|show) (?:the )?$ITEM (?:from |with |of )?(.+)""")
        private val possessive = Regex("""(?i)(?:open|show) (.+?)(?:['’]s)? $ITEM""")
        private val reverse = Regex("""(?i)$ITEM (.+?) $OPEN""")
        private val short = Regex("""(?i)(?:open (.+)|(.+?)(?: को| ko)? $OPEN)""")
        private val rejected = Regex("""(?i)(?:^| )(?:do not|not|don't|never|mat|नहीं|मत|नही|cancel|भेजो|भेज|send|और|and|then|फिर|लिखो|delete|settings|सेटिंग्स|status|स्टेटस|updates|calls|camera|notifications|contacts|sms|instagram|कोई|all|my|last|unread|मेरे|मेरा|मुझे|$ITEM)(?: |$)""")
        private val positions = listOf(
            setOf("1","1st","first","पहला","पहली","pehla","pehli"),
            setOf("2","2nd","second","दूसरा","दूसरी","dusra","dusri"),
            setOf("3","3rd","third","तीसरा","तीसरी","teesra"),
            setOf("4","4th","fourth","चौथा","चौथी","chautha"),
            setOf("5","5th","fifth","पांचवा","पाँचवाँ","पांचवीं","पाँचवीं","panchva")
        )
        fun parse(raw: String): ChatRequest? {
            if (raw.length !in 3..180) return null
            val words = raw.trim().trimEnd('।','.',',','!').replace(Regex("""\s+""")," ")
                .replaceFirst(Regex("""(?i)^(?:hey dot|dot|डॉट|please)[ ,]+"""),"")
            val explicit = channel.containsMatchIn(words)
            val line = channel.replace(words," ").replace(Regex(" +")," ").trim()
                .replace(Regex("""(?i) (?:खोल के|खोलकर|खोल के फिर|khol ke|kholkar) """)," ")
            val m = byName.matchEntire(line) ?: english.matchEntire(line) ?: possessive.matchEntire(line)
                ?: reverse.matchEntire(line) ?: (if (explicit) short.matchEntire(line) else null) ?: return null
            val name = m.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim() ?: return null
            if (rejected.containsMatchIn(name)) return null
            val ordinal = positions.indexOfFirst { name.lowercase() in it }
            if (ordinal >= 0) return ChatRequest(position=ordinal+1)
            if (!name.matches(Regex("""[\p{L}\p{M}][\p{L}\p{M}0-9.'’ -]{0,68}"""))) return null
            return ChatRequest(contact=name)
        }
        fun verified(title: String?, expected: String, number: String?, conversation: Boolean): Boolean {
            if (!conversation || title.isNullOrBlank()) return false
            return title.trim().equals(expected.trim(),true) || (number != null && GeminiToolMapper.phone(title) == number)
        }
    }
}
