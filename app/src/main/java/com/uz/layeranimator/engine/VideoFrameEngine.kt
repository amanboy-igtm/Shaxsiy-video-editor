package com.uz.layeranimator.engine

import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.uz.layeranimator.model.ClipTransform
import com.uz.layeranimator.model.VideoClip
import com.uz.layeranimator.model.VideoProject
import kotlin.math.sqrt

object VideoFrameEngine {

    /**
     * Galereyadan tanlangan videoning umumiy davomiyligini (ms) aniqlaydi.
     */
    fun getVideoDurationMs(context: Context, uriString: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uriString))
            val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            durationStr?.toLongOrNull() ?: 15000L
        } catch (e: Exception) {
            15000L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Berilgan video bo'lagidan aynan kerakli vaqtdagi bitta kadrni (Bitmap) ajratib oladi.
     */
    fun extractRawClipFrame(
        context: Context,
        clip: VideoClip,
        currentTimelineMs: Long,
        targetSize: Int = 540
    ): Bitmap? {
        val elapsedInTimeline = (currentTimelineMs - clip.timelineStartMs).coerceAtLeast(0L)
        val sourceTimeMs = (clip.sourceStartMs + (elapsedInTimeline * clip.speed).toLong())
            .coerceIn(clip.sourceStartMs, clip.sourceEndMs)

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(clip.videoUri))
            val rawBitmap = retriever.getFrameAtTime(
                sourceTimeMs * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            ) ?: return null

            scaleBitmapKeepRatio(rawBitmap, targetSize)
        } catch (e: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Loyihaning berilgan vaqt nuqtasidagi (currentTimelineMs) barcha 3 ta qatlamini
     * (0 -> eng pastki, 1 -> o'rta, 2 -> eng ustki) bitta kvadrat kadrga birlashtiradi.
     * Shaffof qilingan ranglar o'rnidan orqadagi qatlamdagi tasvirlar ko'rinib turadi.
     */
    fun renderCompositeFrame(
        context: Context,
        project: VideoProject,
        currentTimelineMs: Long,
        canvasSize: Int = 720
    ): Bitmap {
        val output = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.BLACK)

        // 0-qatlam eng tagida, 1-qatlam o'rtada, 2-qatlam eng ustida chiziladi
        for (layerIndex in 0..2) {
            val layer = project.layers.getOrNull(layerIndex) ?: continue
            val activeClip = layer.clips.find { clip ->
                currentTimelineMs >= clip.timelineStartMs && currentTimelineMs <= clip.timelineEndMs
            } ?: continue

            val rawFrame = extractRawClipFrame(context, activeClip, currentTimelineMs, canvasSize)
                ?: continue

            // 1. Chetlardan qirqish (Crop)
            val croppedFrame = applyCrop(rawFrame, activeClip)

            // 2. Tanlangan keraksiz ranglarni aniq o'chirish (Chroma Key)
            val keyedFrame = if (activeClip.removedColors.isNotEmpty()) {
                applyMultiColorRemoval(croppedFrame, activeClip.removedColors, activeClip.colorTolerance)
            } else {
                croppedFrame
            }

            // 3. Boshlang'ich va oxirgi holat (Keyframe) orasidagi oraliq harakatni hisoblash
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

            // Kadrni kvadrat sahnaga joylashtirish (shaffoflik saqlanadi)
            drawTransformedBitmap(canvas, keyedFrame, currentTransform, canvasSize)
        }

        return output
    }

    /**
     * 3-tugma (Qirqish): Chetlardan belgilangan foiz bo'yicha kadrni kesadi.
     */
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

    /**
     * 2-tugma (Ranglarni o'chirish): Faqat ro'yxatdagi tanlangan ranglarni shaffof qiladi,
     * boshqa ranglarga tegmaydi. Shaffof qilingan joydan orqa qatlam ko'rinadi.
     */
    fun applyMultiColorRemoval(
        source: Bitmap,
        colorsToRemove: List<Int>,
        tolerance: Float = 0.06f
    ): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        // Faqat aynan tanlangan rang va uning video siqilishidagi juda yaqin soyalarini (6%) oladi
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

    /**
     * 1-tugma (Bosh va oxirgi holat): Ijro davomida birinchi joydan ikkinchi joygacha
     * barcha oraliq harakatlarni silliq to'ldiradi.
     */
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
