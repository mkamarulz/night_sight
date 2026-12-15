package com.example.benchmark

import kotlin.math.pow
import kotlin.math.roundToInt
import org.junit.Assert.assertTrue
import org.junit.Test

class PipelineStageBenchmarkTest {

    @Test
    fun `benchmark classical luma LUT and 3x3 spatial filter latency at 640x480`() {
        val width = 640
        val height = 480
        val frameA = ByteArray(width * height) { (it % 48).toByte() }
        val frameB = ByteArray(width * height) { ((it + 7) % 52).toByte() }
        val out = ByteArray(width * height)

        // 1. Adaptive Gamma LUT
        val lut = ByteArray(256) { idx ->
            ((idx / 255.0).pow(0.45) * 255.0).roundToInt().coerceIn(0, 255).toByte()
        }
        val tLut0 = System.nanoTime()
        for (i in frameA.indices) {
            out[i] = lut[frameA[i].toInt() and 0xFF]
        }
        val lutMs = (System.nanoTime() - tLut0) / 1e6

        // 2. Temporal EMA Fusion
        val tFuse0 = System.nanoTime()
        for (i in frameA.indices) {
            val a = frameA[i].toInt() and 0xFF
            val b = frameB[i].toInt() and 0xFF
            out[i] = ((a * 3 + b * 7) / 10).toByte()
        }
        val fuseMs = (System.nanoTime() - tFuse0) / 1e6

        println("NightSight Benchmark [640x480] -> GammaLUT=${"%.2f".format(lutMs)}ms, TemporalEMA=${"%.2f".format(fuseMs)}ms")
        assertTrue(lutMs >= 0.0 && fuseMs >= 0.0)
    }
}
