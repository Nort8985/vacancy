package com.nort8985.citygen

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class BuildingSpec(
    val id: Int,
    val seed: Long,
    val label: String,
    val x0: Float,
    val z0: Float,
    val x1: Float,
    val z1: Float,
    val floors: Int,
    val apartmentsPerFloor: Int,
    val doorSide: Int,
    val doorCenter: Float,
    val doorWidth: Float,
    val colorR: Float,
    val colorG: Float,
    val colorB: Float
) {
    val height: Float get() = floors * CityGen.FLOOR_HEIGHT

    fun doorFrontX(): Float {
        return when (doorSide) {
            1 -> x1 + 0.6f
            3 -> x0 - 0.6f
            else -> doorCenter
        }
    }

    fun doorFrontZ(): Float {
        return when (doorSide) {
            0 -> z0 - 0.6f
            2 -> z1 + 0.6f
            else -> doorCenter
        }
    }
}

class City(val seed: Long, val world: World, val buildings: List<BuildingSpec>)

object CityGen {
    const val CELL = 54f
    const val BLOCK_HALF = 16f
    const val SIDEWALK = 4.5f
    const val GRID = 2
    const val FLOOR_HEIGHT = 3.05f

    private val palettes = arrayOf(
        floatArrayOf(0.83f, 0.78f, 0.66f),
        floatArrayOf(0.67f, 0.42f, 0.35f),
        floatArrayOf(0.72f, 0.74f, 0.76f),
        floatArrayOf(0.88f, 0.86f, 0.79f),
        floatArrayOf(0.56f, 0.61f, 0.68f),
        floatArrayOf(0.76f, 0.60f, 0.42f),
        floatArrayOf(0.62f, 0.66f, 0.58f)
    )

    fun generate(seed: Long): City {
        val rng = Rng(seed)
        val w = World()
        w.kind = WorldKind.STREET
        w.ambient = 0.52f
        w.skyR = 0.60f
        w.skyG = 0.75f
        w.skyB = 0.93f
        w.fogStart = 90f
        w.fogEnd = 340f
        w.tintR = 1f
        w.tintG = 1f
        w.tintB = 1f

        // asphalt everywhere (textured), sidewalks on top
        w.tex.rectYTex(-500f, -500f, 500f, 500f, 0f, 0.32f, 0.33f, 0.35f, TexLayer.ASPHALT, 0.125f)
        w.flat(-500f, -500f, 500f, 500f, 0f)

        val buildings = ArrayList<BuildingSpec>()
        for (gx in -GRID..GRID) {
            for (gz in -GRID..GRID) {
                buildBlock(w, rng, gx, gz, buildings)
            }
        }

        roadMarks(w)
        streetProps(w, rng)

        // spawn right in front of a central entrance
        val start = pickSpawn(buildings)
        if (start != null) {
            w.spawnX = start.doorFrontX()
            w.spawnZ = start.doorFrontZ()
            w.spawnY = 0.14f
            w.spawnYaw = when (start.doorSide) {
                0 -> 3.14159f
                2 -> 0f
                1 -> 1.5708f
                else -> -1.5708f
            }
            // stand a little bit away from the door
            val away = 5.0f
            if (start.doorSide == 0) w.spawnZ -= away
            if (start.doorSide == 2) w.spawnZ += away
            if (start.doorSide == 1) w.spawnX += away
            if (start.doorSide == 3) w.spawnX -= away
        }
        w.title = "Город"
        w.hint = "Джойстик слева — идти, справа — смотреть. Подойдите к двери подъезда."
        return City(seed, w, buildings)
    }

    private fun pickSpawn(buildings: List<BuildingSpec>): BuildingSpec? {
        var best: BuildingSpec? = null
        var bestD = 1e9f
        for (b in buildings) {
            val cx = (b.x0 + b.x1) * 0.5f
            val cz = (b.z0 + b.z1) * 0.5f
            val d = cx * cx + cz * cz
            if (d < bestD) {
                bestD = d
                best = b
            }
        }
        return best
    }

