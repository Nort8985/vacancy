package com.nort8985.citygen

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/** Layers of the texture array. Geometry picks a layer and metres-based UVs. */
object TexLayer {
    const val PANEL_A = 0
    const val PANEL_B = 1
    const val BRICK_A = 2
    const val BRICK_B = 3
    const val MODERN_A = 4
    const val MODERN_B = 5
    const val PLASTER_A = 6
    const val PLASTER_B = 7
    const val ASPHALT = 8
    const val SIDEWALK = 9
    const val GRASS = 10
    const val ROOF = 11
    const val WALL_A = 12
    const val WALL_B = 13
    const val WALL_C = 14
    const val PARQUET = 15
    const val TILE = 16
    const val LAMINATE = 17
    const val CEILING = 18
    const val CONCRETE = 19
    const val COUNT = 20

    /** facade layer for a building: 4 material styles x 2 variants */
    fun facade(style: Int, variant: Int): Int = (style.coerceIn(0, 3)) * 2 + (variant and 1)
}

/**
 * All textures are painted at runtime on a Bitmap — no image assets in the APK.
 * They are "detail maps": light, low-contrast patterns, so the per-vertex colour of the
 * geometry still decides the palette of the house (that is how house variety works).
 */
object TexGen {
    const val SIZE = 256

    fun buildAll(): Array<Bitmap> {
        val list = ArrayList<Bitmap>(TexLayer.COUNT)
        for (style in 0..3) {
            for (variant in 0..1) list.add(facade(style, variant))
        }
        list.add(asphalt())
        list.add(sidewalk())
        list.add(grass())
        list.add(roof())
        list.add(wallpaper(0))
        list.add(wallpaper(1))
        list.add(wallpaper(2))
        list.add(parquet())
        list.add(tile())
        list.add(laminate())
        list.add(ceiling())
        list.add(concrete())
        return list.toTypedArray()
    }

    // ---------------------------------------------------------------- helpers

