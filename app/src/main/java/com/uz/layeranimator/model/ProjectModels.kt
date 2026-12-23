package com.uz.layeranimator.model

import java.util.UUID

data class VideoProject(
    val id: String = UUID.randomUUID().toString(),
    var name: String = "Yangi loyiha",
    val createdAt: Long = System.currentTimeMillis(),
    val layers: MutableList<LayerTrack> = mutableListOf(
        LayerTrack(layerIndex = 0),
        LayerTrack(layerIndex = 1),
        LayerTrack(layerIndex = 2)
    )
)

data class LayerTrack(
    val layerIndex: Int,
    val clips: MutableList<VideoClip> = mutableListOf()
)

data class VideoClip(
    val id: String = UUID.randomUUID().toString(),
    val videoUri: String,
    // Bo'lak ilk bor qaysi lentaga qo'shilganini eslab qoladi (rangi hech qachon o'zgarmaydi)
    val originLayerIndex: Int = 0,
    var sourceStartMs: Long = 0L,
    var sourceEndMs: Long = 15000L,
    var timelineStartMs: Long = 0L,
    var speed: Float = 1.0f,
    var startTransform: ClipTransform = ClipTransform(),
    var endTransform: ClipTransform = ClipTransform(),
    val removedColors: MutableList<Int> = mutableListOf(),
    var colorTolerance: Float = 0.15f,
    var cropBounds: CropBounds = CropBounds()
) {
    val timelineDurationMs: Long
        get() = ((sourceEndMs - sourceStartMs) / speed).toLong().coerceAtLeast(100L)

    val timelineEndMs: Long
        get() = timelineStartMs + timelineDurationMs
}

data class ClipTransform(
    var offsetX: Float = 0f,
    var offsetY: Float = 0f,
    var scale: Float = 1f,
    var rotation: Float = 0f
)

data class CropBounds(
    var left: Float = 0f,
    var top: Float = 0f,
    var right: Float = 1f,
    var bottom: Float = 1f
)
