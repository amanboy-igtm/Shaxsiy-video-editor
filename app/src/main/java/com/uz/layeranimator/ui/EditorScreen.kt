package com.uz.layeranimator.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.uz.layeranimator.engine.TimelineEngine
import com.uz.layeranimator.engine.VideoFrameEngine
import com.uz.layeranimator.model.VideoClip
import com.uz.layeranimator.model.VideoProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    project: VideoProject,
    onProjectChanged: (VideoProject) -> Unit,
    onBackToProjects: () -> Unit,
    onSaveAndExportToGallery: (VideoProject) -> Unit
) {
    val context = LocalContext.current

    var projectVersion by remember { mutableIntStateOf(0) }
    fun notifyChanged() {
        projectVersion++
        onProjectChanged(project)
    }

    var greenPlayheadMs by remember { mutableLongStateOf(0L) }
    var currentPreviewMs by remember { mutableLongStateOf(0L) }

    val layerRedLinesMs = remember { mutableStateListOf(0L, 0L, 0L) }
    var activeLayerIndex by remember { mutableIntStateOf(0) }

    var selectedClipId by remember { mutableStateOf<String?>(null) }
    var editToolMode by remember { mutableStateOf(EditToolMode.NONE) }

    var isTimelineScrollMode by remember { mutableStateOf(false) }
    val timelineScrollState = rememberScrollState()

    var isPlaying by remember { mutableStateOf(false) }

    var pendingTargetLayer by remember { mutableIntStateOf(0) }
    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val uriStr = uri.toString()
            val durationMs = VideoFrameEngine.getVideoDurationMs(context, uriStr)
            val addedClip = TimelineEngine.addClipToLayer(project, pendingTargetLayer, uriStr, durationMs)
            if (addedClip != null) {
                activeLayerIndex = pendingTargetLayer
                selectedClipId = addedClip.id
                notifyChanged()
            }
        }
    }

    val selectedClip: VideoClip? = remember(projectVersion, selectedClipId) {
        project.layers.flatMap { it.clips }.find { it.id == selectedClipId }
    }
    val selectedClipLayerIndex: Int = remember(projectVersion, selectedClipId) {
        project.layers.indexOfFirst { layer -> layer.clips.any { it.id == selectedClipId } }
    }

    val totalDurationMs = remember(projectVersion) {
        TimelineEngine.getTotalProjectDurationMs(project)
    }
        LaunchedEffect(isPlaying) {
        while (isPlaying) {
            delay(66L)
            val maxEnd = TimelineEngine.getTotalProjectDurationMs(project)
            val nextMs = greenPlayheadMs + 66L
            if (nextMs >= maxEnd) {
                greenPlayheadMs = 0L
                currentPreviewMs = 0L
                isPlaying = false
            } else {
                greenPlayheadMs = nextMs
                currentPreviewMs = nextMs
            }
        }
    }

    var compositeBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(projectVersion, currentPreviewMs) {
        val hasAnyClip = project.layers.any { it.clips.isNotEmpty() }
        if (hasAnyClip) {
            val bmp = withContext(Dispatchers.Default) {
                VideoFrameEngine.renderCompositeFrame(context, project, currentPreviewMs, 360)
            }
            compositeBitmap = bmp
        } else {
            compositeBitmap = null
        }
    }

    Scaffold(
        containerColor = Color(0xFF101010),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = TimelineEngine.formatPreciseTime(currentPreviewMs),
                        color = Color(0xFF00E676),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        isPlaying = false
                        onBackToProjects()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (!isPlaying) {
                            if (greenPlayheadMs >= totalDurationMs - 100L) {
                                greenPlayheadMs = 0L
                            }
                            currentPreviewMs = greenPlayheadMs
                        }
                        isPlaying = !isPlaying
                        editToolMode = EditToolMode.NONE
                    }) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play",
                            tint = Color(0xFF00E676),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Button(
                        onClick = {
                            isPlaying = false
                            onSaveAndExportToGallery(project)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2196F3)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Saqlash", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF1A1A1A))
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            InteractivePreviewSquare(
                compositeBitmap = compositeBitmap,
                selectedClip = selectedClip,
                toolMode = editToolMode,
                onTransformUpdated = { isStart, newTransform ->
                    selectedClip?.let { clip ->
                        if (isStart) {
                            clip.startTransform = newTransform.copy()
                        } else {
                            clip.endTransform = newTransform.copy()
                        }
                        notifyChanged()
                    }
                },
                onConfirmStartKeyframe = {
                    editToolMode = EditToolMode.KEYFRAME_END
                    selectedClip?.let {
                        greenPlayheadMs = it.timelineEndMs
                        currentPreviewMs = it.timelineEndMs
                    }
                    notifyChanged()
                },
                onConfirmEndKeyframe = {
                    editToolMode = EditToolMode.NONE
                    notifyChanged()
                },
                onAddRemovedColor = { colorInt ->
                    selectedClip?.let {
                        it.removedColors.add(colorInt)
                        notifyChanged()
                    }
                },
                onClearRemovedColors = {
                    selectedClip?.let {
                        it.removedColors.clear()
                        notifyChanged()
                    }
                },
                onCropUpdated = { bounds ->
                    selectedClip?.let {
                        it.cropBounds = bounds.copy()
                        notifyChanged()
                    }
                },
                onConfirmCrop = {
                    editToolMode = EditToolMode.NONE
                    notifyChanged()
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(8.dp)
            )
                        BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF181818))
                    .padding(vertical = 4.dp)
            ) {
                val plusButtonsColumnWidth = 46.dp
                val visibleTimelineWidth = (maxWidth - plusButtonsColumnWidth).coerceAtLeast(150.dp)
                val secondWidthDp = visibleTimelineWidth / 15f
                val totalSeconds = ((totalDurationMs / 1000L).toInt() + 1).coerceAtLeast(15)
                val totalTimelineWidthDp = secondWidthDp * totalSeconds

                Row(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .width(visibleTimelineWidth)
                            .horizontalScroll(
                                state = timelineScrollState,
                                enabled = isTimelineScrollMode
                            )
                    ) {
                        Column(modifier = Modifier.width(totalTimelineWidthDp)) {
                            Row(
                                modifier = Modifier
                                    .width(totalTimelineWidthDp)
                                    .height(22.dp)
                                    .background(Color(0xFF222222)),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                for (sec in 0 until totalSeconds) {
                                    Box(
                                        modifier = Modifier
                                            .width(secondWidthDp)
                                            .fillMaxHeight()
                                            .border(0.5.dp, Color(0xFF333333)),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = "${sec + 1}",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(start = 3.dp)
                                        )
                                    }
                                }
                            }

                            val layerLabels = listOf("Tag", "O'rta", "Ust")
                            val layerColors = listOf(Color(0xFF2E7D32), Color(0xFF1565C0), Color(0xFF6A1B9A))

                            for (layerIdx in 0..2) {
                                val layer = project.layers[layerIdx]
                                val redLineMs = layerRedLinesMs[layerIdx]

                                Box(
                                    modifier = Modifier
                                        .width(totalTimelineWidthDp)
                                        .height(44.dp)
                                        .padding(vertical = 2.dp)
                                        .background(
                                            if (activeLayerIndex == layerIdx) Color(0xFF262626) else Color(0xFF1C1C1C)
                                        )
                                        .clickable(enabled = !isTimelineScrollMode) {
                                            activeLayerIndex = layerIdx
                                        }
                                ) {
                                    layer.clips.forEach { clip ->
                                        key(clip.id) {
                                            val startDp = secondWidthDp * (clip.timelineStartMs / 1000f)
                                            val widthDp = (secondWidthDp * (clip.timelineDurationMs / 1000f)).coerceAtLeast(16.dp)
                                            val isClipSelected = clip.id == selectedClipId
                                            val latestClip by rememberUpdatedState(clip)

                                            Box(
                                                modifier = Modifier
                                                    .offset(x = startDp)
                                                    .width(widthDp)
                                                    .fillMaxHeight()
                                                    .padding(vertical = 3.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(layerColors[layerIdx])
                                                    .border(
                                                        width = if (isClipSelected) 2.dp else 1.dp,
                                                        color = if (isClipSelected) Color.Yellow else Color.White.copy(alpha = 0.35f),
                                                        shape = RoundedCornerShape(6.dp)
                                                    )
                                                    .pointerInput(isTimelineScrollMode) {
                                                        if (!isTimelineScrollMode) {
                                                            detectDragGestures { change, dragAmount ->
                                                                change.consume()
                                                                activeLayerIndex = layerIdx
                                                                selectedClipId = latestClip.id
                                                                val pxPerSecond = secondWidthDp.toPx().coerceAtLeast(1f)
                                                                val deltaMs = ((dragAmount.x / pxPerSecond) * 1000f).toLong()
                                                                val newStart = TimelineEngine.snapToTenthSecond(
                                                                    (latestClip.timelineStartMs + deltaMs).coerceAtLeast(0L)
                                                                )
                                                                latestClip.timelineStartMs = newStart
                                                                notifyChanged()
                                                            }
                                                        }
                                                    }
                                                    .clickable(enabled = !isTimelineScrollMode) {
                                                        activeLayerIndex = layerIdx
                                                        selectedClipId = if (isClipSelected) null else clip.id
                                                        editToolMode = EditToolMode.NONE
                                                    }
                                                    .padding(horizontal = 4.dp),
                                                contentAlignment = Alignment.CenterStart
                                            ) {
                                                Text(
                                                    text = "${layerLabels[layerIdx]} (${clip.speed}x)",
                                                    color = Color.White,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                                     val redLineOffsetDp = secondWidthDp * (redLineMs / 1000f)
                                    Box(
                                        modifier = Modifier
                                            .zIndex(5f)
                                            .offset(x = (redLineOffsetDp - 14.dp).coerceAtLeast(0.dp))
                                            .width(28.dp)
                                            .fillMaxHeight()
                                            .pointerInput(layerIdx, isTimelineScrollMode) {
                                                if (!isTimelineScrollMode) {
                                                    detectDragGestures { change, dragAmount ->
                                                        change.consume()
                                                        isPlaying = false
                                                        activeLayerIndex = layerIdx
                                                        val pxPerSecond = secondWidthDp.toPx().coerceAtLeast(1f)
                                                        val deltaMs = ((dragAmount.x / pxPerSecond) * 1000f).toLong()
                                                        val maxMs = TimelineEngine.getTotalProjectDurationMs(project)
                                                        val rawNewMs = (layerRedLinesMs[layerIdx] + deltaMs).coerceIn(0L, maxMs)
                                                        val snapped = TimelineEngine.snapToTenthSecond(rawNewMs)
                                                        layerRedLinesMs[layerIdx] = snapped
                                                        currentPreviewMs = snapped
                                                    }
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val cx = size.width / 2f
                                            drawLine(
                                                color = Color.Red,
                                                start = Offset(cx, 6f),
                                                end = Offset(cx, size.height),
                                                strokeWidth = 3.5f
                                            )
                                            drawCircle(
                                                color = Color.Red,
                                                radius = 6f,
                                                center = Offset(cx, 6f)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        val greenOffsetDp = secondWidthDp * (greenPlayheadMs / 1000f)
                        Box(
                            modifier = Modifier
                                .zIndex(10f)
                                .offset(x = (greenOffsetDp - 16.dp).coerceAtLeast(0.dp))
                                .width(32.dp)
                                .height(154.dp)
                                .pointerInput(isTimelineScrollMode) {
                                    if (!isTimelineScrollMode) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            isPlaying = false
                                            val pxPerSecond = secondWidthDp.toPx().coerceAtLeast(1f)
                                            val deltaMs = ((dragAmount.x / pxPerSecond) * 1000f).toLong()
                                            val maxMs = TimelineEngine.getTotalProjectDurationMs(project)
                                            val rawNewMs = (greenPlayheadMs + deltaMs).coerceIn(0L, maxMs)
                                            val snapped = TimelineEngine.snapToTenthSecond(rawNewMs)
                                            greenPlayheadMs = snapped
                                            currentPreviewMs = snapped
                                        }
                                    }
                                },
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = size.width / 2f
                                drawCircle(
                                    color = Color(0xFF00E676),
                                    radius = 9f,
                                    center = Offset(cx, 10f)
                                )
                                drawLine(
                                    color = Color(0xFF00E676),
                                    start = Offset(cx, 10f),
                                    end = Offset(cx, size.height),
                                    strokeWidth = 4f
                                )
                            }
                        }
                    }
                                        Column(
                        modifier = Modifier
                            .width(plusButtonsColumnWidth)
                            .padding(top = 22.dp),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        for (layerIdx in 0..2) {
                            Box(
                                modifier = Modifier.height(44.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                FilledIconButton(
                                    onClick = {
                                        pendingTargetLayer = layerIdx
                                        videoPickerLauncher.launch("video/*")
                                    },
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF2C2C2C)),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Add",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Surface(
                color = Color(0xFF1A1A1A),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    if (selectedClip != null && editToolMode == EditToolMode.SPEED) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Tezlik: ${String.format("%.1f", selectedClip.speed)}x",
                                color = Color(0xFF4FC3F7),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                modifier = Modifier.width(92.dp)
                            )
                            Slider(
                                value = selectedClip.speed,
                                onValueChange = { newSpeed ->
                                    val rounded = (newSpeed * 10f).roundToInt() / 10f
                                    selectedClip.speed = rounded.coerceIn(0.1f, 5.0f)
                                    notifyChanged()
                                },
                                valueRange = 0.1f..5.0f,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val didSplit = TimelineEngine.splitClipAtLayerRedLine(
                                    project = project,
                                    layerIndex = activeLayerIndex,
                                    layerRedLineMs = layerRedLinesMs[activeLayerIndex]
                                )
                                if (didSplit) {
                                    selectedClipId = null
                                    notifyChanged()
                                }
                            },
                            enabled = !isTimelineScrollMode,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Bo'lish", color = Color.White, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }

                        Button(
                            onClick = {
                                isTimelineScrollMode = !isTimelineScrollMode
                                if (isTimelineScrollMode) {
                                    editToolMode = EditToolMode.NONE
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isTimelineScrollMode) Color(0xFFFF9800) else Color(0xFF333333)
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Swipe, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isTimelineScrollMode) "Aylantirish: ON" else "Aylantirish",
                                color = Color.White,
                                fontSize = 11.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                                                if (selectedClip != null && selectedClipLayerIndex != -1 && !isTimelineScrollMode) {
                            if (selectedClipLayerIndex > 0) {
                                FilledIconButton(
                                    onClick = {
                                        TimelineEngine.moveClipBetweenLayers(
                                            project,
                                            selectedClipLayerIndex,
                                            selectedClipLayerIndex - 1,
                                            selectedClip.id
                                        )
                                        activeLayerIndex = selectedClipLayerIndex - 1
                                        notifyChanged()
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Up")
                                }
                            }
                            if (selectedClipLayerIndex < 2) {
                                FilledIconButton(
                                    onClick = {
                                        TimelineEngine.moveClipBetweenLayers(
                                            project,
                                            selectedClipLayerIndex,
                                            selectedClipLayerIndex + 1,
                                            selectedClip.id
                                        )
                                        activeLayerIndex = selectedClipLayerIndex + 1
                                        notifyChanged()
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Down")
                                }
                            }

                            FilledIconButton(
                                onClick = {
                                    project.layers.getOrNull(selectedClipLayerIndex)?.clips?.removeAll {
                                        it.id == selectedClip.id
                                    }
                                    selectedClipId = null
                                    editToolMode = EditToolMode.NONE
                                    notifyChanged()
                                },
                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFC62828)),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    if (selectedClip != null && !isTimelineScrollMode) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ToolActionChip(
                                label = "1. Holat",
                                isActive = editToolMode == EditToolMode.KEYFRAME_START || editToolMode == EditToolMode.KEYFRAME_END,
                                onClick = {
                                    if (editToolMode == EditToolMode.KEYFRAME_START || editToolMode == EditToolMode.KEYFRAME_END) {
                                        editToolMode = EditToolMode.NONE
                                    } else {
                                        greenPlayheadMs = selectedClip.timelineStartMs
                                        currentPreviewMs = selectedClip.timelineStartMs
                                        editToolMode = EditToolMode.KEYFRAME_START
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ToolActionChip(
                                label = "2. Rang",
                                isActive = editToolMode == EditToolMode.COLOR_ERASE,
                                onClick = {
                                    editToolMode = if (editToolMode == EditToolMode.COLOR_ERASE) EditToolMode.NONE else EditToolMode.COLOR_ERASE
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ToolActionChip(
                                label = "3. Qirqish",
                                isActive = editToolMode == EditToolMode.CROP,
                                onClick = {
                                    editToolMode = if (editToolMode == EditToolMode.CROP) EditToolMode.NONE else EditToolMode.CROP
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ToolActionChip(
                                label = "4. Tezlik",
                                isActive = editToolMode == EditToolMode.SPEED,
                                onClick = {
                                    editToolMode = if (editToolMode == EditToolMode.SPEED) EditToolMode.NONE else EditToolMode.SPEED
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolActionChip(
    label: String,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isActive) Color(0xFF00C853) else Color(0xFF2B2B2B)
        ),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Text(
            text = label,
            color = if (isActive) Color.Black else Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}
