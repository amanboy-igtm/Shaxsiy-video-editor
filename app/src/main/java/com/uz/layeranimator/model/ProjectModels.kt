package com.uz.layeranimator.model

import java.util.UUID

data class VideoProject(
    val id: String = UUID.randomUUID().toString(),
    var name: String = "Yangi loyiha",
    val createdAt: Long = System.currentTimeMillis(),
    // 0 -> Eng tagidagi qatlam (masalan, daraxt)
    // 1 -> O'rtadagi qatlam (masalan, odam)
    // 2 -> Eng ustdagi qatlam (masalan, mushuk)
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
    // Asl videoning qaysi millisekundidan boshlab qaysi millisekundigacha olingani
    var sourceStartMs: Long = 0L,
    var sourceEndMs: Long = 15000L,
    // Lentadagi (timeline) joylashuv vaqti (millisekundda)
    var timelineStartMs: Long = 0L,
    // 4-tugma: Tezlik (0.1x dan 5.0x gacha)
    var speed: Float = 1.0f,
    // 1-tugma: Boshlang'ich va oxirgi holat (Keyframe transformatsiya)
    var startTransform: ClipTransform = ClipTransform(),
    var endTransform: ClipTransform = ClipTransform(),
    // 2-tugma: O'chiriladigan ranglar ro'yxati (ARGB Int formatida, xohlagancha ko'p)
    val removedColors: MutableList<Int> = mutableListOf(),
    var colorTolerance: Float = 0.15f,
    // 3-tugma: Chetlardan qirqish (0.0f dan 0.45f gacha foizda)
    var cropBounds: CropBounds = CropBounds()
) {
    // Tezlik hisobga olingan holda lentada egallaydigan haqiqiy davomiyligi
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
