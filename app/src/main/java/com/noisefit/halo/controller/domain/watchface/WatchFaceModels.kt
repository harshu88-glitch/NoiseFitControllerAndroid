package com.noisefit.halo.controller.domain.watchface

enum class ScrimRegion {
    OFF, TOP, CENTRE, BOTTOM
}

data class WatchFaceEditorSettings(
    val brightness: Float = 0f,     // -0.5f .. +0.5f
    val contrast: Float = 1f,       // 0.5f .. 1.5f
    val saturation: Float = 1f,     // 0f .. 2f
    val grayscale: Boolean = false,
    val scrimRegion: ScrimRegion = ScrimRegion.OFF,
    val scrimOpacity: Float = 0.45f,
    val rotationDegrees: Float = 0f,
    val zoom: Float = 1f
)

data class EncodedWatchFace(
    val rgb565Bytes: ByteArray,
    val previewArgb: IntArray,
    val width: Int = 480,
    val height: Int = 480
) {
    init {
        require(rgb565Bytes.size == width * height * 2) {
            "Expected ${width * height * 2} bytes, got ${rgb565Bytes.size}"
        }
    }
}
