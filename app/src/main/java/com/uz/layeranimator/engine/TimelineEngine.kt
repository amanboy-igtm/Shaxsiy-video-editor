package com.uz.layeranimator.engine

import com.uz.layeranimator.model.ClipTransform
import com.uz.layeranimator.model.CropBounds
import com.uz.layeranimator.model.VideoClip
import com.uz.layeranimator.model.VideoProject
import java.util.UUID
import kotlin.math.roundToLong

object TimelineEngine {

    const val TENTH_SECOND_MS = 100L
    const val ONE_SECOND_MS = 1000L

    fun snapToTenthSecond(timeMs: Long): Long {
        if (timeMs <= 0L) return 0L
        return ((timeMs.toDouble() / TENTH_SECOND_MS).roundToLong() * TENTH_SECOND_MS)
    }

    fun formatPreciseTime(timeMs: Long): String {
        val totalTenths = (timeMs / TENTH_SECOND_MS)
        val seconds = totalTenths / 10
        val tenths = totalTenths % 10
        return "${seconds}.${tenths}s"
    }

    fun splitClipAtLayerRedLine(
        project: VideoProject,
        layerIndex: Int,
        layerRedLineMs: Long
    ): Boolean {
        val layer = project.layers.getOrNull(layerIndex) ?: return false
        val exactSplitMs = snapToTenthSecond(layerRedLineMs)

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

        sourceLayer.clips.remove(movingClip)

        val overlappingClips = targetLayer.clips.filter { targetClip ->
            targetClip.timelineStartMs < moveEnd && targetClip.timelineEndMs > moveStart
        }.sortedBy { it.timelineStartMs }

        for (targetClip in overlappingClips) {
            targetLayer.clips.remove(targetClip)

            if (targetClip.timelineStartMs < moveStart) {
                val keepTimelineDuration = moveStart - targetClip.timelineStartMs
                val keepSourceDuration = (keepTimelineDuration * targetClip.speed).toLong()
                val splitSourceMs = (targetClip.sourceStartMs + keepSourceDuration)
                    .coerceIn(targetClip.sourceStartMs + 50L, targetClip.sourceEndMs)

                val leftPart = targetClip.copy(
                    id = UUID.randomUUID().toString(),
                    sourceEndMs = splitSourceMs,
                    removedColors = targetClip.removedColors.toMutableList(),
                    startTransform = targetClip.startTransform.copy(),
                    endTransform = targetClip.endTransform.copy(),
                    cropBounds = targetClip.cropBounds.copy()
                )
                targetLayer.clips.add(leftPart)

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

        targetLayer.clips.add(movingClip)
        sourceLayer.clips.sortBy { it.timelineStartMs }
        targetLayer.clips.sortBy { it.timelineStartMs }
        return true
        }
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
            originLayerIndex = layerIndex,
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

    fun getTotalProjectDurationMs(project: VideoProject): Long {
        val maxEnd = project.layers.flatMap { it.clips }.maxOfOrNull { it.timelineEndMs } ?: 0L
        return maxEnd.coerceAtLeast(15000L)
    }
}