    private fun buildBlock(w: World, rng: Rng, gx: Int, gz: Int, out: MutableList<BuildingSpec>) {
        val cx = gx * CELL
        val cz = gz * CELL
        val oh = BLOCK_HALF
        val sw = SIDEWALK
        // sidewalk slab
        w.tex.boxTex(cx - oh - sw, 0f, cz - oh - sw, cx + oh + sw, 0.15f, cz + oh + sw, 0.80f, 0.79f, 0.76f, TexLayer.SIDEWALK, 0.5f)
        w.flat(cx - oh - sw, cz - oh - sw, cx + oh + sw, cz + oh + sw, 0.15f)
        // inner yard: grass
        w.mesh.rectY(cx - oh, cz - oh, cx + oh, cz + oh, 0.16f, true, 0.34f, 0.44f, 0.28f)

        val layout = rng.pick(3)
        val lots = ArrayList<FloatArray>()
        when (layout) {
            0 -> lots.add(floatArrayOf(cx - 12.5f, cz - 12.5f, cx + 12.5f, cz + 12.5f))
            1 -> {
                lots.add(floatArrayOf(cx - 12.5f, cz - 13.5f, cx + 12.5f, cz - 0.6f))
                lots.add(floatArrayOf(cx - 12.5f, cz + 0.6f, cx + 12.5f, cz + 13.5f))
            }
            else -> {
                for (sx in 0..1) {
                    for (sz in 0..1) {
                        val bx0 = if (sx == 0) cx - 13.5f else cx + 0.8f
                        val bx1 = if (sx == 0) cx - 0.8f else cx + 13.5f
                        val bz0 = if (sz == 0) cz - 13.5f else cz + 0.8f
                        val bz1 = if (sz == 0) cz - 0.8f else cz + 13.5f
                        lots.add(floatArrayOf(bx0, bz0, bx1, bz1))
                    }
                }
            }
        }

        for (lot in lots) {
            val x0 = lot[0]
            val z0 = lot[1]
            val x1 = lot[2]
            val z1 = lot[3]
            val lcx = (x0 + x1) * 0.5f
            val lcz = (z0 + z1) * 0.5f
            // door faces away from the block centre
            val dx = lcx - cx
            val dz = lcz - cz
            val side: Int
            val center: Float
            if (abs(dx) > abs(dz)) {
                if (dx > 0) { side = 1; center = lerp(z0 + 1.6f, z1 - 1.6f, rng.nextFloat()) }
                else { side = 3; center = lerp(z0 + 1.6f, z1 - 1.6f, rng.nextFloat()) }
            } else if (abs(dz) > 0.01f) {
                if (dz > 0) { side = 2; center = lerp(x0 + 1.6f, x1 - 1.6f, rng.nextFloat()) }
                else { side = 0; center = lerp(x0 + 1.6f, x1 - 1.6f, rng.nextFloat()) }
            } else {
                side = rng.pick(4)
                center = if (side == 0 || side == 2) (x0 + x1) * 0.5f else (z0 + z1) * 0.5f
            }

            val dist = max(abs(gx), abs(gz))
            val floors = if (dist <= 1) rng.range(6, 11) else rng.range(3, 7)
            val pal = palettes[rng.pick(palettes.size)]
            val id = out.size
            val spec = BuildingSpec(
                id, rng.nextLong(), "Дом ${id + 1}",
                x0, z0, x1, z1, floors,
                rng.range(2, 4),
                side, center, 1.25f,
                pal[0], pal[1], pal[2]
            )
            out.add(spec)
            paintBuilding(w, rng, spec)
        }
    }

