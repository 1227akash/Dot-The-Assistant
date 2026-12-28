package com.akash.dot.skydive

/** Mono PCM16. Source frames queued in AudioTrack can outlive the network turn. */
internal class PlaybackWindow {
    private var frames = 0L
    private var deadline = 0L

    fun submitted(bytes: Int, now: Long) {
        frames += bytes / 2
        // Device playback heads can stall after routing changes. Never spin forever.
        deadline = now + 2500
    }

    fun draining(head: Int, now: Long): Boolean =
        now < deadline && (head.toLong() and 0xffffffffL) < frames

    fun reset() {
        frames = 0L
        deadline = 0L
    }

    companion object {
        const val START_BYTES = 24000 * 2 * 80 / 1000
        fun ready(bytes: Int, started: Boolean, ended: Boolean) =
            bytes > 0 && (started || ended || bytes >= START_BYTES)
    }
}
