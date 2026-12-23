package com.uz.layeranimator.gl

import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import com.uz.layeranimator.model.VideoProject
import java.nio.IntBuffer
import javax.microedition.khronos.opengles.GL10

@Composable
fun MultiLayerGlPlayerView(
    project: VideoProject,
    projectVersion: Int,
    currentTimeMs: Long,
    isPlaying: Boolean,
    colorSampleRequest: Pair<Float, Float>?,
    onColorSampled: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val players = remember {
        List(3) {
            ExoPlayer.Builder(context).build().apply {
                volume = 0f
                playWhenReady = false
            }
        }
    }

    val loadedUris = remember { mutableStateListOf<String?>("", "", "") }
    val surfaces = remember { mutableStateListOf<Surface?>(null, null, null) }

    val renderer = remember {
        GlLayerRenderer { surfaceTextures ->
            mainHandler.post {
                try {
                    surfaceTextures.forEachIndexed { idx, st ->
                        if (idx < players.size) {
                            val s = Surface(st)
                            surfaces[idx] = s
                            players[idx].setVideoSurface(s)
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    var glViewRef by remember { mutableStateOf<GLSurfaceView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            players.forEach { try { it.release() } catch (_: Exception) {} }
            surfaces.forEach { try { it?.release() } catch (_: Exception) {} }
            renderer.release()
        }
    }
        // Play / Pause bosilganda 3 ta pleyerni bir lahzada ishga tushirish yoki to'xtatish
    LaunchedEffect(isPlaying) {
        for (layerIdx in 0..2) {
            try {
                val player = players[layerIdx]
                val activeClip = project.layers.getOrNull(layerIdx)?.clips?.find { clip ->
                    currentTimeMs >= clip.timelineStartMs && currentTimeMs <= clip.timelineEndMs
                }
                if (isPlaying && activeClip != null) {
                    val elapsedInClip = (currentTimeMs - activeClip.timelineStartMs).coerceAtLeast(0L)
                    val targetSourceMs = (activeClip.sourceStartMs + (elapsedInClip * activeClip.speed).toLong())
                        .coerceIn(activeClip.sourceStartMs, activeClip.sourceEndMs)
                    player.seekTo(targetSourceMs)
                    player.playWhenReady = true
                    player.play()
                } else {
                    player.playWhenReady = false
                    player.pause()
                }
            } catch (_: Exception) {}
        }
    }

    // Vaqt siljiganda videolarni sinxronlashtirish
    LaunchedEffect(projectVersion, currentTimeMs, surfaces[0], surfaces[1], surfaces[2]) {
        renderer.currentProject = project
        renderer.currentTimeMs = currentTimeMs

        for (layerIdx in 0..2) {
            try {
                val player = players[layerIdx]
                val activeClip = project.layers.getOrNull(layerIdx)?.clips?.find { clip ->
                    currentTimeMs >= clip.timelineStartMs && currentTimeMs <= clip.timelineEndMs
                }

                if (activeClip == null) {
                    if (player.isPlaying || player.playWhenReady) {
                        player.playWhenReady = false
                        player.pause()
                    }
                    continue
                }

                if (loadedUris[layerIdx] != activeClip.videoUri) {
                    loadedUris[layerIdx] = activeClip.videoUri
                    player.setMediaItem(MediaItem.fromUri(Uri.parse(activeClip.videoUri)))
                    player.prepare()
                }

                if (player.playbackParameters.speed != activeClip.speed) {
                    player.playbackParameters = PlaybackParameters(activeClip.speed)
                }

                val elapsedInClip = (currentTimeMs - activeClip.timelineStartMs).coerceAtLeast(0L)
                val targetSourceMs = (activeClip.sourceStartMs + (elapsedInClip * activeClip.speed).toLong())
                    .coerceIn(activeClip.sourceStartMs, activeClip.sourceEndMs)

                if (isPlaying) {
                    if (!player.playWhenReady) {
                        player.seekTo(targetSourceMs)
                        player.playWhenReady = true
                        player.play()
                    } else if (kotlin.math.abs(player.currentPosition - targetSourceMs) > 350L) {
                        player.seekTo(targetSourceMs)
                    }
                } else {
                    if (player.isPlaying || player.playWhenReady) {
                        player.playWhenReady = false
                        player.pause()
                    }
                    if (kotlin.math.abs(player.currentPosition - targetSourceMs) > 35L) {
                        player.seekTo(targetSourceMs)
                    }
                }
            } catch (_: Exception) {}
        }
        glViewRef?.requestRender()
    }
        LaunchedEffect(colorSampleRequest) {
        val req = colorSampleRequest ?: return@LaunchedEffect
        val view = glViewRef ?: return@LaunchedEffect
        view.queueEvent {
            try {
                val w = view.width
                val h = view.height
                if (w > 0 && h > 0) {
                    val px = (req.first * (w - 1)).toInt().coerceIn(0, w - 1)
                    val py = ((1f - req.second) * (h - 1)).toInt().coerceIn(0, h - 1)
                    val pixelBuf = IntBuffer.allocate(1)
                    GLES20.glReadPixels(px, py, 1, 1, GL10.GL_RGBA, GL10.GL_UNSIGNED_BYTE, pixelBuf)
                    val rgba = pixelBuf.get(0)
                    val r = rgba and 0xFF
                    val g = (rgba shr 8) and 0xFF
                    val b = (rgba shr 16) and 0xFF
                    val argb = android.graphics.Color.rgb(r, g, b)
                    view.post { onColorSampled(argb) }
                }
            } catch (_: Exception) {}
        }
        view.requestRender()
    }

    AndroidView(
        factory = { ctx ->
            GLSurfaceView(ctx).apply {
                setEGLContextClientVersion(2)
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                glViewRef = this
            }
        },
        update = { view ->
            renderer.currentProject = project
            renderer.currentTimeMs = currentTimeMs
            view.requestRender()
        },
        modifier = modifier
    )
}
