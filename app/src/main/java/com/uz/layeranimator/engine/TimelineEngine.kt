package com.uz.layeranimator.engine

import com.uz.layeranimator.model.ClipTransform
import com.uz.layeranimator.model.CropBounds
import com.uz.layeranimator.model.VideoClip
import com.uz.layeranimator.model.VideoProject
import java.util.UUID
import kotlin.math.roundToLong

object TimelineEngine {

    // 1 soniya = 1000 ms, o'ndan bir qismi (0.1s) = 100 ms
    const val TENTH_SECOND_MS = 100L
    const val ONE_SECOND_MS = 1000L

    /**
     * Har bir lentadagi qizil chiziqcha pozitsiyasini 0.1 soniya (100 ms) aniqlikda yaxlitlaydi.
     */
    fun snapToTenthSecond(timeMs: Long): Long {
        if (timeMs <= 0L) return 0L
        return ((timeMs.toDouble() / TENTH_SECOND_MS).roundToLong() * TENTH_SECOND_MS)
    }

    /**
     * Vaqtni "soniya.o'ndan_bir" ko'rinishida formatlaydi (masalan: 3.4s).
     */
    fun formatPreciseTime(timeMs: Long): String {
        val totalTenths = (timeMs / TENTH_SECOND_MS)
        val seconds = totalTenths / 10
        val tenths = totalTenths % 10
        return "${seconds}.${tenths}s"
    }

    /**
     * Tanlangan lentadagi (layerIndex) aynan o'sha lentaga tegishli qizil chiziqcha (layerRedLineMs)
     * turgan joydan bo'lakni ikkiga bo'ladi (0.1 soniya aniqlikda).
     */
    fun splitClipAtLayerRedLine(
        project: VideoProject,
        layerIndex: Int,
        layerRedLineMs: Long
    ): Boolean {
        val layer = project.layers.getOrNull(layerIndex) ?: return false
        val exactSplitMs = snapToTenthSecond(layerRedLineMs)

        // Aynan shu lentada qizil chiziqcha ustida turgan bo'lakni topamiz
        val index = layer.clips.indexOfFirst { clip ->
            exactSplitMs > clip.timelineStartMs + TENTH_SECOND_MS &&
            exactSplitMs < clip.timelineEndMs - TENTH_SECOND_MS
        }
        if (index == -1) return false

        val clip = layer.clips[index]
        val firstPartTimelineDuration = exactSplitMs - clip.timelineStartMs
        val sourceSplitOffset = (firstPartTimelineDuration * clip.speed).toLong()
        val splitSourceMs = (clip.sourceStartMs + sourceSplitOffset)
            .coerceIn(clip.sourceStartMs + 50L, clip.sourceEndMs - 50L)

        val firstHalf = clip.copy(
            id = UUID.randomUUID().toString(),
            sourceEndMs = splitSourceMs
        )

        val secondHalf = clip.copy(
            id = UUID.randomUUID().toString(),
            sourceStartMs = splitSourceMs,
            timelineStartMs = exactSplitMs,
            removedColors = clip.removedColors.toMutableList(),
            startTransform = clip.startTransform.copy(),
            endTransform = clip.endTransform.copy(),
            cropBounds = clip.cropBounds.copy()
        )

        layer.clips.removeAt(index)
        layer.clips.add(index, firstHalf)
        layer.clips.add(index + 1, secondHalf)
        return true
    }