    private fun paintBuilding(w: World, rng: Rng, b: BuildingSpec) {
        val x0 = b.x0
        val z0 = b.z0
        val x1 = b.x1
        val z1 = b.z1
        val h = b.height
        val fh = FLOOR_HEIGHT
        val cr = b.colorR
        val cg = b.colorG
        val cb = b.colorB

        // facade material comes from the building seed: 4 styles x 2 variants
        val style = ((b.seed ushr 5) and 3L).toInt()
        val variant = ((b.seed ushr 9) and 1L).toInt()
        val wallLayer = TexLayer.facade(style, variant)

        w.tex.boxTex(x0, 0f, z0, x1, h, z1, cr, cg, cb, wallLayer, 0.42f)
        w.tex.boxTex(x0, h, z0, x1, h + 0.06f, z1, 0.80f, 0.79f, 0.76f, TexLayer.ROOF, 0.3f)
        w.solid(x0, 0f, z0, x1, h, z1)

        // roof parapet + details
        w.mesh.box(x0, h, z0, x1, h + 0.7f, z0 + 0.5f, cr * 0.8f, cg * 0.8f, cb * 0.8f)
        w.mesh.box(x0, h, z1 - 0.5f, x1, h + 0.7f, z1, cr * 0.8f, cg * 0.8f, cb * 0.8f)
        w.mesh.box(x0, h, z0 + 0.5f, x0 + 0.5f, h + 0.7f, z1 - 0.5f, cr * 0.8f, cg * 0.8f, cb * 0.8f)
        w.mesh.box(x1 - 0.5f, h, z0 + 0.5f, x1, h + 0.7f, z1 - 0.5f, cr * 0.8f, cg * 0.8f, cb * 0.8f)
        val rcx = (x0 + x1) * 0.5f
        val rcz = (z0 + z1) * 0.5f
        w.mesh.box(rcx - 2.2f, h, rcz - 1.6f, rcx + 2.2f, h + 1.8f, rcz + 1.6f, 0.70f, 0.70f, 0.68f)
        w.mesh.box(rcx + 1f, h, rcz + 1f, rcx + 1.12f, h + 4.5f, rcz + 1.12f, 0.35f, 0.35f, 0.38f)

        // floor cornices
        for (f in 1 until b.floors) {
            val y = f * fh
            w.tex.boxTex(x0 - 0.09f, y - 0.09f, z0 - 0.09f, x1 + 0.09f, y, z1 + 0.09f, cr * 0.92f, cg * 0.92f, cb * 0.92f, wallLayer, 0.42f)
        }

        // corner pilasters
        val pw = 0.45f
        w.tex.boxTex(x0 - 0.12f, 0f, z0 - 0.12f, x0 + pw, h, z0 + pw, cr * 0.9f, cg * 0.9f, cb * 0.9f, wallLayer, 0.42f)
        w.tex.boxTex(x1 - pw, 0f, z0 - 0.12f, x1 + 0.12f, h, z0 + pw, cr * 0.9f, cg * 0.9f, cb * 0.9f, wallLayer, 0.42f)
        w.tex.boxTex(x0 - 0.12f, 0f, z1 - pw, x0 + pw, h, z1 + 0.12f, cr * 0.9f, cg * 0.9f, cb * 0.9f, wallLayer, 0.42f)
        w.tex.boxTex(x1 - pw, 0f, z1 - pw, x1 + 0.12f, h, z1 + 0.12f, cr * 0.9f, cg * 0.9f, cb * 0.9f, wallLayer, 0.42f)

        for (side in 0..3) {
            val len = if (side == 0 || side == 2) (x1 - x0) else (z1 - z0)
            val n = max(1, ((len - 2.4f) / 2.7f).toInt())
            val step = len / n
            for (f in 0 until b.floors) {
                val wy0 = if (f == 0) 0.7f else f * fh + 1.05f
                val wy1 = if (f == 0) 2.65f else f * fh + 2.55f
                val ww = if (f == 0) 1.9f else 1.35f
                for (i in 0 until n) {
                    val along = step * (i + 0.5f)
                    val c = if (side == 0 || side == 2) x0 + along else z0 + along
                    val isDoorSlot = (f == 0) && (side == b.doorSide) && abs(c - b.doorCenter) < b.doorWidth * 0.9f + 0.5f
                    if (isDoorSlot) continue
                    drawWindow(w, rng, b, side, c, wy0, wy1, ww)
                }
            }
        }

        // entrance door
        drawEntrance(w, b)

        // number plate above the door
        val px: Float
        val pz: Float
        val nx: Float
        val nz: Float
        when (b.doorSide) {
            0 -> { px = b.doorCenter; pz = z0 - 0.05f; nx = 0f; nz = -1f }
            2 -> { px = b.doorCenter; pz = z1 + 0.05f; nx = 0f; nz = 1f }
            1 -> { px = x1 + 0.05f; pz = b.doorCenter; nx = 1f; nz = 0f }
            else -> { px = x0 - 0.05f; pz = b.doorCenter; nx = -1f; nz = 0f }
        }
        if (b.doorSide == 0 || b.doorSide == 2) {
            w.mesh.quad(
                px - 0.55f, 2.55f, pz - 0.05f * nz, px + 0.55f, 2.55f, pz - 0.05f * nz,
                px + 0.55f, 3.35f, pz - 0.05f * nz, px - 0.55f, 3.35f, pz - 0.05f * nz,
                nx, 0f, nz, 0.10f, 0.35f, 0.55f
            )
        } else {
            w.mesh.quad(
                px - 0.05f * nx, 2.55f, pz - 0.55f, px - 0.05f * nx, 2.55f, pz + 0.55f,
                px - 0.05f * nx, 3.35f, pz + 0.55f, px - 0.05f * nx, 3.35f, pz - 0.55f,
                nx, 0f, nz, 0.10f, 0.35f, 0.55f
            )
        }
    }

