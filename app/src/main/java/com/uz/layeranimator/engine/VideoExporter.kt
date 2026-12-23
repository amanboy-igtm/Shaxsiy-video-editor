package com.uz.layeranimator.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.uz.layeranimator.model.VideoProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

object VideoExporter {

    suspend fun exportProjectToGallery(
        context: Context,
        project: VideoProject,
        onProgress: (Float) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val width = 480
        val height = 480
        val fps = 15
        val bitRate = 2_500_000
        val totalDurationMs = TimelineEngine.getTotalProjectDurationMs(project)
        val totalFrames = ((totalDurationMs / 1000.0) * fps).toInt().coerceAtLeast(1)

        val tempFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var muxerStarted = false
            val bufferInfo = MediaCodec.BufferInfo()

            for (frameIdx in 0 until totalFrames) {
                val timeMs = (frameIdx * 1000L) / fps
                val frameBitmap = VideoFrameEngine.renderCompositeFrame(context, project, timeMs, width)
                val yuvData = bitmapToI420(frameBitmap, width, height)
                frameBitmap.recycle()

                val inputIndex = encoder.dequeueInputBuffer(10_000L)
                if (inputIndex >= 0) {
                    val inputBuffer = encoder.getInputBuffer(inputIndex)
                    inputBuffer?.clear()
                    inputBuffer?.put(yuvData)
                    val ptsUs = (frameIdx * 1_000_000L) / fps
                    encoder.queueInputBuffer(inputIndex, 0, yuvData.size, ptsUs, 0)
                }

                var outputIndex = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                while (outputIndex >= 0) {
                    val encodedData = encoder.getOutputBuffer(outputIndex)
                    if (encodedData != null && bufferInfo.size > 0) {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(outputIndex, false)
                    outputIndex = encoder.dequeueOutputBuffer(bufferInfo, 0L)
                }

                onProgress((frameIdx + 1).toFloat() / totalFrames.toFloat())
            }

            val eosInputIndex = encoder.dequeueInputBuffer(10_000L)
            if (eosInputIndex >= 0) {
                encoder.queueInputBuffer(eosInputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }

            var eosOutputIndex = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
            while (eosOutputIndex >= 0) {
                val encodedData = encoder.getOutputBuffer(eosOutputIndex)
                if (encodedData != null && bufferInfo.size > 0 && muxerStarted) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                }
                val isEnd = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                encoder.releaseOutputBuffer(eosOutputIndex, false)
                if (isEnd) break
                eosOutputIndex = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
            }

            if (muxerStarted) {
                muxer.stop()
            }
            muxer.release()
            muxer = null
            encoder.stop()
            encoder.release()
            encoder = null

            saveFileToGallery(context, tempFile, "${project.name}_${System.currentTimeMillis()}.mp4")
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            try { encoder?.release() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            if (tempFile.exists()) tempFile.delete()
        }
    }
        private fun saveFileToGallery(context: Context, videoFile: File, displayName: String): Boolean {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/LayerAnimator")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false

            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(videoFile).use { input ->
                    input.copyTo(out)
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Asl ranglarni (R, G, B -> Y, U, V) hech qanday rang almashinuvisiz I420 formatiga o'giradi.
     */
    private fun bitmapToI420(bitmap: Bitmap, width: Int, height: Int): ByteArray {
        val frameSize = width * height
        val qFrameSize = frameSize / 4
        val yuv = ByteArray(frameSize + 2 * qFrameSize)

        val argb = IntArray(frameSize)
        bitmap.getPixels(argb, 0, width, 0, 0, width, height)

        var yIndex = 0
        var uIndex = frameSize
        var vIndex = frameSize + qFrameSize

        for (j in 0 until height) {
            for (i in 0 until width) {
                val color = argb[j * width + i]
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF

                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yuv[yIndex++] = y.coerceIn(0, 255).toByte()

                if (j % 2 == 0 && i % 2 == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    yuv[uIndex++] = u.coerceIn(0, 255).toByte()
                    yuv[vIndex++] = v.coerceIn(0, 255).toByte()
                }
            }
        }
        return yuv
    }
}
