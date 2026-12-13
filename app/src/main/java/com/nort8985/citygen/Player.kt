package com.nort8985.citygen

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class Player {
    var x = 0f
    var y = 0f
    var z = 0f
    var yaw = 0f
    var pitch = 0f
    var vy = 0f
    var radius = 0.30f
    val eyeHeight = 1.62f

    fun eyeY(): Float = y + eyeHeight

    fun spawnIn(w: World) {
        x = w.spawnX
        y = w.spawnY
        z = w.spawnZ
        yaw = w.spawnYaw
        pitch = 0f
        vy = 0f
    }

    fun update(w: World, dt: Float, mx: Float, mz: Float) {
        val len = sqrt(mx * mx + mz * mz)
        if (len > 0.02f) {
            val cy = cos(yaw)
            val sy = sin(yaw)
            // right = (cy, -sy), forward = (-sy, -cy)
            var dx = cy * mx - sy * mz
            var dz = -sy * mx - cy * mz
            val l = sqrt(dx * dx + dz * dz)
            if (l > 0.0001f) {
                dx /= l
                dz /= l
            }
            val mag = if (len > 1f) 1f else len
            val speed = 2.2f + 2.9f * mag
            val step = speed * dt
            tryMove(w, dx * step, 0f)
            tryMove(w, 0f, dz * step)
        }
        vertical(w, dt)
    }

    private fun tryMove(w: World, dx: Float, dz: Float) {
        if (dx == 0f && dz == 0f) return
        val escaped = isBlocked(w, x, z)
        val nx = x + dx
        if (escaped || !isBlocked(w, nx, z)) {
            x = nx
        }
        val nz = z + dz
        if (escaped || !isBlocked(w, x, nz)) {
            z = nz
        }
    }

    fun isBlocked(w: World, px: Float, pz: Float): Boolean {
        val lo = y + 0.42f
        val hi = y + 1.5f
        for (c in w.colliders) {
            if (c.y1 <= lo || c.y0 >= hi) continue
            val cx = if (px < c.x0) c.x0 else if (px > c.x1) c.x1 else px
            val cz = if (pz < c.z0) c.z0 else if (pz > c.z1) c.z1 else pz
            val ddx = px - cx
            val ddz = pz - cz
            if (ddx * ddx + ddz * ddz < radius * radius) return true
        }
        return false
    }

    private fun vertical(w: World, dt: Float) {
        val support = supportHeight(w, x, z)
        vy -= 20f * dt
        if (vy < -30f) vy = -30f
        var ny = y + vy * dt
        if (ny <= support) {
            ny = support
            vy = 0f
        }
        y = ny
    }

    /** find a free standing spot around the wanted spawn point */
    fun placeAt(w: World, px: Float, pz: Float) {
        x = px
        z = pz
        if (!isBlocked(w, px, pz)) return
        var step = 0.4f
        while (step < 9f) {
            var a = 0f
            while (a < 6.2831853f) {
                val tx = px + kotlin.math.cos(a) * step
                val tz = pz + kotlin.math.sin(a) * step
                if (!isBlocked(w, tx, tz)) {
                    x = tx
                    z = tz
                    return
                }
                a += 0.6f
            }
            step += 0.4f
        }
    }

    fun supportHeight(w: World, px: Float, pz: Float): Float {
        var best = -1e9f
        val limit = y + 0.62f
        for (s in w.supports) {
            if (!s.inside(px, pz)) continue
            val h = s.heightAt(px, pz)
            if (h <= limit && h > best) best = h
        }
        return if (best < -1e8f) y else best
    }

    fun findInteractable(w: World): Interactable? {
        var best: Interactable? = null
        var bestD = 1e9f
        val ey = y + 1.15f
        for (it in w.interactables) {
            val dx = it.x - x
            val dz = it.z - z
            val dy = it.y - ey
            if (abs(dy) > 2.4f) continue
            val d2 = dx * dx + dz * dz
            if (d2 > 2.4f * 2.4f) continue
            if (d2 < bestD) {
                bestD = d2
                best = it
            }
        }
        return best
    }
}

/** HUD areas, shared between the touch handler and the renderer. */
object Hud {
    @Volatile var width = 1f
    @Volatile var height = 1f
    @Volatile var actionX = 0f
    @Volatile var actionY = 0f
    @Volatile var actionR = 0f
    @Volatile var actionVisible = false
    @Volatile var cityX = 0f
    @Volatile var cityY = 0f
    @Volatile var cityR = 0f
    @Volatile var lookX = 0f
    @Volatile var lookY = 0f
    @Volatile var lookR = 0f
}

class Input {
    var moveX = 0f
    var moveZ = 0f
    var lookDX = 0f
    var lookDY = 0f
    var actionTapped = false
    var newCityTapped = false
    var sensTapped = false
    var joyActive = false
    var joyStartX = 0f
    var joyStartY = 0f
    var joyX = 0f
    var joyY = 0f
    var joyR = 100f

    fun clearFrame() {
        lookDX = 0f
        lookDY = 0f
        actionTapped = false
        newCityTapped = false
        sensTapped = false
    }
}
