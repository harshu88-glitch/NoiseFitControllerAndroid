package com.noisefit.halo.controller.domain.watchface

import android.content.Context
import android.graphics.*
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

object WatchFaceImagePipeline {

    suspend fun processUri(
        context: Context,
        uri: Uri,
        settings: WatchFaceEditorSettings
    ): EncodedWatchFace = withContext(Dispatchers.Default) {
        val decoded = decodeSampledBitmap(context, uri, 960)
            ?: error("Unable to decode image from URI")
        val rotated = applyExifAndUserRotation(context, uri, decoded, settings.rotationDegrees)
        if (rotated !== decoded) decoded.recycle()

        val cropped = centerSquareCropAndScale(rotated, settings.zoom)
        if (cropped !== rotated) rotated.recycle()

        val adjusted = applyColorAndScrim(cropped, settings)
        if (adjusted !== cropped) cropped.recycle()

        val pixels = IntArray(Rgb565Encoder.WIDTH * Rgb565Encoder.HEIGHT)
        adjusted.getPixels(pixels, 0, Rgb565Encoder.WIDTH, 0, 0, Rgb565Encoder.WIDTH, Rgb565Encoder.HEIGHT)
        adjusted.recycle()

        val rgb565 = Rgb565Encoder.encodeArgbArray(pixels)
        val previewArgb = Rgb565Encoder.decodeToArgbArray(rgb565)
        EncodedWatchFace(rgb565Bytes = rgb565, previewArgb = previewArgb)
    }

    private fun decodeSampledBitmap(context: Context, uri: Uri, reqSize: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var inSample = 1
        val minDim = min(opts.outWidth, opts.outHeight)
        while (minDim / inSample > reqSize * 2) inSample *= 2

        val loadOpts = BitmapFactory.Options().apply {
            inSampleSize = inSample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, loadOpts)
        }
    }

    private fun applyExifAndUserRotation(
        context: Context,
        uri: Uri,
        src: Bitmap,
        userDeg: Float
    ): Bitmap {
        var exifDeg = 0f
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            exifDeg = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
        val total = (exifDeg + userDeg) % 360f
        if (total == 0f) return src
        val m = Matrix().apply { postRotate(total) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    private fun centerSquareCropAndScale(src: Bitmap, zoom: Float): Bitmap {
        val side = (min(src.width, src.height) / zoom.coerceIn(1f, 4f)).toInt().coerceAtLeast(1)
        val left = max(0, (src.width - side) / 2)
        val top = max(0, (src.height - side) / 2)
        val out = Bitmap.createBitmap(Rgb565Encoder.WIDTH, Rgb565Encoder.HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(
            src,
            Rect(left, top, left + side, top + side),
            Rect(0, 0, Rgb565Encoder.WIDTH, Rgb565Encoder.HEIGHT),
            paint
        )
        return out
    }

    private fun applyColorAndScrim(src: Bitmap, s: WatchFaceEditorSettings): Bitmap {
        val out = Bitmap.createBitmap(Rgb565Encoder.WIDTH, Rgb565Encoder.HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cm = ColorMatrix()
        if (s.grayscale) {
            cm.setSaturation(0f)
        } else {
            cm.setSaturation(s.saturation)
        }
        val c = s.contrast
        val b = s.brightness * 255f
        val t = (1f - c) / 2f * 255f + b
        cm.postConcat(ColorMatrix(floatArrayOf(
            c, 0f, 0f, 0f, t,
            0f, c, 0f, 0f, t,
            0f, 0f, c, 0f, t,
            0f, 0f, 0f, 1f, 0f
        )))
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        canvas.drawBitmap(src, 0f, 0f, paint)

        if (s.scrimRegion != ScrimRegion.OFF && s.scrimOpacity > 0f) {
            val alpha = (s.scrimOpacity.coerceIn(0f, 1f) * 255).toInt()
            val scrimPaint = Paint().apply { color = Color.argb(alpha, 0, 0, 0) }
            val rect = when (s.scrimRegion) {
                ScrimRegion.TOP -> RectF(0f, 0f, 480f, 160f)
                ScrimRegion.CENTRE -> RectF(0f, 160f, 480f, 320f)
                ScrimRegion.BOTTOM -> RectF(0f, 320f, 480f, 480f)
                ScrimRegion.OFF -> RectF()
            }
            canvas.drawRect(rect, scrimPaint)
        }
        return out
    }

    /**
     * Calibration images T1..T5 for physical watch verification.
     */
    fun generateCalibration(id: String): EncodedWatchFace {
        val pixels = IntArray(Rgb565Encoder.WIDTH * Rgb565Encoder.HEIGHT)
        val w = Rgb565Encoder.WIDTH
        val h = Rgb565Encoder.HEIGHT
        for (y in 0 until h) {
            for (x in 0 until w) {
                val color = when (id) {
                    "T1" -> if (x < 10 || x >= w - 10 || y < 10 || y >= h - 10) Color.WHITE else Color.BLACK
                    "T2" -> when {
                        x < w / 2 && y < h / 2 -> Color.RED
                        x >= w / 2 && y < h / 2 -> Color.GREEN
                        x < w / 2 && y >= h / 2 -> Color.BLUE
                        else -> Color.WHITE
                    }
                    "T3" -> {
                        val v = (x * 255) / (w - 1)
                        Color.rgb(v, v, v)
                    }
                    "T4" -> if (x in 238..241 || y in 238..241) Color.GREEN else Color.BLACK
                    "T5" -> if (y < h / 2) Color.RED else Color.BLUE
                    else -> Color.BLACK
                }
                pixels[y * w + x] = color
            }
        }
        val bytes = Rgb565Encoder.encodeArgbArray(pixels)
        return EncodedWatchFace(bytes, Rgb565Encoder.decodeToArgbArray(bytes))
    }
}
