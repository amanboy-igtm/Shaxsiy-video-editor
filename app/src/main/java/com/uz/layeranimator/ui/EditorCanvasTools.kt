package com.uz.layeranimator.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uz.layeranimator.model.ClipTransform
import com.uz.layeranimator.model.CropBounds
import com.uz.layeranimator.model.VideoClip
import kotlin.math.atan2
import kotlin.math.roundToInt

enum class EditToolMode {
    NONE,
    KEYFRAME_START, // 1-tugma: Boshlang'ich holat ramkasi
    KEYFRAME_END,   // 1-tugma: Oxirgi holat ramkasi (boshqa rangda)
    COLOR_ERASE,    // 2-tugma: Nuqta va lupa doirasi bilan rang o'chirish
    CROP,           // 3-tugma: Chetlardan qirqish
    SPEED           // 4-tugma: 0.1x - 5.0x tezlik
}

@Composable
fun InteractivePreviewSquare(
    compositeBitmap: Bitmap?,
    selectedClip: VideoClip?,
    toolMode: EditToolMode,
    onTransformUpdated: (isStart: Boolean, ClipTransform) -> Unit,
    onConfirmStartKeyframe: () -> Unit,
    onConfirmEndKeyframe: () -> Unit,
    onAddRemovedColor: (Int) -> Unit,
    onClearRemovedColors: () -> Unit,
    onCropUpdated: (CropBounds) -> Unit,
    onConfirmCrop: () -> Unit,
    modifier: Modifier = Modifier
) {
    var boxSize by remember { mutableStateOf(IntSize(720, 720)) }

    // 2-tugma (Pipetka nuqtasi) koordinatalari (0f..1f)
    var pickerX by remember(selectedClip?.id, toolMode) { mutableFloatStateOf(0.5f) }
    var pickerY by remember(selectedClip?.id, toolMode) { mutableFloatStateOf(0.5f) }

    // Nuqta ostidagi joriy rangni aniqlash
    val sampledColor: Color = remember(compositeBitmap, pickerX, pickerY) {
        if (compositeBitmap != null && compositeBitmap.width > 0 && compositeBitmap.height > 0) {
            val px = (pickerX * (compositeBitmap.width - 1)).toInt().coerceIn(0, compositeBitmap.width - 1)
            val py = (pickerY * (compositeBitmap.height - 1)).toInt().coerceIn(0, compositeBitmap.height - 1)
            Color(compositeBitmap.getPixel(px, py))
        } else {
            Color.White
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .background(Color.Black)
            .border(1.dp, Color(0xFF333333))
            .onSizeChanged { boxSize = it },
        contentAlignment = Alignment.Center
    ) {
        // Asosiy 3 qatlamli video tasviri
        if (compositeBitmap != null) {
            Image(
                bitmap = compositeBitmap.asImageBitmap(),
                contentDescription = "Video oynasi",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = "Lentalarga '+' orqali video qo'shing",
                color = Color.Gray,
                fontSize = 14.sp
            )
        }

        // 1-TUGMA: BOSH VA OXIRGI HOLAT RAMKASI (Kvadrat, burchakdan kattalashtirish, tepadan aylantirish)
        if (selectedClip != null && (toolMode == EditToolMode.KEYFRAME_START || toolMode == EditToolMode.KEYFRAME_END)) {
            val isStart = toolMode == EditToolMode.KEYFRAME_START
            val currentTransform = if (isStart) selectedClip.startTransform else selectedClip.endTransform
            val frameColor = if (isStart) Color(0xFF00E676) else Color(0xFFFF9100) // Boshida yashil, oxirida to'q sariq ramka

            TransformOverlayBox(
                transform = currentTransform,
                boxSize = boxSize,
                frameColor = frameColor,
                label = if (isStart) "1-HOLAT: BOSHLANG'ICH JOY" else "2-HOLAT: OXIRGI JOY",
                onUpdate = { updated -> onTransformUpdated(isStart, updated) },
                onConfirm = {
                    if (isStart) onConfirmStartKeyframe() else onConfirmEndKeyframe()
                }
            )
        }

        // 2-TUGMA: RANGLARNI O'CHIRISH (Nuqta, tepasida kattaroq doira va "-" tugmasi)
        if (selectedClip != null && toolMode == EditToolMode.COLOR_ERASE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            if (boxSize.width > 0 && boxSize.height > 0) {
                                pickerX = (pickerX + dragAmount.x / boxSize.width).coerceIn(0.02f, 0.98f)
                                pickerY = (pickerY + dragAmount.y / boxSize.height).coerceIn(0.02f, 0.98f)
                            }
                        }
                    }
            ) {
                val dotOffsetX = (pickerX * boxSize.width).roundToInt()
                val dotOffsetY = (pickerY * boxSize.height).roundToInt()

                // Nuqta tepasidagi kattaroq doira (tanlanayotgan rangni ko'rsatadi)
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (dotOffsetX - 55).coerceIn(8, (boxSize.width - 118).coerceAtLeast(8)),
                                y = (dotOffsetY - 140).coerceIn(8, (boxSize.height - 180).coerceAtLeast(8))
                            )
                        }
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(sampledColor)
                        .border(3.dp, Color.White, CircleShape)
                )

                // Qo'l bilan harakatlantiriladigan aniq nuqta
                Box(
                    modifier = Modifier
                        .offset { IntOffset(dotOffsetX - 18, dotOffsetY - 18) }
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color.Transparent)
                        .border(2.5.dp, Color.Red, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                }

                // Pastda "-" tugmasi (bosilganda nuqta turgan joydagi rang o'chiriladi)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { onAddRemovedColor(sampledColor.toArgb()) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Rangni o'chirish", tint = Color.White)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Rangni o'chirish (${selectedClip.removedColors.size})", color = Color.White, fontWeight = FontWeight.Bold)
                    }

                    if (selectedClip.removedColors.isNotEmpty()) {
                        FilledIconButton(
                            onClick = onClearRemovedColors,
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF424242))
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Qaytarish", tint = Color.White)
                        }
                    }
                }
            }
        }

        // 3-TUGMA: CHETLARDAN QIRQISH (To'rtburchak tomonlarini ichkariga siljitish)
        if (selectedClip != null && toolMode == EditToolMode.CROP) {
            CropOverlayBox(
                cropBounds = selectedClip.cropBounds,
                boxSize = boxSize,
                onCropUpdated = onCropUpdated,
                onConfirm = onConfirmCrop
            )
        }
    }
}
@Composable
private fun TransformOverlayBox(
    transform: ClipTransform,
    boxSize: IntSize,
    frameColor: Color,
    label: String,
    onUpdate: (ClipTransform) -> Unit,
    onConfirm: () -> Unit
) {
    val latestTransform by rememberUpdatedState(transform)
    val w = boxSize.width.toFloat().coerceAtLeast(1f)
    val h = boxSize.height.toFloat().coerceAtLeast(1f)

    val centerX = (w / 2f) + (transform.offsetX * w)
    val centerY = (h / 2f) + (transform.offsetY * h)
    val rectHalfSize = (w * 0.35f * transform.scale).coerceIn(40f, w * 0.8f)

    Box(modifier = Modifier.fillMaxSize()) {
        // Kvadrat o'rtasidan ushlab siljitish va ramkani chizish
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val cur = latestTransform
                        onUpdate(
                            cur.copy(
                                offsetX = (cur.offsetX + dragAmount.x / w).coerceIn(-0.85f, 0.85f),
                                offsetY = (cur.offsetY + dragAmount.y / h).coerceIn(-0.85f, 0.85f)
                            )
                        )
                    }
                }
        ) {
            val topLeft = Offset(centerX - rectHalfSize, centerY - rectHalfSize)
            val rectSize = Size(rectHalfSize * 2, rectHalfSize * 2)

            // Asosiy kvadrat
            drawRect(
                color = frameColor,
                topLeft = topLeft,
                size = rectSize,
                style = Stroke(width = 4f)
            )

            // Tepasidagi aylantirish aylanasi
            val rotHandlePos = Offset(centerX, topLeft.y - 45f)
            drawLine(color = frameColor, start = Offset(centerX, topLeft.y), end = rotHandlePos, strokeWidth = 3f)
            drawCircle(color = frameColor, radius = 18f, center = rotHandlePos)

            // Burchakdagi kattalashtirish nuqtasi (pastki o'ng burchak)
            val scaleHandlePos = Offset(topLeft.x + rectSize.width, topLeft.y + rectSize.height)
            drawCircle(color = Color.White, radius = 18f, center = scaleHandlePos)
            drawCircle(color = frameColor, radius = 13f, center = scaleHandlePos)
        }

        // Tepasidagi aylanadan ushlab aylantirish sensori
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = (centerX - 42f).roundToInt(),
                        y = (centerY - rectHalfSize - 90f).roundToInt().coerceAtLeast(0)
                    )
                }
                .size(56.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val cur = latestTransform
                        val angleRad = atan2(change.position.y - 28f, change.position.x - 28f)
                        val deltaDeg = (dragAmount.x * 0.5f) + Math.toDegrees(angleRad.toDouble()).toFloat() * 0.05f
                        onUpdate(cur.copy(rotation = (cur.rotation + deltaDeg) % 360f))
                    }
                }
        )

        // Burchagidan tortib kattalashtirish sensori
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = (centerX + rectHalfSize - 42f).roundToInt().coerceIn(0, boxSize.width - 56),
                        y = (centerY + rectHalfSize - 42f).roundToInt().coerceIn(0, boxSize.height - 56)
                    )
                }
                .size(56.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val cur = latestTransform
                        val scaleDelta = (dragAmount.x + dragAmount.y) / (w * 0.55f)
                        onUpdate(cur.copy(scale = (cur.scale + scaleDelta).coerceIn(0.15f, 3.5f)))
                    }
                }
        )

        // Yuqorida holat nomi va pastda Tasdiqlash tugmasi
        Surface(
            color = frameColor,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
        ) {
            Text(
                text = label,
                color = Color.Black,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        Button(
            onClick = onConfirm,
            colors = ButtonDefaults.buttonColors(containerColor = frameColor),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
        ) {
            Icon(Icons.Default.Check, contentDescription = null, tint = Color.Black)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Tasdiqlash", color = Color.Black, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CropOverlayBox(
    cropBounds: CropBounds,
    boxSize: IntSize,
    onCropUpdated: (CropBounds) -> Unit,
    onConfirm: () -> Unit
) {
    val latestBounds by rememberUpdatedState(cropBounds)
    val w = boxSize.width.toFloat().coerceAtLeast(1f)
    val h = boxSize.height.toFloat().coerceAtLeast(1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val cur = latestBounds
                    val xRatio = change.position.x / w
                    val yRatio = change.position.y / h

                    // Qaysi tomondan ushlanganini aniqlab ichkariga/tashqariga surish
                    when {
                        xRatio < 0.35f -> onCropUpdated(
                            cur.copy(left = (cur.left + dragAmount.x / w).coerceIn(0f, 0.45f))
                        )
                        xRatio > 0.65f -> onCropUpdated(
                            cur.copy(right = (cur.right + dragAmount.x / w).coerceIn(0.55f, 1f))
                        )
                        yRatio < 0.35f -> onCropUpdated(
                            cur.copy(top = (cur.top + dragAmount.y / h).coerceIn(0f, 0.45f))
                        )
                        yRatio > 0.65f -> onCropUpdated(
                            cur.copy(bottom = (cur.bottom + dragAmount.y / h).coerceIn(0.55f, 1f))
                        )
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val leftPx = cropBounds.left * size.width
            val topPx = cropBounds.top * size.height
            val rightPx = cropBounds.right * size.width
            val bottomPx = cropBounds.bottom * size.height

            drawRect(
                color = Color.Cyan,
                topLeft = Offset(leftPx, topPx),
                size = Size(rightPx - leftPx, bottomPx - topPx),
                style = Stroke(width = 4f)
            )
        }

        Button(
            onClick = onConfirm,
            colors = ButtonDefaults.buttonColors(containerColor = Color.Cyan),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
        ) {
            Icon(Icons.Default.Check, contentDescription = null, tint = Color.Black)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Qirqishni tasdiqlash", color = Color.Black, fontWeight = FontWeight.Bold)
        }
    }
}
