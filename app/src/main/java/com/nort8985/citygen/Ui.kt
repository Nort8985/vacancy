package com.nort8985.citygen

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Immediate mode 2D renderer on top of the 3D scene: rectangles + bitmap font text.
 * Screen space with origin in the top left corner.
 */
class UiRenderer(private val font: FontAtlas) {
    private var program = 0
    private var vbo = 0
    private var uOrtho = -1
    private var uTex = -1
    private val ortho = FloatArray(16)
    private var buf = FloatArray(4096)
    private var count = 0
    private val uv = FloatArray(4)
    private var screenW = 1f
    private var screenH = 1f
    var scale = 1f
        private set

    fun init() {
        program = GlUtil.program(Shaders.UI_VS, Shaders.UI_FS)
        uOrtho = GLES30.glGetUniformLocation(program, "uOrtho")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        vbo = ids[0]
    }

    fun begin(w: Int, h: Int) {
        screenW = w.toFloat()
        screenH = h.toFloat()
        count = 0
        scale = (h / 560f).coerceIn(0.9f, 2.8f)
        Mat4.ortho(ortho, 0f, screenW, screenH, 0f)
    }

    fun width(): Float = screenW
    fun height(): Float = screenH

    private fun ensure(extra: Int) {
        if (count + extra <= buf.size) return
        var cap = buf.size
        while (cap < count + extra) cap *= 2
        val nb = FloatArray(cap)
        System.arraycopy(buf, 0, nb, 0, count)
        buf = nb
    }

    private fun vtx(x: Float, y: Float, u: Float, vv: Float, r: Float, g: Float, b: Float, a: Float) {
        ensure(8)
        var i = count
        buf[i] = x; buf[i + 1] = y; buf[i + 2] = u; buf[i + 3] = vv
        buf[i + 4] = r; buf[i + 5] = g; buf[i + 6] = b; buf[i + 7] = a
        count = i + 8
    }

    fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, g: Float, b: Float, a: Float) {
        font.solidUV(uv)
        val u0 = uv[0]
        val v0 = uv[1]
        val u1 = uv[2]
        val v1 = uv[3]
        vtx(x, y, u0, v0, r, g, b, a)
        vtx(x + w, y, u1, v0, r, g, b, a)
        vtx(x + w, y + h, u1, v1, r, g, b, a)
        vtx(x, y, u0, v0, r, g, b, a)
        vtx(x + w, y + h, u1, v1, r, g, b, a)
        vtx(x, y + h, u0, v1, r, g, b, a)
    }

    fun circle(cx: Float, cy: Float, radius: Float, r: Float, g: Float, b: Float, a: Float) {
        val segs = 24
        font.solidUV(uv)
        val u0 = uv[0]
        val v0 = uv[1]
        // triangle fan: the centre has to be repeated for every wedge
        for (i in 0 until segs) {
            val a0 = i.toFloat() / segs * 6.2831853f
            val a1 = (i + 1).toFloat() / segs * 6.2831853f
            vtx(cx, cy, u0, v0, r, g, b, a)
            vtx(cx + kotlin.math.cos(a0) * radius, cy + kotlin.math.sin(a0) * radius, u0, v0, r, g, b, a)
            vtx(cx + kotlin.math.cos(a1) * radius, cy + kotlin.math.sin(a1) * radius, u0, v0, r, g, b, a)
        }
    }

    fun ring(cx: Float, cy: Float, radius: Float, thickness: Float, r: Float, g: Float, b: Float, a: Float) {
        val segs = 28
        font.solidUV(uv)
        val u0 = uv[0]
        val v0 = uv[1]
        val ri = radius - thickness
        for (i in 0 until segs) {
            val a0 = i.toFloat() / segs * 6.2831853f
            val a1 = (i + 1).toFloat() / segs * 6.2831853f
            val c0 = kotlin.math.cos(a0)
            val s0 = kotlin.math.sin(a0)
            val c1 = kotlin.math.cos(a1)
            val s1 = kotlin.math.sin(a1)
            vtx(cx + c0 * ri, cy + s0 * ri, u0, v0, r, g, b, a)
            vtx(cx + c0 * radius, cy + s0 * radius, u0, v0, r, g, b, a)
            vtx(cx + c1 * radius, cy + s1 * radius, u0, v0, r, g, b, a)
            vtx(cx + c0 * ri, cy + s0 * ri, u0, v0, r, g, b, a)
            vtx(cx + c1 * radius, cy + s1 * radius, u0, v0, r, g, b, a)
            vtx(cx + c1 * ri, cy + s1 * ri, u0, v0, r, g, b, a)
        }
    }

    fun textWidth(s: String, size: Float): Float = s.length * size * 0.55f

    fun text(s: String, x: Float, y: Float, size: Float, r: Float, g: Float, b: Float, a: Float) {
        var cx = x
        for (i in 0 until s.length) {
            val ch = s[i]
            if (ch == ' ') {
                cx += size * 0.55f
                continue
            }
            font.glyphUV(ch, uv)
            val u0 = uv[0]
            val v0 = uv[1]
            val u1 = uv[2]
            val v1 = uv[3]
            val x0 = cx
            val x1 = cx + size
            val y0 = y
            val y1 = y + size
            vtx(x0, y0, u0, v1, r, g, b, a)
            vtx(x1, y0, u1, v1, r, g, b, a)
            vtx(x1, y1, u1, v0, r, g, b, a)
            vtx(x0, y0, u0, v1, r, g, b, a)
            vtx(x1, y1, u1, v0, r, g, b, a)
            vtx(x0, y1, u0, v0, r, g, b, a)
            cx += size * 0.55f
        }
    }

    fun textCentered(s: String, cx: Float, y: Float, size: Float, r: Float, g: Float, b: Float, a: Float) {
        text(s, cx - textWidth(s, size) * 0.5f, y, size, r, g, b, a)
    }

    fun flush() {
        if (count == 0) return
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uOrtho, 1, false, ortho, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, font.tex)
        GLES30.glUniform1i(uTex, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        val data = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        data.put(buf, 0, count)
        data.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, count * 4, data, GLES30.GL_STREAM_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 32, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 32, 8)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, 32, 16)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, count / 8)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glDisable(GLES30.GL_BLEND)
        count = 0
    }
}
