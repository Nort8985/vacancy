package com.nort8985.citygen

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils

/**
 * A tiny monospace bitmap atlas rendered at startup with the platform font.
 * Cells are 32x32, atlas is 512x512 (16x16 cells).
 * The last cell is a solid white block used for untextured rectangles.
 */
class FontAtlas {
    val cols = 16
    val cell = 64
    val atlasSize = 1024
    var tex = 0
        private set
    private val map = HashMap<Char, Int>()

    fun build() {
        val bmp = Bitmap.createBitmap(atlasSize, atlasSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        paint.textSize = 50f
        paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        paint.textAlign = Paint.Align.LEFT

        var idx = 0
        for (c in 32..126) {
            put(canvas, paint, c.toChar(), idx)
            idx++
        }
        for (c in 0x410..0x44F) {
            put(canvas, paint, c.toChar(), idx)
            idx++
        }
        put(canvas, paint, '\u0401', idx)
        idx++
        put(canvas, paint, '\u0451', idx)
        idx++
        // a few extra symbols used by the UI
        val extras = charArrayOf('\u2116', '\u00b7', '\u2014', '\u00ab', '\u00bb', '%', '+', '/')
        for (e in extras) {
            put(canvas, paint, e, idx)
            idx++
        }

        // solid white cell
        val solid = Paint()
        solid.color = Color.WHITE
        val sIdx = 255
        val sc = sIdx % cols
        val sr = sIdx / cols
        canvas.drawRect(
            (sc * cell).toFloat(), (sr * cell).toFloat(),
            ((sc + 1) * cell).toFloat(), ((sr + 1) * cell).toFloat(), solid
        )

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        tex = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        bmp.recycle()
    }

    private fun put(canvas: Canvas, paint: Paint, ch: Char, idx: Int) {
        val c = idx % cols
        val r = idx / cols
        canvas.drawText(ch.toString(), (c * cell + 4).toFloat(), (r * cell + 52).toFloat(), paint)
        map[ch] = idx
    }

    fun cellOf(ch: Char): Int {
        val v = map[ch]
        if (v != null) return v
        val q = map['?']
        return if (q != null) q else 0
    }

    /**
     * uv of the solid white cell centre. Bitmaps are uploaded row 0 first, so t = 0 is the
     * TOP of the atlas image - no vertical flip is needed for the texture coordinates.
     */
    fun solidUV(out: FloatArray) {
        val u = (255 % cols * cell + cell * 0.5f) / atlasSize
        val v = (255 / cols * cell + cell * 0.5f) / atlasSize
        out[0] = u
        out[1] = v
        out[2] = u
        out[3] = v
    }

    /** glyph uv; output u0, v(bottom), u1, v(top) */
    fun glyphUV(ch: Char, out: FloatArray) {
        val idx = cellOf(ch)
        val c = idx % cols
        val r = idx / cols
        val half = 0.5f / atlasSize
        out[0] = (c * cell).toFloat() / atlasSize + half
        out[1] = ((r + 1) * cell).toFloat() / atlasSize - half
        out[2] = ((c + 1) * cell).toFloat() / atlasSize - half
        out[3] = (r * cell).toFloat() / atlasSize + half
    }
}
