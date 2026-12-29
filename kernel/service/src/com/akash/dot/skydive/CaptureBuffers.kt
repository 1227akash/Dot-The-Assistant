package com.akash.dot.skydive

import java.nio.ByteBuffer

internal object CaptureBuffers {
    /** Some producers do not include padding after the last scanline. */
    fun rgba(source: ByteBuffer, width: Int, height: Int, stride: Int): ByteBuffer {
        require(width in 1..8192 && height in 1..8192)
        val row = width * 4
        require(stride >= row && (height - 1L) * stride + row <= source.limit())
        val input = source.duplicate()
        input.rewind()
        if (stride == row) return input
        val packed = ByteBuffer.allocateDirect(row * height)
        for (y in 0 until height) {
            input.limit(y * stride + row)
            input.position(y * stride)
            packed.put(input)
        }
        packed.flip()
        return packed
    }

    /** Prefer a display-sized, macroblock-aligned source, then common AVC profiles. */
    fun sizes(width: Int, height: Int): List<Pair<Int,Int>> {
        val portrait = height >= width
        fun align(x: Int) = (x / 16 * 16).coerceAtLeast(16)
        fun oriented(w: Int,h: Int) = if (portrait) w to h else h to w
        return listOf(align(width) to align(height),oriented(720,1280),oriented(480,864)).distinct()
    }
}