    private fun drawWindow(
        w: World, rng: Rng, b: BuildingSpec, side: Int,
        along: Float, wy0: Float, wy1: Float, ww: Float
    ) {
        val isLit = rng.chance(0.14f)
        val frameR = 0.93f
        val frameG = 0.92f
        val frameB = 0.88f
        val gr: Float
        val gg: Float
        val gb: Float
        if (isLit) {
            gr = 0.98f
            gg = 0.88f
            gb = 0.62f
        } else {
            val t = rng.range(0.05f, 0.16f)
            gr = 0.16f + t
            gg = 0.24f + t
            gb = 0.34f + t
        }
        val hw = ww * 0.5f
        when (side) {
            0 -> {
                val z = b.z0 - 0.05f
                w.mesh.quad(along - hw - 0.09f, wy0 - 0.09f, z, along + hw + 0.09f, wy0 - 0.09f, z,
                    along + hw + 0.09f, wy1 + 0.09f, z, along - hw - 0.09f, wy1 + 0.09f, z,
                    0f, 0f, -1f, frameR, frameG, frameB)
                w.mesh.quad(along - hw, wy0, z - 0.055f, along + hw, wy0, z - 0.055f,
                    along + hw, wy1, z - 0.055f, along - hw, wy1, z - 0.055f,
                    if (isLit) 0f else 0f, 0f, if (isLit) 0f else -1f, gr, gg, gb)
            }
            2 -> {
                val z = b.z1 + 0.05f
                w.mesh.quad(along + hw + 0.09f, wy0 - 0.09f, z, along - hw - 0.09f, wy0 - 0.09f, z,
                    along - hw - 0.09f, wy1 + 0.09f, z, along + hw + 0.09f, wy1 + 0.09f, z,
                    0f, 0f, 1f, frameR, frameG, frameB)
                w.mesh.quad(along + hw, wy0, z + 0.055f, along - hw, wy0, z + 0.055f,
                    along - hw, wy1, z + 0.055f, along + hw, wy1, z + 0.055f,
                    if (isLit) 0f else 0f, 0f, if (isLit) 0f else 1f, gr, gg, gb)
            }
            1 -> {
                val x = b.x1 + 0.05f
                w.mesh.quad(x, wy0 - 0.09f, along - hw - 0.09f, x, wy0 - 0.09f, along + hw + 0.09f,
                    x, wy1 + 0.09f, along + hw + 0.09f, x, wy1 + 0.09f, along - hw - 0.09f,
                    1f, 0f, 0f, frameR, frameG, frameB)
                w.mesh.quad(x + 0.055f, wy0, along - hw, x + 0.055f, wy0, along + hw,
                    x + 0.055f, wy1, along + hw, x + 0.055f, wy1, along - hw,
                    if (isLit) 0f else 1f, 0f, 0f, gr, gg, gb)
            }
            else -> {
                val x = b.x0 - 0.05f
                w.mesh.quad(x, wy0 - 0.09f, along + hw + 0.09f, x, wy0 - 0.09f, along - hw - 0.09f,
                    x, wy1 + 0.09f, along - hw - 0.09f, x, wy1 + 0.09f, along + hw + 0.09f,
                    -1f, 0f, 0f, frameR, frameG, frameB)
                w.mesh.quad(x - 0.055f, wy0, along + hw, x - 0.055f, wy0, along - hw,
                    x - 0.055f, wy1, along - hw, x - 0.055f, wy1, along + hw,
                    if (isLit) 0f else -1f, 0f, 0f, gr, gg, gb)
            }
        }
        if (rng.chance(0.22f) && wy0 > 1f) {
            // small balcony
            val depth = 0.85f
            val yb = wy0 - 0.13f
            when (side) {
                0 -> {
                    w.mesh.box(along - hw - 0.15f, yb, b.z0 - depth, along + hw + 0.15f, yb + 0.12f, b.z0, 0.80f, 0.80f, 0.78f)
                    w.mesh.box(along - hw - 0.15f, yb + 0.12f, b.z0 - depth, along + hw + 0.15f, yb + 0.95f, b.z0 - depth + 0.08f, 0.85f, 0.85f, 0.83f)
                }
                2 -> {
                    w.mesh.box(along - hw - 0.15f, yb, b.z1, along + hw + 0.15f, yb + 0.12f, b.z1 + depth, 0.80f, 0.80f, 0.78f)
                    w.mesh.box(along - hw - 0.15f, yb + 0.12f, b.z1 + depth - 0.08f, along + hw + 0.15f, yb + 0.95f, b.z1 + depth, 0.85f, 0.85f, 0.83f)
                }
                1 -> {
                    w.mesh.box(b.x1, yb, along - hw - 0.15f, b.x1 + depth, yb + 0.12f, along + hw + 0.15f, 0.80f, 0.80f, 0.78f)
                    w.mesh.box(b.x1 + depth - 0.08f, yb + 0.12f, along - hw - 0.15f, b.x1 + depth, yb + 0.95f, along + hw + 0.15f, 0.85f, 0.85f, 0.83f)
                }
                else -> {
                    w.mesh.box(b.x0 - depth, yb, along - hw - 0.15f, b.x0, yb + 0.12f, along + hw + 0.15f, 0.80f, 0.80f, 0.78f)
                    w.mesh.box(b.x0 - depth, yb + 0.12f, along - hw - 0.15f, b.x0 - depth + 0.08f, yb + 0.95f, along + hw + 0.15f, 0.85f, 0.85f, 0.83f)
                }
            }
        }
    }

