package com.akash.dot.skydive

/** The model cannot verify a device operation by speaking. Keep conversational audio for questions. */
internal object CommandFeedback {
    private val imperative = Regex("""(?i)(?:^(?:(?:hey dot|dot|please|डॉट)[ ,]+)*(?:open|launch|tap|click|press|select|खोलो|ओपन|क्लिक|टैप)\s+|(?:^|\s)(?:खोल(?:ो|ना| दो| दे)?|kholo|khol do|open karo|क्लिक करो|टैप करो|दिखाओ)[.!।]*$)""")
    private val whatsApp = Regex("""(?i)(?:(?:hey dot|dot|डॉट|please)[ ,]+)?(?:(?:open|launch|ओपन करो) )?(?:whats ?app|(?:व्हाट्स|वाट्स|वॉट्स) ?(?:एप|ऐप|अप))(?: (?:खोलो|खोल दे|खोल दो|ओपन करो|kholo|khol do|open karo))?[.!।]*""")
    fun openWhatsApp(raw: String) = whatsApp.matches(raw.trim()) && imperative.containsMatchIn(raw.trim())
    fun local(text: String): Boolean {
        val words = text.trim()
        return com.akash.dot.VoiceCommand.callTarget(words) != null || ChatRequest.parse(words) != null || CaptureCommand.parse(words)?.op?.let { it != CaptureOp.PAUSE } == true ||
            imperative.containsMatchIn(words)
    }
}
