package com.nort8985.citygen

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class GameRenderer(
    private val game: Game,
    private val font: FontAtlas,
    private val input: Input
) : GLSurfaceView.Renderer {

    private var program = 0
    private var gpu = GpuMesh()
    private var gpuTex = GpuMesh()
    private val textures = TextureArray()
    private var ui: UiRenderer? = null

    private var uMvp = -1
    private var uEye = -1
    private var uLightDir = -1
    private var uSky = -1
    private var uAmbient = -1
    private var uFogStart = -1
    private var uFogEnd = -1
    private var uTint = -1
    private var uTexOn = -1
    private var uTex = -1

    private val proj = FloatArray(16)
    private val viewM = FloatArray(16)
    private val vp = FloatArray(16)

    private var lastTime = 0L
    private var width = 1
    private var height = 1
    private var fpsAcc = 0f
    private var fpsFrames = 0
    private var fps = 60f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = GlUtil.program(Shaders.WORLD_VS, Shaders.WORLD_FS)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uEye = GLES30.glGetUniformLocation(program, "uEye")
        uLightDir = GLES30.glGetUniformLocation(program, "uLightDir")
        uSky = GLES30.glGetUniformLocation(program, "uSky")
        uAmbient = GLES30.glGetUniformLocation(program, "uAmbient")
        uFogStart = GLES30.glGetUniformLocation(program, "uFogStart")
        uFogEnd = GLES30.glGetUniformLocation(program, "uFogEnd")
        uTint = GLES30.glGetUniformLocation(program, "uTint")
        uTexOn = GLES30.glGetUniformLocation(program, "uTexOn")
        uTex = GLES30.glGetUniformLocation(program, "uTex")

        textures.init(TexGen.buildAll())

        font.build()
        val u = UiRenderer(font)
        u.init()
        ui = u

        gpu = GpuMesh()
        gpuTex = GpuMesh()
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        game.needsUpload = true
        lastTime = 0L
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = if (w < 1) 1 else w
        height = if (h < 1) 1 else h
        GLES30.glViewport(0, 0, width, height)
        input.joyR = (minOf(width, height) * 0.16f).coerceAtLeast(60f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        if (lastTime == 0L) lastTime = now
        var dt = (now - lastTime) / 1000000000f
        lastTime = now
        if (dt > 0.08f) dt = 0.08f
        if (dt < 0.0005f) dt = 0.0005f

        fpsAcc += dt
        fpsFrames++
        if (fpsAcc > 0.5f) {
            fps = fpsFrames / fpsAcc
            fpsAcc = 0f
            fpsFrames = 0
        }

        game.update(dt, input)
        if (game.needsUpload) {
            gpu.upload(game.world.mesh)
            gpuTex.upload(game.world.tex)
            game.needsUpload = false
        }

        val w = game.world
        GLES30.glClearColor(w.skyR, w.skyG, w.skyB, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)

        val aspect = width.toFloat() / height.toFloat()
        if (w.kind == WorldKind.STREET) {
            Mat4.perspectiveH(proj, 78f, aspect, 0.15f, 560f)
        } else {
            Mat4.perspectiveH(proj, 74f, aspect, 0.06f, 60f)
        }
        val p = game.player
        Mat4.view(viewM, p.x, p.eyeY(), p.z, p.yaw, p.pitch)
        Mat4.multiply(vp, proj, viewM)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, vp, 0)
        GLES30.glUniform3f(uEye, p.x, p.eyeY(), p.z)
        GLES30.glUniform3f(uLightDir, 0.42f, 0.80f, 0.44f)
        GLES30.glUniform3f(uSky, w.skyR, w.skyG, w.skyB)
        GLES30.glUniform1f(uAmbient, w.ambient)
        GLES30.glUniform1f(uFogStart, w.fogStart)
        GLES30.glUniform1f(uFogEnd, w.fogEnd)
        GLES30.glUniform3f(uTint, w.tintR, w.tintG, w.tintB)
        GLES30.glUniform1i(uTex, 0)
        textures.bind(0)
        GLES30.glUniform1f(uTexOn, 1f)
        gpuTex.draw()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glUniform1f(uTexOn, 0f)
        gpu.draw()

        drawHud()
        input.clearFrame()
    }

    private fun drawHud() {
        val ui = this.ui ?: return
        ui.begin(width, height)
        val s = ui.scale
        Hud.width = width.toFloat()
        Hud.height = height.toFloat()

        val w = game.world
        val cx = width * 0.5f
        val cy = height * 0.5f

        // crosshair
        ui.ring(cx, cy, 9f * s, 1.6f * s, 1f, 1f, 1f, 0.55f)

        // ---- title panel
        val ts = 21f * s
        val titleW = ui.textWidth(w.title, ts) + 22f * s
        ui.rect(10f * s, 10f * s, titleW, 32f * s, 0f, 0f, 0f, 0.42f)
        ui.text(w.title, 20f * s, 15f * s, ts, 1f, 1f, 1f, 0.96f)

        // ---- state line under the title
        val ss = 16f * s
        val state = when (w.kind) {
            WorldKind.STAIRS -> "Этаж ${game.floorIndex + 1}  ·  квартир: ${game.building?.apartmentsPerFloor ?: 0}"
            WorldKind.APARTMENT -> "Этаж ${game.floorIndex + 1}  ·  кв. ${game.floorIndex * (game.building?.apartmentsPerFloor ?: 1) + game.aptIndex + 1}"
            else -> "Зданий: ${game.city.buildings.size}"
        }
        val stateW = ui.textWidth(state, ss) + 18f * s
        ui.rect(10f * s, 44f * s, stateW, 24f * s, 0f, 0f, 0f, 0.34f)
        ui.text(state, 18f * s, 48f * s, ss, 0.86f, 0.92f, 1f, 0.92f)

        // ---- new city button (top right)
        val nr = 34f * s
        val nx = width - nr - 14f * s
        val ny = nr + 14f * s
        Hud.cityX = nx
        Hud.cityY = ny
        Hud.cityR = nr * 1.15f
        ui.circle(nx, ny, nr, 0.05f, 0.09f, 0.13f, 0.55f)
        ui.ring(nx, ny, nr, 2f * s, 0.75f, 0.88f, 1f, 0.55f)
        ui.textCentered("НОВЫЙ", nx, ny - 11f * s, 12f * s, 1f, 1f, 1f, 0.92f)
        ui.textCentered("ГОРОД", nx, ny + 3f * s, 12f * s, 1f, 1f, 1f, 0.92f)

        // ---- look sensitivity button under it
        val or = 30f * s
        val ox = nx
        val oy = ny + nr + or + 16f * s
        Hud.lookX = ox
        Hud.lookY = oy
        Hud.lookR = or * 1.15f
        ui.circle(ox, oy, or, 0.05f, 0.09f, 0.13f, 0.5f)
        ui.ring(ox, oy, or, 2f * s, 0.85f, 0.90f, 1f, 0.5f)
        ui.textCentered("ОБЗОР", ox, oy - 16f * s, 11f * s, 1f, 1f, 1f, 0.9f)
        ui.textCentered(game.sensShort(), ox, oy + 5f * s, 11f * s, 1f, 1f, 1f, 0.6f)

        // fps
        val fpss = 13f * s
        ui.text("${fps.toInt()} fps", 18f * s, 72f * s, fpss, 1f, 1f, 1f, 0.45f)

        // ---- interaction button (bottom right)
        val near = game.near
        if (near != null) {
            val ar = 48f * s
            val ax = width - ar - 30f * s
            val ay = height - ar - 30f * s
            Hud.actionX = ax
            Hud.actionY = ay
            Hud.actionR = ar * 1.2f
            Hud.actionVisible = true
            ui.circle(ax, ay, ar, 0.10f, 0.62f, 0.36f, 0.72f)
            ui.ring(ax, ay, ar, 2.6f * s, 1f, 1f, 1f, 0.85f)
            val act = if (near.kind == InteractKind.ENTER_BUILDING || near.kind == InteractKind.OPEN_APARTMENT) "ВОЙТИ" else "ВЫЙТИ"
            ui.textCentered(act, ax, ay - 9f * s, 19f * s, 1f, 1f, 1f, 1f)
            // label
            val ls = 17f * s
            val lw = ui.textWidth(near.label, ls) + 22f * s
            ui.rect(ax - lw * 0.5f, ay - ar - 36f * s, lw, 26f * s, 0f, 0f, 0f, 0.55f)
            ui.textCentered(near.label, ax, ay - ar - 31f * s, ls, 1f, 0.96f, 0.82f, 1f)
        } else {
            Hud.actionVisible = false
        }

        // ---- joystick
        if (input.joyActive) {
            ui.circle(input.joyStartX, input.joyStartY, input.joyR, 1f, 1f, 1f, 0.10f)
            ui.ring(input.joyStartX, input.joyStartY, input.joyR, 2.2f * s, 1f, 1f, 1f, 0.45f)
            ui.circle(input.joyStartX, input.joyStartY, input.joyR * 0.05f, 1f, 1f, 1f, 0.35f)
            ui.circle(input.joyX, input.joyY, input.joyR * 0.33f, 1f, 1f, 1f, 0.30f)
            ui.ring(input.joyX, input.joyY, input.joyR * 0.33f, 2f * s, 1f, 1f, 1f, 0.75f)
        } else {
            // resting place for the left thumb
            val jx = input.joyR * 1.35f
            val jy = height - input.joyR * 1.35f
            ui.ring(jx, jy, input.joyR * 0.9f, 1.8f * s, 1f, 1f, 1f, 0.14f)
            ui.circle(jx, jy, input.joyR * 0.28f, 1f, 1f, 1f, 0.06f)
            ui.textCentered("ИДТИ", jx, jy - 7f * s, 13f * s, 1f, 1f, 1f, 0.30f)
        }

        // ---- look hint for the first seconds
        if (game.totalTime < 12f) {
            val t = if (game.totalTime > 10f) (12f - game.totalTime) * 0.5f else 1f
            val lx = width - input.joyR * 1.5f
            val ly = height * 0.66f
            ui.ring(lx, ly, input.joyR * 0.5f, 1.6f * s, 1f, 1f, 1f, 0.16f * t)
            ui.textCentered("СМОТРЕТЬ", lx, ly - 7f * s, 13f * s, 1f, 1f, 1f, 0.40f * t)
        }

        // ---- toast message
        if (game.messageTimer > 0f) {
            val ms = 19f * s
            val mw = ui.textWidth(game.message, ms) + 30f * s
            val alpha = if (game.messageTimer < 0.6f) game.messageTimer / 0.6f else 1f
            ui.rect(cx - mw * 0.5f, height * 0.16f, mw, 34f * s, 0.03f, 0.05f, 0.08f, 0.62f * alpha)
            ui.textCentered(game.message, cx, height * 0.16f + 8f * s, ms, 1f, 1f, 1f, alpha)
        }

        // ---- hint at the start / after entering a place
        if (game.hintTimer > 0f) {
            val hs = 16f * s
            val hw = ui.textWidth(w.hint, hs) + 26f * s
            val alpha = if (game.hintTimer < 1f) game.hintTimer else 1f
            ui.rect(cx - hw * 0.5f, height - 52f * s, hw, 28f * s, 0f, 0f, 0f, 0.45f * alpha)
            ui.textCentered(w.hint, cx, height - 47f * s, hs, 1f, 1f, 1f, alpha)
        }

        ui.flush()
    }
}