    private fun drawEntrance(w: World, b: BuildingSpec) {
        val dw = b.doorWidth
        val c = b.doorCenter
        val frameR = 0.55f
        val frameG = 0.42f
        val frameB = 0.28f
        when (b.doorSide) {
            0 -> {
                val z = b.z0 - 0.04f
                w.mesh.quad(c - dw * 0.5f - 0.14f, 0f, z, c + dw * 0.5f + 0.14f, 0f, z,
                    c + dw * 0.5f + 0.14f, 2.55f, z, c - dw * 0.5f - 0.14f, 2.55f, z, 0f, 0f, -1f, frameR, frameG, frameB)
                w.mesh.quad(c - dw * 0.5f, 0f, z - 0.02f, c + dw * 0.5f, 0f, z - 0.02f,
                    c + dw * 0.5f, 2.2f, z - 0.02f, c - dw * 0.5f, 2.2f, z - 0.02f, 0f, 0f, -1f, 0.20f, 0.30f, 0.26f)
                w.mesh.box(c - 1.0f, 0f, b.z0 - 1.1f, c + 1.0f, 0.2f, b.z0, 0.62f, 0.61f, 0.58f)
                w.flat(c - 1.0f, b.z0 - 1.1f, c + 1.0f, b.z0, 0.2f)
                w.mesh.box(c - 1.2f, 2.7f, b.z0 - 1.3f, c + 1.2f, 2.95f, b.z0, 0.35f, 0.33f, 0.30f)
                w.interact(c, 1.0f, b.z0 - 1.2f, "Войти в ${b.label}, подъезд ${b.id + 1}", InteractKind.ENTER_BUILDING, b.id, 0)
            }
            2 -> {
                val z = b.z1 + 0.04f
                w.mesh.quad(c + dw * 0.5f + 0.14f, 0f, z, c - dw * 0.5f - 0.14f, 0f, z,
                    c - dw * 0.5f - 0.14f, 2.55f, z, c + dw * 0.5f + 0.14f, 2.55f, z, 0f, 0f, 1f, frameR, frameG, frameB)
                w.mesh.quad(c + dw * 0.5f, 0f, z + 0.02f, c - dw * 0.5f, 0f, z + 0.02f,
                    c - dw * 0.5f, 2.2f, z + 0.02f, c + dw * 0.5f, 2.2f, z + 0.02f, 0f, 0f, 1f, 0.20f, 0.30f, 0.26f)
                w.mesh.box(c - 1.0f, 0f, b.z1, c + 1.0f, 0.2f, b.z1 + 1.1f, 0.62f, 0.61f, 0.58f)
                w.flat(c - 1.0f, b.z1, c + 1.0f, b.z1 + 1.1f, 0.2f)
                w.mesh.box(c - 1.2f, 2.7f, b.z1, c + 1.2f, 2.95f, b.z1 + 1.3f, 0.35f, 0.33f, 0.30f)
                w.interact(c, 1.0f, b.z1 + 1.2f, "Войти в ${b.label}, подъезд ${b.id + 1}", InteractKind.ENTER_BUILDING, b.id, 0)
            }
            1 -> {
                val x = b.x1 + 0.04f
                w.mesh.quad(x, 0f, c + dw * 0.5f + 0.14f, x, 0f, c - dw * 0.5f - 0.14f,
                    x, 2.55f, c - dw * 0.5f - 0.14f, x, 2.55f, c + dw * 0.5f + 0.14f, 1f, 0f, 0f, frameR, frameG, frameB)
                w.mesh.quad(x + 0.02f, 0f, c + dw * 0.5f, x + 0.02f, 0f, c - dw * 0.5f,
                    x + 0.02f, 2.2f, c - dw * 0.5f, x + 0.02f, 2.2f, c + dw * 0.5f, 1f, 0f, 0f, 0.20f, 0.30f, 0.26f)
                w.mesh.box(b.x1, 0f, c - 1.0f, b.x1 + 1.1f, 0.2f, c + 1.0f, 0.62f, 0.61f, 0.58f)
                w.flat(b.x1, c - 1.0f, b.x1 + 1.1f, c + 1.0f, 0.2f)
                w.mesh.box(b.x1, 2.7f, c - 1.2f, b.x1 + 1.3f, 2.95f, c + 1.2f, 0.35f, 0.33f, 0.30f)
                w.interact(b.x1 + 1.2f, 1.0f, c, "Войти в ${b.label}, подъезд ${b.id + 1}", InteractKind.ENTER_BUILDING, b.id, 0)
            }
            else -> {
                val x = b.x0 - 0.04f
                w.mesh.quad(x, 0f, c - dw * 0.5f - 0.14f, x, 0f, c + dw * 0.5f + 0.14f,
                    x, 2.55f, c + dw * 0.5f + 0.14f, x, 2.55f, c - dw * 0.5f - 0.14f, -1f, 0f, 0f, frameR, frameG, frameB)
                w.mesh.quad(x - 0.02f, 0f, c - dw * 0.5f, x - 0.02f, 0f, c + dw * 0.5f,
                    x - 0.02f, 2.2f, c + dw * 0.5f, x - 0.02f, 2.2f, c - dw * 0.5f, -1f, 0f, 0f, 0.20f, 0.30f, 0.26f)
                w.mesh.box(b.x0 - 1.1f, 0f, c - 1.0f, b.x0, 0.2f, c + 1.0f, 0.62f, 0.61f, 0.58f)
                w.flat(b.x0 - 1.1f, c - 1.0f, b.x0, c + 1.0f, 0.2f)
                w.mesh.box(b.x0 - 1.3f, 2.7f, c - 1.2f, b.x0, 2.95f, c + 1.2f, 0.35f, 0.33f, 0.30f)
                w.interact(b.x0 - 1.2f, 1.0f, c, "Войти в ${b.label}, подъезд ${b.id + 1}", InteractKind.ENTER_BUILDING, b.id, 0)
            }
        }
    }