    /**
     * Bo'lakni bir lentadan (fromLayerIndex) boshqa lentaga (toLayerIndex) ko'chirish.
     * Agar yangi lentada o'sha vaqtda boshqa bo'lak turgan bo'lsa:
     * 1) Yangi lentadagi bo'lak ko'chib kelgan bo'lak boshlanadigan joygacha davom etadi;
     * 2) O'sha joyda ikkiga bo'linadi;
     * 3) Bo'lingan ikkinchi qism ko'chib kelgan bo'lakning eski lentasidagi bo'sh qolgan joyiga o'tadi.
     */
    fun moveClipBetweenLayers(
        project: VideoProject,
        fromLayerIndex: Int,
        toLayerIndex: Int,
        clipId: String
    ): Boolean {
        if (fromLayerIndex == toLayerIndex) return false
        val sourceLayer = project.layers.getOrNull(fromLayerIndex) ?: return false
        val targetLayer = project.layers.getOrNull(toLayerIndex) ?: return false

        val movingClip = sourceLayer.clips.find { it.id == clipId } ?: return false
        val moveStart = movingClip.timelineStartMs
        val moveEnd = movingClip.timelineEndMs

        // Eski lentadan olib tashlaymiz (bo'sh joy hosil bo'ladi)
        sourceLayer.clips.remove(movingClip)

        // Yangi lentada kesishib qoladigan bo'laklarni tekshiramiz
        val overlappingClips = targetLayer.clips.filter { targetClip ->
            targetClip.timelineStartMs < moveEnd && targetClip.timelineEndMs > moveStart
        }.sortedBy { it.timelineStartMs }

        for (targetClip in overlappingClips) {
            targetLayer.clips.remove(targetClip)

            if (targetClip.timelineStartMs < moveStart) {
                // Target bo'lak ko'chib kelgan bo'lak boshlanadigan joygacha davom etadi
                val keepTimelineDuration = moveStart - targetClip.timelineStartMs
                val keepSourceDuration = (keepTimelineDuration * targetClip.speed).toLong()
                val splitSourceMs = (targetClip.sourceStartMs + keepSourceDuration)
                    .coerceIn(targetClip.sourceStartMs + 50L, targetClip.sourceEndMs)

                // 1-qism yangi lentada qoladi
                val leftPart = targetClip.copy(
                    id = UUID.randomUUID().toString(),
                    sourceEndMs = splitSourceMs,
                    removedColors = targetClip.removedColors.toMutableList(),
                    startTransform = targetClip.startTransform.copy(),
                    endTransform = targetClip.endTransform.copy(),
                    cropBounds = targetClip.cropBounds.copy()
                )
                targetLayer.clips.add(leftPart)

                // 2-qism ko'chib kelgan bo'lakning eski lentasidagi bo'sh joyga o'tadi
                if (splitSourceMs < targetClip.sourceEndMs - 50L) {
                    val rightPart = targetClip.copy(
                        id = UUID.randomUUID().toString(),
                        sourceStartMs = splitSourceMs,
                        timelineStartMs = moveStart,
                        removedColors = targetClip.removedColors.toMutableList(),
                        startTransform = targetClip.startTransform.copy(),
                        endTransform = targetClip.endTransform.copy(),
                        cropBounds = targetClip.cropBounds.copy()
                    )
                    sourceLayer.clips.add(rightPart)
                }
            } else {
                // Agar target bo'lak aynan moveStart yoki undan keyin boshlansa,
                // to'liq eski lentadagi bo'sh joyga o'tadi
                val movedBackClip = targetClip.copy(
                    id = UUID.randomUUID().toString(),
                    removedColors = targetClip.removedColors.toMutableList(),
                    startTransform = targetClip.startTransform.copy(),
                    endTransform = targetClip.endTransform.copy(),
                    cropBounds = targetClip.cropBounds.copy()
                )
                sourceLayer.clips.add(movedBackClip)
            }
        }

        // Ko'chirilayotgan bo'lakni yangi lentaga qo'shamiz
        targetLayer.clips.add(movingClip)

        // Har ikkala lentani vaqt bo'yicha tartiblaymiz
        sourceLayer.clips.sortBy { it.timelineStartMs }
        targetLayer.clips.sortBy { it.timelineStartMs }
        return true
    }

    /**
     * Lentaga yangi 15 soniyalik (yoki videoning haqiqiy davomiyligicha) bo'lak qo'shadi.
     */
    fun addClipToLayer(
        project: VideoProject,
        layerIndex: Int,
        videoUri: String,
        videoDurationMs: Long
    ): VideoClip? {
        val layer = project.layers.getOrNull(layerIndex) ?: return null
        val startAtMs = layer.clips.maxOfOrNull { it.timelineEndMs } ?: 0L
        val clippedDuration = snapToTenthSecond(videoDurationMs.coerceIn(500L, 15000L))

        val newClip = VideoClip(
            videoUri = videoUri,
            sourceStartMs = 0L,
            sourceEndMs = clippedDuration,
            timelineStartMs = startAtMs,
            speed = 1.0f,
            startTransform = ClipTransform(),
            endTransform = ClipTransform(),
            cropBounds = CropBounds()
        )
        layer.clips.add(newClip)
        return newClip
    }

    /**
     * Loyihadagi barcha lentalarning umumiy maksimal davomiyligini (kamida 15 soniya) qaytaradi.
     */
    fun getTotalProjectDurationMs(project: VideoProject): Long {
        val maxEnd = project.layers.flatMap { it.clips }.maxOfOrNull { it.timelineEndMs } ?: 0L
        return maxEnd.coerceAtLeast(15000L)
    }
}
