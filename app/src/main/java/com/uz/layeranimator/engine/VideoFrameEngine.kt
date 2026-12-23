package com.uz.layeranimator.engine

import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import com.uz.layeranimator.model.ClipTransform
import com.uz.layeranimator.model.VideoClip
import com.uz.layeranimator.model.VideoProject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt

object VideoFrameEngine {

    // 80 MB gacha kadrlarni tezkor RAM xotirada saqlovchi kesh
    private val frameCache = object : LruCache<String, Bitmap>(80 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val durationCache = ConcurrentHashMap<String, Long>()

    // Har bir video URI uchun ALOHIDA retriever saqlanadi — shunda 3 ta qatlam bir-biriga xalaqit bermaydi!
    private val retrieverPool = ConcurrentHashMap<String, MediaMetadataRetriever>()

    fun clearCache() {
        frameCache.evictAll()
    }

    fun getVideoDurationMs(context: Context, uriString: String): Long {
        durationCache[uriString]?.let { return it }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uriString))
            val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val dur = durationStr?.toLongOrNull() ?: 15000L
            durationCache[uriString] = dur
            dur
        } catch (e: Exception) {
            15000L
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun getRetrieverForUri(context: Context, uriString: String): MediaMetadataRetriever? {
        retrieverPool[uriString]?.let { return it }
        return try {
            val r = MediaMetadataRetriever()
            r.setDataSource(context, Uri.parse(uriString))
            retrieverPool[uriString] = r
            r
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Har bir 66ms (~15 FPS) qadam uchun haqiqiy video kadrini oladi va keshlaydi.
     * OPTION_CLOSEST ishlatilgani sababli video 3-4 FPS bo'lib qotib qolmaydi, silliq ijro etiladi.
     */
    fun extractRawClipFrame(
        context: Context,
        clip: VideoClip,
        currentTimelineMs: Long,
        targetSize: Int = 360
    ): Bitmap? {
        val elapsedInTimeline = (currentTimelineMs - clip.timelineStartMs).coerceAtLeast(0L)
        val rawSourceMs = (clip.sourceStartMs + (elapsedInTimeline * clip.speed).toLong())
            .coerceIn(clip.sourceStartMs, clip.sourceEndMs)

        // 65ms (~15 FPS) qadamga yaxlitlash
        val quantizedSourceMs = (rawSourceMs / 65L) * 65L
        val cacheKey = "${clip.videoUri}_${quantizedSourceMs}_$targetSize"

        frameCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return cached
        }

        val retriever = getRetrieverForUri(context, clip.videoUri) ?: return null
        return synchronized(retriever) {
            // Ikkinchi marta keshni tekshiramiz (boshqa oqim yuklab ulgurgan bo'lishi mumkin)
            frameCache.get(cacheKey)?.let { cached ->
                if (!cached.isRecycled) return@synchronized cached
            }
            try {
                val rawBitmap = retriever.getFrameAtTime(
                    quantizedSourceMs * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST
                ) ?: return@synchronized null

                val scaled = scaleBitmapKeepRatio(rawBitmap, targetSize)
                if (scaled != rawBitmap && !rawBitmap.isRecycled) {
                    rawBitmap.recycle()
                }
                frameCache.put(cacheKey, scaled)
                scaled
            } catch (e: Exception) {
                null
            }
        }
    }
        /**
     * 3 ta qatlamning barchasini (0 -> eng tagi, 1 -> o'rta, 2 -> eng usti) birlashtiradi.
     * Endi 3-qatlam (eng ustki) ham boshqa qatlamlar bilan bir vaqtda to'liq ijro etiladi!
     */
    fun renderCompositeFrame(
        context: Context,
        project: VideoProject,
        currentTimelineMs: Long,
        canvasSize: Int = 360
    ): Bitmap {
        val output = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.BLACK)

        for (layerIndex in 0..2) {
            val layer = project.layers.getOrNull(layerIndex) ?: continue
            val activeClip = layer.clips.find { clip ->
                currentTimelineMs >= clip.timelineStartMs && currentTimelineMs <= clip.timelineEndMs
            } ?: continue

            val rawFrame = extractRawClipFrame(context, activeClip, currentTimelineMs, canvasSize)
                ?: continue

            val croppedFrame = applyCrop(rawFrame, activeClip)

            val keyedFrame = if (activeClip.removedColors.isNotEmpty()) {
                applyMultiColorRemoval(croppedFrame, activeClip.removedColors, activeClip.colorTolerance)
            } else {
                croppedFrame
            }

            val progress = if (activeClip.timelineDurationMs > 0L) {
                ((currentTimelineMs - activeClip.timelineStartMs).toFloat() / activeClip.timelineDurationMs.toFloat())
                    .coerceIn(0f, 1f)
            } else {
                0f
            }
            val currentTransform = interpolateTransform(
                activeClip.startTransform,
                activeClip.endTransform,
                progress
            )

            drawTransformedBitmap(canvas, keyedFrame, currentTransform, canvasSize)
        }

        return output
    }

    fun applyCrop(source: Bitmap, clip: VideoClip): Bitmap {
        val bounds = clip.cropBounds
        val leftPx = (source.width * bounds.left.coerceIn(0f, 0.45f)).toInt()
        val topPx = (source.height * bounds.top.coerceIn(0f, 0.45f)).toInt()
        val rightPx = (source.width * bounds.right.coerceIn(0.55f, 1f)).toInt()
        val bottomPx = (source.height * bounds.bottom.coerceIn(0.55f, 1f)).toInt()

        val cropW = (rightPx - leftPx).coerceAtLeast(10)
        val cropH = (bottomPx - topPx).coerceAtLeast(10)

        if (leftPx == 0 && topPx == 0 && cropW == source.width && cropH == source.height) {
            return source
        }
        return Bitmap.createBitmap(source, leftPx, topPx, cropW, cropH)
    }

    fun applyMultiColorRemoval(
        source: Bitmap,
        colorsToRemove: List<Int>,
        tolerance: Float = 0.06f
    ): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        val effectiveTolerance = tolerance.coerceIn(0.02f, 0.12f)
        val maxDistance = 441.67f * effectiveTolerance

        for (i in pixels.indices) {
            val pixel = pixels[i]
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)

            var shouldRemove = false
            for (targetColor in colorsToRemove) {
                val dr = (r - Color.red(targetColor)).toFloat()
                val dg = (g - Color.green(targetColor)).toFloat()
                val db = (b - Color.blue(targetColor)).toFloat()
                val distance = sqrt(dr * dr + dg * dg + db * db)

                if (distance <= maxDistance) {
                    shouldRemove = true
                    break
                }
            }

            if (shouldRemove) {
                pixels[i] = Color.TRANSPARENT
            }
        }

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }

    fun interpolateTransform(start: ClipTransform, end: ClipTransform, t: Float): ClipTransform {
        return ClipTransform(
            offsetX = start.offsetX + (end.offsetX - start.offsetX) * t,
            offsetY = start.offsetY + (end.offsetY - start.offsetY) * t,
            scale = start.scale + (end.scale - start.scale) * t,
            rotation = start.rotation + (end.rotation - start.rotation) * t
        )
    }

    private fun drawTransformedBitmap(
        canvas: Canvas,
        bitmap: Bitmap,
        transform: ClipTransform,
        canvasSize: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val matrix = Matrix()

        val centerX = bitmap.width / 2f
        val centerY = bitmap.height / 2f

        matrix.postTranslate(-centerX, -centerY)
        matrix.postScale(transform.scale, transform.scale)
        matrix.postRotate(transform.rotation)
        matrix.postTranslate(
            (canvasSize / 2f) + (transform.offsetX * canvasSize),
            (canvasSize / 2f) + (transform.offsetY * canvasSize)
        )

        canvas.drawBitmap(bitmap, matrix, paint)
    }

    private fun scaleBitmapKeepRatio(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val ratio = minOf(
            maxDimension.toFloat() / bitmap.width,
            maxDimension.toFloat() / bitmap.height
        )
        if (ratio >= 1f) return bitmap
        val newW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }
}