    private fun roadMarks(w: World) {
        val roadCenters = ArrayList<Float>()
        for (g in -GRID until GRID) {
            roadCenters.add(g * CELL + CELL * 0.5f)
        }
        for (rc in roadCenters) {
            var z = -GRID * CELL - 20f
            val zEnd = GRID * CELL + 20f
            while (z < zEnd) {
                var blocked = false
                for (other in roadCenters) {
                    if (abs(z - other) < 11f) blocked = true
                }
                if (!blocked) {
                    w.mesh.rectY(rc - 0.12f, z, rc + 0.12f, z + 3.4f, 0.02f, true, 0.80f, 0.78f, 0.62f)
                }
                z += 7.5f
            }
            var x = -GRID * CELL - 20f
            val xEnd = GRID * CELL + 20f
            while (x < xEnd) {
                var blocked = false
                for (other in roadCenters) {
                    if (abs(x - other) < 11f) blocked = true
                }
                if (!blocked) {
                    w.mesh.rectY(x, rc - 0.12f, x + 3.4f, rc + 0.12f, 0.02f, true, 0.80f, 0.78f, 0.62f)
                }
                x += 7.5f
            }
        }
    }

    private fun streetProps(w: World, rng: Rng) {
        for (gx in -GRID..GRID) {
            for (gz in -GRID..GRID) {
                val cx = gx * CELL
                val cz = gz * CELL
                val edge = BLOCK_HALF + SIDEWALK
                // trees on the corners of the sidewalk
                for (sx in 0..1) {
                    for (sz in 0..1) {
                        if (!rng.chance(0.65f)) continue
                        val tx = cx + (if (sx == 0) -edge + 1.6f else edge - 1.6f)
                        val tz = cz + (if (sz == 0) -edge + 1.6f else edge - 1.6f)
                        tree(w, tx, tz, rng)
                    }
                }
                // street lamps
                if (rng.chance(0.9f)) {
                    val lx = cx + edge - 0.8f
                    val lz = cz - edge + 0.8f
                    lamp(w, lx, lz)
                }
                // bushes along the sidewalk
                for (i in 0 until rng.range(0, 3)) {
                    val bx = cx + rng.range(-edge + 1f, edge - 1f)
                    val bz = cz + (if (rng.chance(0.5f)) -edge + 1.2f else edge - 1.2f)
                    w.mesh.box(bx - 0.5f, 0.16f, bz - 0.4f, bx + 0.5f, 0.85f, bz + 0.4f, 0.26f, 0.40f, 0.22f)
                }
                // parked cars next to the curb
                for (i in 0 until rng.range(0, 3)) {
                    val vertical = rng.chance(0.5f)
                    if (vertical) {
                        val px = cx + edge + 1.6f
                        val pz = cz + rng.range(-edge + 4f, edge - 4f)
                        car(w, px, pz, vertical, rng)
                    } else {
                        val px = cx + rng.range(-edge + 4f, edge - 4f)
                        val pz = cz + edge + 1.6f
                        car(w, px, pz, vertical, rng)
                    }
                }
            }
        }
    }

