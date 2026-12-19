package com.plotter.app.ui.features.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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

class AndroidImageLuminanceLoader(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : LuminanceImageLoader {
    private val appContext = context.applicationContext

    override suspend fun load(uriString: String, maxDimPx: Int): LoadedLuminanceImage? = withContext(ioDispatcher) {
        try {
            val uri = Uri.parse(uriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            } ?: return@withContext null

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            var sample = 1
            while ((bounds.outWidth / sample) > maxDimPx * 2 || (bounds.outHeight / sample) > maxDimPx * 2) {
                sample *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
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

    private fun scaleToMax(src: Bitmap, maxDimPx: Int): Bitmap {
        val largest = maxOf(src.width, src.height)
        if (largest <= maxDimPx) return src
        val ratio = maxDimPx.toFloat() / largest.toFloat()
        val nw = (src.width * ratio).toInt().coerceAtLeast(1)
        val nh = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, nw, nh, true)
    }
}