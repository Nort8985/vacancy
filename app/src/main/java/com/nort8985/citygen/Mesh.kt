package com.nort8985.citygen

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Collects triangles as position(3) normal(3) color(3) into one big float array.
 * A zero normal means "emissive" (lamps, glowing signs): the fragment shader
 * renders those with their full color.
 */
class MeshBuilder(initialFloats: Int = 1 shl 16) {
    var data = FloatArray(initialFloats)
        private set
    var size = 0
        private set

    private fun ensure(extra: Int) {
        if (size + extra <= data.size) return
        var cap = data.size
        while (cap < size + extra) cap *= 2
        val bigger = FloatArray(cap)
        System.arraycopy(data, 0, bigger, 0, size)
        data = bigger
    }

    fun vertex(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float
    ) {
        vertexT(x, y, z, nx, ny, nz, r, g, b, 0f, 0f, 0f)
    }

    /** vertex with texture coordinates and a layer of the texture array */
    fun vertexT(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float,
        u: Float, v: Float, layer: Float
    ) {
        ensure(12)
        val d = data
        val i = size
        d[i] = x; d[i + 1] = y; d[i + 2] = z
        d[i + 3] = nx; d[i + 4] = ny; d[i + 5] = nz
        d[i + 6] = r; d[i + 7] = g; d[i + 8] = b
        d[i + 9] = u; d[i + 10] = v; d[i + 11] = layer
        size = i + 12
    }

    /** quad with explicit uv corners (u0,v0) (u1,v0) (u1,v1) (u0,v1) */
    fun quadT(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float,
        u0: Float, v0: Float, u1: Float, v1: Float,
        layer: Int
    ) {
        val l = layer.toFloat()
        vertexT(ax, ay, az, nx, ny, nz, r, g, b, u0, v0, l)
        vertexT(bx, by, bz, nx, ny, nz, r, g, b, u1, v0, l)
        vertexT(cx, cy, cz, nx, ny, nz, r, g, b, u1, v1, l)
        vertexT(ax, ay, az, nx, ny, nz, r, g, b, u0, v0, l)
        vertexT(cx, cy, cz, nx, ny, nz, r, g, b, u1, v1, l)
        vertexT(dx, dy, dz, nx, ny, nz, r, g, b, u0, v1, l)
    }

    /**
     * Box with metre based UVs on every face, so a texture tiles at the same physical
     * size on walls of any dimension. uvScale = repeats per metre.
     */
    fun boxTex(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        r: Float, g: Float, b: Float,
        layer: Int, uvScale: Float
    ) {
        val w = (x1 - x0) * uvScale
        val d = (z1 - z0) * uvScale
        val h = (y1 - y0) * uvScale
        // top / bottom
        quadT(x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 0f, 1f, 0f, r, g, b, 0f, 0f, w, d, layer)
        quadT(x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, 0f, -1f, 0f, r, g, b, 0f, 0f, w, d, layer)
        // -z / +z
        quadT(x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, 0f, 0f, -1f, r, g, b, 0f, 0f, w, h, layer)
        quadT(x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, 0f, 0f, 1f, r, g, b, 0f, 0f, w, h, layer)
        // -x / +x
        quadT(x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, -1f, 0f, 0f, r, g, b, 0f, 0f, d, h, layer)
        quadT(x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, 1f, 0f, 0f, r, g, b, 0f, 0f, d, h, layer)
    }

    /** horizontal rectangle with metre based UVs (roads, floors, grass) */
    fun rectYTex(
        x0: Float, z0: Float, x1: Float, z1: Float, y: Float,
        r: Float, g: Float, b: Float,
        layer: Int, uvScale: Float
    ) {
        val w = (x1 - x0) * uvScale
        val d = (z1 - z0) * uvScale
        quadT(x0, y, z1, x1, y, z1, x1, y, z0, x0, y, z0, 0f, 1f, 0f, r, g, b, 0f, 0f, w, d, layer)
    }

    /** quad given by 4 corners, counter clock wise when looking at the front side */
    fun quad(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float
    ) {
        vertex(ax, ay, az, nx, ny, nz, r, g, b)
        vertex(bx, by, bz, nx, ny, nz, r, g, b)
        vertex(cx, cy, cz, nx, ny, nz, r, g, b)
        vertex(ax, ay, az, nx, ny, nz, r, g, b)
        vertex(cx, cy, cz, nx, ny, nz, r, g, b)
        vertex(dx, dy, dz, nx, ny, nz, r, g, b)
    }

    fun box(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        r: Float, g: Float, b: Float
    ) {
        boxImpl(x0, y0, z0, x1, y1, z1, r, g, b, false)
    }

    /** box drawn with zero normals -> shader renders it at full brightness (lamps, windows at night) */
    fun glowBox(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        r: Float, g: Float, b: Float
    ) {
        boxImpl(x0, y0, z0, x1, y1, z1, r, g, b, true)
    }