    private fun tree(w: World, x: Float, z: Float, rng: Rng) {
        val th = rng.range(1.9f, 3.1f)
        w.mesh.box(x - 0.18f, 0.15f, z - 0.18f, x + 0.18f, 0.15f + th, z + 0.18f, 0.34f, 0.26f, 0.18f)
        val g = rng.range(0.24f, 0.40f)
        val g2 = rng.range(0.38f, 0.55f)
        w.mesh.box(x - 1.3f, th - 0.2f, z - 1.3f, x + 1.3f, th + 1.1f, z + 1.3f, 0.20f, g2, 0.22f)
        w.mesh.box(x - 0.95f, th + 1.0f, z - 0.95f, x + 0.95f, th + 2.0f, z + 0.95f, 0.22f, g2 + 0.06f, 0.24f)
        w.mesh.box(x - 0.55f, th + 1.9f, z - 0.55f, x + 0.55f, th + 2.7f, z + 0.55f, 0.26f, g + 0.42f, 0.26f)
        w.solid(x - 0.35f, 0f, z - 0.35f, x + 0.35f, 3f, z + 0.35f)
    }

    private fun lamp(w: World, x: Float, z: Float) {
        w.mesh.box(x - 0.09f, 0.15f, z - 0.09f, x + 0.09f, 5.4f, z + 0.09f, 0.30f, 0.30f, 0.33f)
        w.mesh.box(x - 0.09f, 5.3f, z - 1.5f, x + 0.09f, 5.45f, z + 0.09f, 0.30f, 0.30f, 0.33f)
        w.mesh.glowBox(x - 0.28f, 5.05f, z - 1.75f, x + 0.28f, 5.3f, z - 1.25f, 0.98f, 0.93f, 0.72f)
        w.solid(x - 0.2f, 0f, z - 0.2f, x + 0.2f, 5f, z + 0.2f)
    }

