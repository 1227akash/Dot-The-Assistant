package com.akash.dot.skydive

/** Only the main thread changes retry state. Never persist a conversation token. */
internal class LiveRecovery {
    var handle: String? = null
        private set
    private var delayMs = 1000L

    fun checkpoint(resumable: Boolean, token: String) {
        handle = token.takeIf { resumable && it.isNotBlank() }
    }

    fun ready() { delayMs = 1000L }

    fun retryDelay(code: Int, connecting: Boolean): Long? {
        if (code in setOf(400, 1007, 1008) && connecting && handle != null) {
            handle = null
            return 0L
        }
        if (code in 400..499 && code !in setOf(408,425,429) ||
            code in setOf(1002,1003,1007,1008,1009)) return null
        val wait = if (code == 429) 30000L else delayMs
        delayMs = minOf(30000L, wait * 2)
        return wait
    }
}
