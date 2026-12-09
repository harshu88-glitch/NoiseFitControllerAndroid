package com.noisefit.halo.controller.domain.watchface

/**
 * Pure JVM RGB565 encoder/decoder for 480x480 NoiseFit Halo watch faces (460,800 bytes).
 */
object Rgb565Encoder {

    const val WIDTH = 480
    const val HEIGHT = 480
    const val EXPECTED_BYTES = WIDTH * HEIGHT * 2 // 460,800

    /**
     * Byte order toggle: true = Big-Endian (MSB first), false = Little-Endian (LSB first).
     * Flip this single constant if T2 calibration shows Red and Blue swapped.
     */
    const val BIG_ENDIAN: Boolean = false

    fun argbPixelToRgb565(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val r5 = (r * 31 + 127) / 255
        val g6 = (g * 63 + 127) / 255
        val b5 = (b * 31 + 127) / 255
        return (r5 shl 11) or (g6 shl 5) or b5
    }

    fun rgb565ToArgbPixel(rgb565: Int): Int {
        val r5 = (rgb565 ushr 11) and 0x1F
        val g6 = (rgb565 ushr 5) and 0x3F
        val b5 = rgb565 and 0x1F
        val r = (r5 * 255 + 15) / 31
        val g = (g6 * 255 + 31) / 63
        val b = (b5 * 255 + 15) / 31
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun encodeArgbArray(argbPixels: IntArray, bigEndian: Boolean = BIG_ENDIAN): ByteArray {
        require(argbPixels.size == WIDTH * HEIGHT) {
            "Expected ${WIDTH * HEIGHT} pixels, got ${argbPixels.size}"
        }
        val out = ByteArray(EXPECTED_BYTES)
        var j = 0
        for (i in argbPixels.indices) {
            val p = argbPixelToRgb565(argbPixels[i])
            if (bigEndian) {
                out[j++] = ((p ushr 8) and 0xFF).toByte()
                out[j++] = (p and 0xFF).toByte()
            } else {
                out[j++] = (p and 0xFF).toByte()
                out[j++] = ((p ushr 8) and 0xFF).toByte()
            }
        }
        return out
    }

    fun decodeToArgbArray(rgb565Bytes: ByteArray, bigEndian: Boolean = BIG_ENDIAN): IntArray {
        require(rgb565Bytes.size == EXPECTED_BYTES) {
            "Expected $EXPECTED_BYTES bytes, got ${rgb565Bytes.size}"
        }
        val out = IntArray(WIDTH * HEIGHT)
        var j = 0
        for (i in out.indices) {
            val b0 = rgb565Bytes[j++].toInt() and 0xFF
            val b1 = rgb565Bytes[j++].toInt() and 0xFF
            val p = if (bigEndian) (b0 shl 8) or b1 else (b1 shl 8) or b0
            out[i] = rgb565ToArgbPixel(p)
        }
        return out
    }
}