    private fun bmp(): Bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)

    private fun paint(color: Int): Paint = Paint().apply {
        this.color = color
        isAntiAlias = false
    }

    private fun Canvas.rect(x: Float, y: Float, w: Float, h: Float, color: Int) {
        drawRect(x, y, x + w, y + h, paint(color))
    }

    private fun Canvas.noise(rnd: Random, amount: Int, alphaMax: Int, dark: Boolean) {
        val p = Paint()
        for (i in 0 until amount) {
            val v = if (dark) 0 else 255
            p.color = (rnd.nextInt(alphaMax / 2, alphaMax) shl 24) or (v shl 16) or (v shl 8) or v
            val s = 1f + rnd.nextFloat() * 2f
            drawRect(rnd.nextFloat() * SIZE, rnd.nextFloat() * SIZE, s, s, p)
        }
    }

    private fun Canvas.grime(rnd: Random, drops: Int) {
        val p = Paint()
        for (i in 0 until drops) {
            val a = rnd.nextInt(6, 26)
            p.color = (a shl 24) or 0x101010
            val x = (rnd.nextFloat() * SIZE * 0.9f)
            val y = rnd.nextFloat() * SIZE * 0.6f
            val w = 1.5f + rnd.nextFloat() * 4f
            val h = SIZE * (0.15f + rnd.nextFloat() * 0.5f)
            val grad = LinearGradient(x, y, x, y + h, p.color, 0x00101010, Shader.TileMode.CLAMP)
            val gp = Paint().apply { shader = grad }
            drawRect(x, y, x + w, y + h, gp)
        }
    }

    private fun grey(v: Int): Int = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    private fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    // ---------------------------------------------------------------- facades

    private fun facade(style: Int, variant: Int): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(1000 + style * 137 + variant * 31)
        val base = when (style) {
            0 -> 196 + variant * 8      // панель
            1 -> 198 + variant * 6      // кирпич
            2 -> 150 + variant * 10     // модерн
            else -> 210 + variant * 6   // штукатурка
        }
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), grey(base))

        when (style) {
            0 -> {
                // concrete panels: 2 x 2 with joints
                val p = Paint()
                for (px in 0..1) {
                    for (py in 0..1) {
                        val v = base + rnd.nextInt(-8, 9)
                        p.color = grey(v)
                        c.drawRect(px * 128f + 2f, py * 128f + 2f, px * 128f + 126f, py * 128f + 126f, p)
                    }
                }
                val joint = paint(grey(base - 30))
                c.drawRect(0f, 0f, SIZE.toFloat(), 3f, joint)
                c.drawRect(0f, 126f, SIZE.toFloat(), 130f, joint)
                c.drawRect(0f, 252f, SIZE.toFloat(), 256f, joint)
                c.drawRect(0f, 0f, 3f, SIZE.toFloat(), joint)
                c.drawRect(126f, 0f, 130f, SIZE.toFloat(), joint)
                c.drawRect(252f, 0f, 256f, SIZE.toFloat(), joint)
                // panel bolts
                val bolt = paint(grey(base - 55))
                c.drawCircle(12f, 12f, 2.2f, bolt)
                c.drawCircle(244f, 244f, 2.2f, bolt)
            }
            1 -> {
                // brick: 8 px mortar, 24 px bricks, staggered
                val bh = 21f
                val bw = 52f
                c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), grey(base - 46))
                val p = Paint()
                var row = 0
                var y = 0f
                while (y < SIZE) {
                    val off = if (row % 2 == 0) 0f else -bw * 0.5f
                    var x = off
                    while (x < SIZE) {
                        val v = base + rnd.nextInt(-14, 15)
                        p.color = grey(v)
                        c.drawRect(x + 1.5f, y + 1.5f, x + bw - 1.5f, y + bh - 1.5f, p)
                        x += bw
                    }
                    y += bh
                    row++
                }
            }
            2 -> {
                // modern: dark plaster with horizontal strips
                val p = Paint()
                var y = 0f
                while (y < SIZE) {
                    p.color = grey(base + rnd.nextInt(-6, 8))
                    c.drawRect(0f, y, SIZE.toFloat(), y + 24f, p)
                    c.drawRect(0f, y + 24f, SIZE.toFloat(), y + 26f, paint(grey(base - 40)))
                    y += 32f
                }
            }
            else -> {
                // plaster with soft blotches
                val p = Paint()
                p.isAntiAlias = true
                for (i in 0 until 70) {
                    p.color = grey(base + rnd.nextInt(-12, 13))
                    val r = 8f + rnd.nextFloat() * 26f
                    c.drawCircle(rnd.nextFloat() * SIZE, rnd.nextFloat() * SIZE, r, p)
                }
                c.drawRect(0f, 250f, SIZE.toFloat(), 256f, paint(grey(base - 24)))
            }
        }

        c.noise(rnd, 2600, 26, true)
        c.grime(rnd, 10)
        // first floor: darker plinth band with a bit of graffiti-ish colour
        val plinthA = LinearGradient(0f, 214f, 0f, 256f, 0x30201a12, 0x00201a12, Shader.TileMode.CLAMP)
        c.drawRect(0f, 214f, SIZE.toFloat(), 256f, Paint().apply { shader = plinthA })
        return b
    }

    // ---------------------------------------------------------------- ground

    private fun asphalt(): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(7001)
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), grey(150))
        val p = Paint()
        for (i in 0 until 7000) {
            val v = rnd.nextInt(110, 190)
            p.color = (rnd.nextInt(40, 130) shl 24) or (v shl 16) or (v shl 8) or v
            val s = 1f + rnd.nextFloat() * 2.2f
            c.drawRect(rnd.nextFloat() * SIZE, rnd.nextFloat() * SIZE, s, s, p)
        }
        // patches + cracks
        for (i in 0 until 6) {
            p.color = (rnd.nextInt(30, 70) shl 24) or 0x303030
            c.drawCircle(rnd.nextFloat() * SIZE, rnd.nextFloat() * SIZE, 12f + rnd.nextFloat() * 30f, p)
        }
        val crack = Paint().apply {
            color = (120 shl 24) or 0x202020
            strokeWidth = 1.4f
            isAntiAlias = true
        }
        for (i in 0 until 4) {
            var x = rnd.nextFloat() * SIZE
            var y = rnd.nextFloat() * SIZE
            val path = android.graphics.Path()
            path.moveTo(x, y)
            for (k in 0 until 5) {
                x += rnd.nextFloat() * 30f - 15f
                y += rnd.nextFloat() * 30f - 15f
                path.lineTo(x, y)
            }
            c.drawPath(path, crack)
        }
        return b
    }

    private fun sidewalk(): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(7002)
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), grey(205))
        val p = Paint()
        // 4 x 4 плитки
        for (ty in 0..3) {
            for (tx in 0..3) {
                val v = 198 + rnd.nextInt(-10, 12)
                p.color = grey(v)
                c.drawRect(tx * 64f + 1.5f, ty * 64f + 1.5f, tx * 64f + 62.5f, ty * 64f + 62.5f, p)
            }
        }
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), 0x00000000)
        val joint = paint(grey(172))
        for (i in 0..4) {
            c.drawRect(i * 64f - 1f, 0f, i * 64f + 1f, SIZE.toFloat(), joint)
            c.drawRect(0f, i * 64f - 1f, SIZE.toFloat(), i * 64f + 1f, joint)
        }
        c.noise(rnd, 2200, 22, true)
        return b
    }

    private fun grass(): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(7003)
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), rgb(150, 172, 128))
        val p = Paint()
        for (i in 0 until 9000) {
            val g = rnd.nextInt(150, 205)
            p.color = (rnd.nextInt(80, 200) shl 24) or (rnd.nextInt(90, 150) shl 16) or (g shl 8) or rnd.nextInt(70, 120)
            val s = 1f + rnd.nextFloat() * 2f
            c.drawRect(rnd.nextFloat() * SIZE, rnd.nextFloat() * SIZE, s, s, p)
        }
        return b
    }

    private fun roof(): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(7004)
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), grey(168))
        val p = Paint()
        for (i in 0 until 5200) {
            val v = rnd.nextInt(140, 200)
            p.color = (rnd.nextInt(30, 90) shl 24) or (v shl 16) or (v shl 8) or v
            val s = 1f + rnd.nextFloat() * 2.4f
            c.drawRect(rnd.nextFloat() * SIZE, rnd.nextFloat() * SIZE, s, s, p)
        }
        val seam = paint(grey(140))
        c.drawRect(0f, 0f, SIZE.toFloat(), 2.5f, seam)
        c.drawRect(0f, 128f, SIZE.toFloat(), 130f, seam)
        c.drawRect(0f, 0f, 2.5f, SIZE.toFloat(), seam)
        c.drawRect(128f, 0f, 130f, SIZE.toFloat(), seam)
        return b
    }

    // ---------------------------------------------------------------- interiors

    private fun wallpaper(variant: Int): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(9000 + variant * 77)
        val base = intArrayOf(232, 214, 226)[variant]
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), grey(base))
        val p = Paint()
        when (variant) {
            0 -> {
                // stripes
                p.color = grey(base + 12)
                var x = 0f
                while (x < SIZE) {
                    c.drawRect(x, 0f, x + 14f, SIZE.toFloat(), p)
                    x += 32f
                }
            }
            1 -> {
                // small dots
                p.color = grey(base - 26)
                var y = 0f
                var row = 0
                while (y < SIZE) {
                    var x = if (row % 2 == 0) 8f else 24f
                    while (x < SIZE) {
                        c.drawCircle(x, y, 3.2f, p)
                        x += 32f
                    }
                    y += 32f
                    row++
                }
            }
            else -> {
                // soft texture
                p.isAntiAlias = true
                for (i in 0 until 300) {
                    p.color = grey(base + rnd.nextInt(-8, 9))
                    c.drawCircle(rnd.nextFloat() * SIZE, rnd.nextFloat() * SIZE, 4f + rnd.nextFloat() * 14f, p)
                }
            }
        }
        // floor line + grime near the bottom
        val grad = LinearGradient(0f, 236f, 0f, 256f, 0x22201c18, 0x00201c18, Shader.TileMode.CLAMP)
        c.drawRect(0f, 236f, SIZE.toFloat(), 256f, Paint().apply { shader = grad })
        c.noise(rnd, 900, 14, true)
        return b
    }

    private fun parquet(): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(9100)
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), rgb(196, 158, 106))
        val p = Paint()
        var row = 0
        var y = 0f
        val h = 32f
        while (y < SIZE) {
            var x = if (row % 2 == 0) 0f else -40f
            while (x < SIZE) {
                val v = rnd.nextInt(-22, 23)
                p.color = rgb(
                    (196 + v).coerceIn(0, 255),
                    (158 + v * 3 / 4).coerceIn(0, 255),
                    (106 + v / 2).coerceIn(0, 255)
                )
                c.drawRect(x + 1f, y + 1f, x + 63f, y + h - 1f, p)
                x += 64f
            }
            y += h
            row++
        }
        c.noise(rnd, 2000, 18, false)
        return b
    }

    private fun laminate(): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(9200)
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), rgb(186, 172, 146))
        val p = Paint()
        var y = 0f
        var row = 0
        while (y < SIZE) {
            val v = rnd.nextInt(-12, 13)
            p.color = rgb((186 + v).coerceIn(0, 255), (172 + v).coerceIn(0, 255), (146 + v).coerceIn(0, 255))
            c.drawRect(0f, y + 1f, SIZE.toFloat(), y + 42f, p)
            c.drawRect(0f, y + 42f, SIZE.toFloat(), y + 44f, paint(grey(150)))
            val off = if (row % 2 == 0) 90f else 190f
            c.drawRect(off, y, off + 2f, y + 44f, paint(grey(158)))
            y += 44f
            row++
        }
        c.noise(rnd, 1600, 16, false)
        return b
    }

    private fun tile(): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(9300)
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), grey(214))
        val p = Paint()
        for (ty in 0..3) {
            for (tx in 0..3) {
                val v = 226 + rnd.nextInt(-8, 7)
                p.color = grey(v)
                c.drawRect(tx * 64f + 2f, ty * 64f + 2f, tx * 64f + 62f, ty * 64f + 62f, p)
            }
        }
        c.noise(rnd, 700, 12, true)
        return b
    }

    private fun ceiling(): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(9400)
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), grey(238))
        c.noise(rnd, 900, 10, true)
        return b
    }

    private fun concrete(): Bitmap {
        val b = bmp()
        val c = Canvas(b)
        val rnd = Random(9500)
        c.rect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), grey(186))
        c.noise(rnd, 3200, 22, true)
        c.grime(rnd, 6)
        return b
    }
}

/**
 * One GL_TEXTURE_2D_ARRAY holding every material. Layers wrap independently with
 * GL_REPEAT, so a wall can tile a tile from layer N without bleeding into N+1.
 */
class TextureArray {
    var id = 0
        private set
    var layers = 0
        private set

    fun init(bitmaps: Array<Bitmap>) {
        val s = TexGen.SIZE
        layers = bitmaps.size
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        id = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, id)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_2D_ARRAY, 0, GLES30.GL_RGBA8,
            s, s, layers, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
        )
        val buf = ByteBuffer.allocateDirect(s * s * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until layers) {
            buf.clear()
            bitmaps[i].copyPixelsToBuffer(buf)
            buf.position(0)
            GLES30.glTexSubImage3D(
                GLES30.GL_TEXTURE_2D_ARRAY, 0, 0, 0, i, s, s, 1,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
            )
            bitmaps[i].recycle()
        }
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
    }

    fun bind(unit: Int) {
        if (id == 0) return
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, id)
    }
}