    private fun boxImpl(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        r: Float, g: Float, b: Float,
        glow: Boolean
    ) {
        val nTop = if (glow) 0f else 1f
        val nBot = if (glow) 0f else -1f
        // top
        quad(
            x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1,
            0f, nTop, 0f, r * 1.08f, g * 1.08f, b * 1.08f
        )
        // bottom
        quad(
            x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0,
            0f, nBot, 0f, r * 0.72f, g * 0.72f, b * 0.72f
        )
        // -z
        quad(
            x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0,
            0f, 0f, if (glow) 0f else -1f, r * 0.94f, g * 0.94f, b * 0.94f
        )
        // +z
        quad(
            x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1,
            0f, 0f, if (glow) 0f else 1f, r, g, b
        )
        // -x
        quad(
            x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1,
            if (glow) 0f else -1f, 0f, 0f, r * 0.88f, g * 0.88f, b * 0.88f
        )
        // +x
        quad(
            x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0,
            if (glow) 0f else 1f, 0f, 0f, r * 0.97f, g * 0.97f, b * 0.97f
        )
    }

    /** horizontal plane, normal pointing up or down */
    fun rectY(x0: Float, z0: Float, x1: Float, z1: Float, y: Float, up: Boolean, r: Float, g: Float, b: Float) {
        if (up) {
            quad(x0, y, z1, x1, y, z1, x1, y, z0, x0, y, z0, 0f, 1f, 0f, r, g, b)
        } else {
            quad(x0, y, z0, x1, y, z0, x1, y, z1, x0, y, z1, 0f, -1f, 0f, r, g, b)
        }
    }

    /** wall in the z = zc plane with a rectangular hole (door / window) */
    fun wallZ(
        zc: Float, x0: Float, x1: Float, y0: Float, y1: Float, nz: Float,
        r: Float, g: Float, b: Float,
        hx0: Float, hx1: Float, hy0: Float, hy1: Float
    ) {
        val hasHole = hx1 > hx0 && hy1 > hy0
        if (!hasHole) {
            quad(x0, y0, zc, x1, y0, zc, x1, y1, zc, x0, y1, zc, 0f, 0f, nz, r, g, b)
            return
        }
        if (hx0 > x0) quad(x0, y0, zc, hx0, y0, zc, hx0, y1, zc, x0, y1, zc, 0f, 0f, nz, r, g, b)
        if (hx1 < x1) quad(hx1, y0, zc, x1, y0, zc, x1, y1, zc, hx1, y1, zc, 0f, 0f, nz, r, g, b)
        if (hy0 > y0) quad(hx0, y0, zc, hx1, y0, zc, hx1, hy0, zc, hx0, hy0, zc, 0f, 0f, nz, r, g, b)
        if (hy1 < y1) quad(hx0, hy1, zc, hx1, hy1, zc, hx1, y1, zc, hx0, y1, zc, 0f, 0f, nz, r, g, b)
    }

    /** wall in the x = xc plane with a rectangular hole */
    fun wallX(
        xc: Float, z0: Float, z1: Float, y0: Float, y1: Float, nx: Float,
        r: Float, g: Float, b: Float,
        hz0: Float, hz1: Float, hy0: Float, hy1: Float
    ) {
        val hasHole = hz1 > hz0 && hy1 > hy0
        if (!hasHole) {
            quad(xc, y0, z0, xc, y0, z1, xc, y1, z1, xc, y1, z0, nx, 0f, 0f, r, g, b)
            return
        }
        if (hz0 > z0) quad(xc, y0, z0, xc, y0, hz0, xc, y1, hz0, xc, y1, z0, nx, 0f, 0f, r, g, b)
        if (hz1 < z1) quad(xc, y0, hz1, xc, y0, z1, xc, y1, z1, xc, y1, hz1, nx, 0f, 0f, r, g, b)
        if (hy0 > y0) quad(xc, y0, hz0, xc, y0, hz1, xc, hy0, hz1, xc, hy0, hz0, nx, 0f, 0f, r, g, b)
        if (hy1 < y1) quad(xc, hy1, hz0, xc, hy1, hz1, xc, y1, hz1, xc, y1, hz0, nx, 0f, 0f, r, g, b)
    }

    /** sloped quad following a straight stair flight */
    fun ramp(
        x0: Float, x1: Float, z0: Float, z1: Float,
        yAtZ0: Float, yAtZ1: Float,
        r: Float, g: Float, b: Float
    ) {
        val dy = yAtZ1 - yAtZ0
        val dz = z1 - z0
        val len = kotlin.math.sqrt(dz * dz + dy * dy)
        val ny = if (len > 0.0001f) dz / len else 1f
        val nz = if (len > 0.0001f) -dy / len else 0f
        quad(
            x0, yAtZ1, z1, x1, yAtZ1, z1, x1, yAtZ0, z0, x0, yAtZ0, z0,
            0f, ny, nz, r, g, b
        )
    }

    fun vertexCount(): Int = size / 12

    fun fillBuffer(): java.nio.FloatBuffer {
        val buf = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data, 0, size)
        buf.position(0)
        return buf
    }
}

class GpuMesh {
    var vbo = 0
        private set
    var vertexCount = 0
        private set

    fun upload(mb: MeshBuilder) {
        if (vbo == 0) {
            val ids = IntArray(1)
            GLES30.glGenBuffers(1, ids, 0)
            vbo = ids[0]
        }
        val buf = mb.fillBuffer()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mb.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        vertexCount = mb.vertexCount()
    }

    fun draw() {
        if (vbo == 0 || vertexCount == 0) return
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 48, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 48, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, 48, 24)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, 48, 36)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 1, GLES30.GL_FLOAT, false, 48, 44)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(3)
        GLES30.glDisableVertexAttribArray(4)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun release() {
        if (vbo != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
            vbo = 0
        }
        vertexCount = 0
    }
}
