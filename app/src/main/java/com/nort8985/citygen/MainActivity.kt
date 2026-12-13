package com.nort8985.citygen

import android.app.Activity
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.sqrt
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

class MainActivity : Activity() {

    private lateinit var surface: GLSurfaceView
    private lateinit var game: Game
    private val input = Input()
    private val font = FontAtlas()

    private var ready = false
    private var movePointer = -1
    private var lookPointer = -1
    private var lastLookX = 0f
    private var lastLookY = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        )

        try {
            game = Game(System.nanoTime() and 0x7ffffffL)
        } catch (t: Throwable) {
            val tv = android.widget.TextView(this)
            tv.text = "Не удалось сгенерировать город:\n\n" + android.util.Log.getStackTraceString(t)
            tv.setTextColor(0xFFFFFFFF.toInt())
            tv.setBackgroundColor(0xFF101418.toInt())
            tv.textSize = 12f
            tv.setPadding(32, 64, 32, 32)
            setContentView(tv)
            return
        }

        surface = GLSurfaceView(this)
        surface.setEGLContextClientVersion(3)
        surface.setEGLConfigChooser(FallbackConfigChooser())
        surface.setRenderer(GameRenderer(game, font, input))
        surface.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        surface.setOnTouchListener { _, ev -> handleTouch(ev) }

        setContentView(surface)
        ready = true
        hideSystemUi()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun hideSystemUi() {
        var flags = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN)
        if (Build.VERSION.SDK_INT >= 19) {
            flags = flags or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        window.decorView.systemUiVisibility = flags
    }

    private fun handleTouch(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                handleDown(ev.getPointerId(i), ev.getX(i), ev.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until ev.pointerCount) {
                    val id = ev.getPointerId(i)
                    val x = ev.getX(i)
                    val y = ev.getY(i)
                    if (id == movePointer) {
                        updateStick(x, y)
                    } else if (id == lookPointer) {
                        input.lookDX += x - lastLookX
                        input.lookDY += y - lastLookY
                        lastLookX = x
                        lastLookY = y
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                releasePointer(ev.getPointerId(ev.actionIndex))
            }
            MotionEvent.ACTION_CANCEL -> {
                movePointer = -1
                lookPointer = -1
                input.joyActive = false
                input.moveX = 0f
                input.moveZ = 0f
            }
        }
        return true
    }

    private fun handleDown(id: Int, x: Float, y: Float) {
        // HUD buttons first
        if (Hud.actionVisible) {
            val dx = x - Hud.actionX
            val dy = y - Hud.actionY
            if (dx * dx + dy * dy < Hud.actionR * Hud.actionR) {
                input.actionTapped = true
                return
            }
        }
        val cdx = x - Hud.cityX
        val cdy = y - Hud.cityY
        if (cdx * cdx + cdy * cdy < Hud.cityR * Hud.cityR) {
            input.newCityTapped = true
            return
        }
        val ldx = x - Hud.lookX
        val ldy = y - Hud.lookY
        if (Hud.lookR > 0f && ldx * ldx + ldy * ldy < Hud.lookR * Hud.lookR) {
            input.sensTapped = true
            return
        }
        if (x < Hud.width * 0.45f) {
            if (movePointer >= 0) return
            movePointer = id
            input.joyActive = true
            input.joyStartX = x
            input.joyStartY = y
            input.joyX = x
            input.joyY = y
            input.moveX = 0f
            input.moveZ = 0f
        } else {
            if (lookPointer >= 0) return
            lookPointer = id
            lastLookX = x
            lastLookY = y
        }
    }

    private fun updateStick(x: Float, y: Float) {
        var dx = x - input.joyStartX
        var dy = y - input.joyStartY
        val r = if (input.joyR < 20f) 20f else input.joyR
        val d = sqrt(dx * dx + dy * dy)
        if (d > r) {
            // slide the base so the stick keeps following the thumb instead of sticking to the rim
            val k = (d - r) / d
            input.joyStartX += dx * k
            input.joyStartY += dy * k
            dx = x - input.joyStartX
            dy = y - input.joyStartY
        }
        input.joyX = input.joyStartX + dx
        input.joyY = input.joyStartY + dy
        input.moveX = dx / r
        input.moveZ = -dy / r
    }

    private fun releasePointer(id: Int) {
        if (id == movePointer) {
            movePointer = -1
            input.joyActive = false
            input.moveX = 0f
            input.moveZ = 0f
        }
        if (id == lookPointer) {
            lookPointer = -1
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (ready && game.onBack()) return
        super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        if (ready) surface.onResume()
        hideSystemUi()
    }

    override fun onPause() {
        super.onPause()
        if (ready) surface.onPause()
    }
}

/**
 * Tries RGBA8888 + 24 bit depth first (crisp depth buffer, no z-fighting on facades),
 * then falls back to 16 bit and finally to whatever the driver offers.
 */
class FallbackConfigChooser : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        val candidates = arrayOf(
            intArrayOf(0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3021, 8, 0x3025, 24, 0x3038),
            intArrayOf(0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3021, 8, 0x3025, 16, 0x3038),
            intArrayOf(0x3024, 5, 0x3023, 6, 0x3022, 5, 0x3025, 16, 0x3038),
            intArrayOf(0x3025, 16, 0x3038)
        )
        for (attrs in candidates) {
            val configs = arrayOfNulls<EGLConfig>(1)
            val num = IntArray(1)
            val ok = egl.eglChooseConfig(display, attrs, configs, 1, num)
            if (ok && num[0] > 0) {
                val cfg = configs[0]
                if (cfg != null) return cfg
            }
        }
        throw IllegalStateException("no suitable EGL config")
    }
}
