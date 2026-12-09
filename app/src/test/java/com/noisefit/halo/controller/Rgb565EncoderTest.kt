package com.noisefit.halo.controller.domain.watchface

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class Rgb565EncoderTest {

    @Test
    fun `output is exactly 460800 bytes`() {
        val pixels = IntArray(480 * 480) { 0xFF000000.toInt() }
        val bytes = Rgb565Encoder.encodeArgbArray(pixels)
        assertEquals(460_800, bytes.size)
    }

    @Test
    fun `pure colors map to expected RGB565 values`() {
        assertEquals(0xF800, Rgb565Encoder.argbPixelToRgb565(0xFFFF0000.toInt())) // Red
        assertEquals(0x07E0, Rgb565Encoder.argbPixelToRgb565(0xFF00FF00.toInt())) // Green
        assertEquals(0x001F, Rgb565Encoder.argbPixelToRgb565(0xFF0000FF.toInt())) // Blue
        assertEquals(0x0000, Rgb565Encoder.argbPixelToRgb565(0xFF000000.toInt())) // Black
        assertEquals(0xFFFF, Rgb565Encoder.argbPixelToRgb565(0xFFFFFFFF.toInt())) // White
    }

    @Test
    fun `byte order constant flips output`() {
        val pixels = IntArray(480 * 480) { 0xFFFF0000.toInt() } // 0xF800
        val le = Rgb565Encoder.encodeArgbArray(pixels, bigEndian = false)
        val be = Rgb565Encoder.encodeArgbArray(pixels, bigEndian = true)
        assertEquals(0x00.toByte(), le[0])
        assertEquals(0xF8.toByte(), le[1])
        assertEquals(0xF8.toByte(), be[0])
        assertEquals(0x00.toByte(), be[1])
        assertNotEquals(le[0], be[0])
    }

    @Test
    fun `round trip decode preserves primary colors`() {
        val pixels = IntArray(480 * 480) { 0xFFFF0000.toInt() }
        val bytes = Rgb565Encoder.encodeArgbArray(pixels)
        val decoded = Rgb565Encoder.decodeToArgbArray(bytes)
        assertEquals(0xFFFF0000.toInt(), decoded[0])
    }
}
