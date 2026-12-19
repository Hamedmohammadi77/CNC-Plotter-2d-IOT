package com.plotter.app.ui.features.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.plotter.engine.LuminanceImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface LuminanceImageLoader {
    suspend fun load(uriString: String, maxDimPx: Int = 256): LoadedLuminanceImage?
}

data class LoadedLuminanceImage(
    val displayName: String,
    val image: LuminanceImage
)

/**
 * Loads user-picked images via zero-permission PickVisualMedia URI.
 * Uses ImageDecoder on API 28+ so EXIF orientation is respected automatically
 * (portrait photos stay upright) with safe BitmapFactory fallback on API 26-27.
 */
class AndroidImageLuminanceLoader(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : LuminanceImageLoader {
    private val appContext = context.applicationContext

    override suspend fun load(uriString: String, maxDimPx: Int): LoadedLuminanceImage? = withContext(ioDispatcher) {
        try {
            val uri = Uri.parse(uriString)
            val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(appContext.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    val w = info.size.width
                    val h = info.size.height
                    val largest = maxOf(w, h)
                    if (largest > maxDimPx) {
                        val ratio = maxDimPx.toFloat() / largest.toFloat()
                        decoder.setTargetSize(
                            (w * ratio).toInt().coerceAtLeast(1),
                            (h * ratio).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                decodeLegacy(uri, maxDimPx)
            } ?: return@withContext null

            val scaled = scaleToMax(decoded, maxDimPx)
            try {
                val w = scaled.width
                val h = scaled.height
                val pixels = IntArray(w * h)
                scaled.getPixels(pixels, 0, w, 0, 0, w, h)
                val label = uri.lastPathSegment?.substringAfterLast('/')?.take(28).orEmpty().ifBlank { "Selected photo" }
                LoadedLuminanceImage(
                    displayName = label,
                    image = LuminanceImage.fromArgbPixels(w, h, pixels).autoContrast()
                )
            } finally {
                if (scaled !== decoded) scaled.recycle()
                decoded.recycle()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeLegacy(uri: Uri, maxDimPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        appContext.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while ((bounds.outWidth / sample) > maxDimPx * 2 || (bounds.outHeight / sample) > maxDimPx * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return appContext.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }

    private fun scaleToMax(src: Bitmap, maxDimPx: Int): Bitmap {
        val largest = maxOf(src.width, src.height)
        if (largest <= maxDimPx) return src
        val ratio = maxDimPx.toFloat() / largest.toFloat()
        val nw = (src.width * ratio).toInt().coerceAtLeast(1)
        val nh = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, nw, nh, true)
    }
}
