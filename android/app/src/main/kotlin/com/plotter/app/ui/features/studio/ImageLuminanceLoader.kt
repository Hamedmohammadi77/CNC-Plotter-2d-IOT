package com.plotter.app.ui.features.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.plotter.engine.LuminanceImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface LuminanceImageLoader {
    suspend fun load(uriString: String, maxDimPx: Int = 1080): LoadedLuminanceImage?
}

data class LoadedLuminanceImage(val displayName: String, val image: LuminanceImage)

class AndroidImageLuminanceLoader(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : LuminanceImageLoader {
    private val appContext = context.applicationContext

    override suspend fun load(uriString: String, maxDimPx: Int): LoadedLuminanceImage? = withContext(ioDispatcher) {
        val safeMax = maxDimPx.coerceIn(64, 1080)
        try {
            val uri = Uri.parse(uriString)
            val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(appContext.contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    val largest = maxOf(info.size.width, info.size.height)
                    if (largest > safeMax) {
                        val ratio = safeMax.toFloat() / largest.toFloat()
                        decoder.setTargetSize((info.size.width * ratio).toInt().coerceAtLeast(1), (info.size.height * ratio).toInt().coerceAtLeast(1))
                    }
                }
            } else {
                decodeLegacy(uri, safeMax)
            } ?: return@withContext null

            val scaled = scaleToMax(decoded, safeMax)
            try {
                val w = scaled.width; val h = scaled.height; val pixels = IntArray(w * h)
                scaled.getPixels(pixels, 0, w, 0, 0, w, h)
                val label = uri.lastPathSegment?.substringAfterLast('/')?.take(28).orEmpty().ifBlank { "Selected photo" }
                LoadedLuminanceImage(label, LuminanceImage.fromArgbPixels(w, h, pixels).autoContrast())
            } finally {
                if (scaled !== decoded) scaled.recycle()
                decoded.recycle()
            }
        } catch (ce: CancellationException) { throw ce } catch (_: Exception) { null }
    }

    private fun decodeLegacy(uri: Uri, maxDimPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while ((bounds.outWidth / sample) > maxDimPx * 2 || (bounds.outHeight / sample) > maxDimPx * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val orientation = runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
                else -> return bmp
            }
        }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        if (rotated !== bmp) bmp.recycle()
        return rotated
    }

    private fun scaleToMax(src: Bitmap, maxDimPx: Int): Bitmap {
        val largest = maxOf(src.width, src.height)
        if (largest <= maxDimPx) return src
        val ratio = maxDimPx.toFloat() / largest.toFloat()
        return Bitmap.createScaledBitmap(src, (src.width * ratio).toInt().coerceAtLeast(1), (src.height * ratio).toInt().coerceAtLeast(1), true)
    }
}