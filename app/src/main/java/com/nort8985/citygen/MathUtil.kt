package com.nort8985.citygen

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Small deterministic random generator (xorshift64) so a seed always rebuilds the same city.
 */
class Rng(seed: Long) {
    private var s: Long = seed xor -0x61c8864680b583ebL

    fun nextLong(): Long {
        var x = s
        x = x xor (x shl 13)
        x = x xor (x ushr 7)
        x = x xor (x shl 17)
        s = x
        return x
    }

    /** [0,1) with 24 bits of precision */
    fun nextFloat(): Float = (nextLong() ushr 40).toFloat() / 16777216f

    fun range(a: Float, b: Float): Float = a + (b - a) * nextFloat()

    fun range(a: Int, b: Int): Int {
        if (b <= a) return a
        val v = (nextFloat() * (b - a)).toInt()
        return a + v.coerceIn(0, b - a - 1)
    }

    fun pick(n: Int): Int = range(0, n)

    fun chance(p: Float): Boolean = nextFloat() < p

    fun sign(): Float = if (nextFloat() < 0.5f) -1f else 1f
}

object Mat4 {
    fun identity(m: FloatArray) {
        for (i in 0 until 16) m[i] = 0f
        m[0] = 1f
        m[5] = 1f
        m[10] = 1f
        m[15] = 1f
    }

    fun perspective(m: FloatArray, fovYDeg: Float, aspect: Float, near: Float, far: Float) {
        val f = 1f / tan(fovYDeg * 0.017453292f * 0.5f)
        for (i in 0 until 16) m[i] = 0f
        m[0] = f / aspect
        m[5] = f
        m[10] = (far + near) / (near - far)
        m[11] = -1f
        m[14] = (2f * far * near) / (near - far)
    }

    /**
     * Projection defined by the HORIZONTAL field of view, which is what a landscape phone
     * player actually perceives. With a vertical fov a 2.1:1 screen ends up with ~115 degrees
     * horizontally and looks like a fisheye.
     */
    fun perspectiveH(m: FloatArray, hFovDeg: Float, aspect: Float, near: Float, far: Float) {
        val th = tan(hFovDeg * 0.017453292f * 0.5f)
        for (i in 0 until 16) m[i] = 0f
        m[0] = 1f / th
        m[5] = aspect / th
        m[10] = (far + near) / (near - far)
        m[11] = -1f
        m[14] = (2f * far * near) / (near - far)
    }

    fun ortho(m: FloatArray, left: Float, right: Float, bottom: Float, top: Float) {
        for (i in 0 until 16) m[i] = 0f
        m[0] = 2f / (right - left)
        m[5] = 2f / (top - bottom)
        m[10] = -1f
        m[12] = -(right + left) / (right - left)
        m[13] = -(top + bottom) / (top - bottom)
        m[15] = 1f
    }

    /** out = a * b, column major */
    fun multiply(out: FloatArray, a: FloatArray, b: FloatArray) {
        val tmp = FloatArray(16)
        for (c in 0 until 4) {
            for (r in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) sum += a[k * 4 + r] * b[c * 4 + k]
                tmp[c * 4 + r] = sum
            }
        }
        for (i in 0 until 16) out[i] = tmp[i]
    }

    /** first person view matrix from position + yaw/pitch (yaw 0 looks towards -Z) */
    fun view(out: FloatArray, ex: Float, ey: Float, ez: Float, yaw: Float, pitch: Float) {
        val cy = cos(yaw)
        val sy = sin(yaw)
        val cp = cos(pitch)
        val sp = sin(pitch)
        // forward
        val fx = -sy * cp
        val fy = sp
        val fz = -cy * cp
        // right
        val rx = cy
        val ry = 0f
        val rz = -sy
        // up = right x forward
        val ux = ry * fz - rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy - ry * fx
        // rows of the rotation are right, up, -forward
        val b0x = rx
        val b0y = ry
        val b0z = rz
        val b1x = ux
        val b1y = uy
        val b1z = uz
        val b2x = -fx
        val b2y = -fy
        val b2z = -fz

        out[0] = b0x
        out[1] = b1x
        out[2] = b2x
        out[3] = 0f
        out[4] = b0y
        out[5] = b1y
        out[6] = b2y
        out[7] = 0f
        out[8] = b0z
        out[9] = b1z
        out[10] = b2z
        out[11] = 0f
        out[12] = -(b0x * ex + b0y * ey + b0z * ez)
        out[13] = -(b1x * ex + b1y * ey + b1z * ez)
        out[14] = -(b2x * ex + b2y * ey + b2z * ez)
        out[15] = 1f
    }
}

fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v

fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