    private fun car(w: World, x: Float, z: Float, vertical: Boolean, rng: Rng) {
        val r = rng.range(0.15f, 0.85f)
        val g = rng.range(0.2f, 0.8f)
        val b = rng.range(0.25f, 0.85f)
        if (vertical) {
            w.mesh.box(x - 0.9f, 0.32f, z - 2.1f, x + 0.9f, 1.02f, z + 2.1f, r, g, b)
            w.mesh.box(x - 0.78f, 1.02f, z - 1.1f, x + 0.78f, 1.62f, z + 0.9f, r * 0.8f, g * 0.85f, b * 0.9f)
            w.mesh.box(x - 0.85f, 0.25f, z - 1.55f, x + 0.85f, 0.42f, z - 0.95f, 0.12f, 0.12f, 0.13f)
            w.mesh.box(x - 0.85f, 0.25f, z + 0.95f, x + 0.85f, 0.42f, z + 1.55f, 0.12f, 0.12f, 0.13f)
            w.mesh.glowBox(x - 0.7f, 0.62f, z - 2.12f, x - 0.15f, 0.86f, z - 2.05f, 0.95f, 0.92f, 0.75f)
            w.mesh.glowBox(x + 0.15f, 0.62f, z - 2.12f, x + 0.7f, 0.86f, z - 2.05f, 0.95f, 0.92f, 0.75f)
            w.solid(x - 0.95f, 0f, z - 2.15f, x + 0.95f, 1.6f, z + 2.15f)
        } else {
            w.mesh.box(x - 2.1f, 0.32f, z - 0.9f, x + 2.1f, 1.02f, z + 0.9f, r, g, b)
            w.mesh.box(x - 1.1f, 1.02f, z - 0.78f, x + 0.9f, 1.62f, z + 0.78f, r * 0.8f, g * 0.85f, b * 0.9f)
            w.mesh.box(x - 1.55f, 0.25f, z - 0.85f, x - 0.95f, 0.42f, z + 0.85f, 0.12f, 0.12f, 0.13f)
            w.mesh.box(x + 0.95f, 0.25f, z - 0.85f, x + 1.55f, 0.42f, z + 0.85f, 0.12f, 0.12f, 0.13f)
            w.mesh.glowBox(x - 2.12f, 0.62f, z - 0.7f, x - 2.05f, 0.86f, z - 0.15f, 0.95f, 0.92f, 0.75f)
            w.mesh.glowBox(x - 2.12f, 0.62f, z + 0.15f, x - 2.05f, 0.86f, z + 0.7f, 0.95f, 0.92f, 0.75f)
            w.solid(x - 2.15f, 0f, z - 0.95f, x + 2.15f, 1.6f, z + 0.95f)
        }
    }
}
