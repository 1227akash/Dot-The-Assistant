package com.akash.dot.skydive

import java.nio.ByteBuffer
import java.util.zip.CRC32

/** Screen-thread only. Track probes separately from successful uploads. */
internal class CapturePolicy {
    private val crc = CRC32()
    private var lastCheck = -1L
    private var lastSent = -1L
    private var lastEpoch = -1L
    private var previous = -1L
    private var repeats = 0

    fun due(now: Long, epoch: Long, forced: Boolean, saving: Boolean): Boolean {
        val interval = if (saving) 1800L else if (repeats >= 3) 1300L else 900L
        if (!forced && epoch == lastEpoch && now - lastCheck < interval) return false
        lastCheck = now
        return true
    }

    fun fingerprint(buffer: ByteBuffer, width: Int, height: Int): Long {
        crc.reset()
        crc.update(buffer.duplicate().apply { rewind() })
        return (crc.value shl 32) xor (width.toLong() shl 16) xor height.toLong()
    }

    fun needsEncoding(hash: Long, now: Long, epoch: Long, forced: Boolean): Boolean {
        if (!forced && epoch == lastEpoch && hash == previous && now - lastSent < 12000L) {
            repeats++
            return false
        }
        return true
    }

    fun encoded(hash: Long, now: Long, epoch: Long) {
        previous = hash
        lastEpoch = epoch
        lastSent = now
        repeats = 0
    }
}
