package com.uz.layeranimator.gl

import android.graphics.Color
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.uz.layeranimator.engine.VideoFrameEngine
import com.uz.layeranimator.model.VideoClip
import com.uz.layeranimator.model.VideoProject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class GlLayerRenderer(
    private val onSurfacesReady: (List<SurfaceTexture>) -> Unit
) : GLSurfaceView.Renderer {

    @Volatile
    var currentProject: VideoProject? = null

    @Volatile
    var currentTimeMs: Long = 0L

    private var programId = 0
    private val textureIds = IntArray(3)
    private val surfaceTextures = mutableListOf<SurfaceTexture>()
    private val stMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private val vertexData = floatArrayOf(
        // X,    Y,    Z,    U,  V
        -1.0f, -1.0f, 0.0f, 0f, 0f,
         1.0f, -1.0f, 0.0f, 1f, 0f,
        -1.0f,  1.0f, 0.0f, 0f, 1f,
         1.0f,  1.0f, 0.0f, 1f, 1f
    )
    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(vertexData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply { put(vertexData); position(0) }

    private val vertexShaderCode = """
        uniform mat4 uMVPMatrix;
        uniform mat4 uSTMatrix;
        attribute vec4 aPosition;
        attribute vec4 aTextureCoord;
        varying vec2 vTextureCoord;
        varying vec2 vRawUv;
        void main() {
            gl_Position = uMVPMatrix * aPosition;
            vRawUv = aTextureCoord.xy;
            vTextureCoord = (uSTMatrix * aTextureCoord).xy;
        }
    """.trimIndent()

    private val fragmentShaderCode = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTextureCoord;
        varying vec2 vRawUv;
        uniform samplerExternalOES sTexture;
        uniform vec4 uCropBounds;
        uniform int uRemoveCount;
        uniform vec3 uRemoveColors[16];
        uniform float uTolerance;

        void main() {
            // 3-tugma: Chetlardan qirqish (Crop)
            if (vRawUv.x < uCropBounds.x || vRawUv.x > uCropBounds.z ||
                vRawUv.y < (1.0 - uCropBounds.w) || vRawUv.y > (1.0 - uCropBounds.y)) {
                discard;
            }

            vec4 texColor = texture2D(sTexture, vTextureCoord);

            // 2-tugma: GPU orqali ranglarni o'chirish (Chroma Key)
            for (int i = 0; i < 16; i++) {
                if (i >= uRemoveCount) break;
                float dist = distance(texColor.rgb, uRemoveColors[i]);
                if (dist <= uTolerance) {
                    discard;
                }
            }

            gl_FragColor = texColor;
        }
    """.trimIndent()
        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        programId = createProgram(vertexShaderCode, fragmentShaderCode)
        GLES20.glGenTextures(3, textureIds, 0)

        surfaceTextures.clear()
        for (i in 0..2) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureIds[i])
            GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR.toFloat())
            GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR.toFloat())
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            surfaceTextures.add(SurfaceTexture(textureIds[i]))
        }
        onSurfacesReady(surfaceTextures.toList())
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val project = currentProject ?: return
        val timeMs = currentTimeMs

        for (i in 0..2) {
            try {
                surfaceTextures.getOrNull(i)?.updateTexImage()
            } catch (_: Exception) {}
        }

        GLES20.glUseProgram(programId)

        val aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
        val aTexCoord = GLES20.glGetAttribLocation(programId, "aTextureCoord")
        val uMVPMatrix = GLES20.glGetUniformLocation(programId, "uMVPMatrix")
        val uSTMatrix = GLES20.glGetUniformLocation(programId, "uSTMatrix")
        val uCropBounds = GLES20.glGetUniformLocation(programId, "uCropBounds")
        val uRemoveCount = GLES20.glGetUniformLocation(programId, "uRemoveCount")
        val uRemoveColors = GLES20.glGetUniformLocation(programId, "uRemoveColors")
        val uTolerance = GLES20.glGetUniformLocation(programId, "uTolerance")

        vertexBuffer.position(0)
        GLES20.glVertexAttribPointer(aPosition, 3, GLES20.GL_FLOAT, false, 20, vertexBuffer)
        GLES20.glEnableVertexAttribArray(aPosition)

        vertexBuffer.position(3)
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 20, vertexBuffer)
        GLES20.glEnableVertexAttribArray(aTexCoord)

        // 0 -> eng tagi, 1 -> o'rta, 2 -> eng usti qatlam tartibida GPU da chiziladi
        for (layerIdx in 0..2) {
            val layer = project.layers.getOrNull(layerIdx) ?: continue
            val activeClip = layer.clips.find { clip ->
                timeMs >= clip.timelineStartMs && timeMs <= clip.timelineEndMs
            } ?: continue

            val st = surfaceTextures.getOrNull(layerIdx) ?: continue
            st.getTransformMatrix(stMatrix)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureIds[layerIdx])

            buildTransformMatrix(activeClip, timeMs, mvpMatrix)
            GLES20.glUniformMatrix4fv(uMVPMatrix, 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(uSTMatrix, 1, false, stMatrix, 0)

            val c = activeClip.cropBounds
            GLES20.glUniform4f(uCropBounds, c.left, c.top, c.right, c.bottom)

            val colors = activeClip.removedColors.take(16)
            GLES20.glUniform1i(uRemoveCount, colors.size)
            GLES20.glUniform1f(uTolerance, 0.14f)

            if (colors.isNotEmpty()) {
                val rgbArray = FloatArray(16 * 3)
                colors.forEachIndexed { idx, colorInt ->
                    rgbArray[idx * 3] = Color.red(colorInt) / 255f
                    rgbArray[idx * 3 + 1] = Color.green(colorInt) / 255f
                    rgbArray[idx * 3 + 2] = Color.blue(colorInt) / 255f
                }
                GLES20.glUniform3fv(uRemoveColors, 16, rgbArray, 0)
            }

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
    }
        private fun buildTransformMatrix(clip: VideoClip, timeMs: Long, outMatrix: FloatArray) {
        Matrix.setIdentityM(outMatrix, 0)
        val progress = if (clip.timelineDurationMs > 0L) {
            ((timeMs - clip.timelineStartMs).toFloat() / clip.timelineDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val tr = VideoFrameEngine.interpolateTransform(clip.startTransform, clip.endTransform, progress)
        Matrix.translateM(outMatrix, 0, tr.offsetX * 2f, -tr.offsetY * 2f, 0f)
        Matrix.rotateM(outMatrix, 0, -tr.rotation, 0f, 0f, 1f)
        Matrix.scaleM(outMatrix, 0, tr.scale, tr.scale, 1f)
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vs = loadShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fs = loadShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        return program
    }

    private fun loadShader(type: Int, shaderCode: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, shaderCode)
        GLES20.glCompileShader(shader)
        return shader
    }

    fun release() {
        surfaceTextures.forEach { try { it.release() } catch (_: Exception) {} }
        surfaceTextures.clear()
    }
}
