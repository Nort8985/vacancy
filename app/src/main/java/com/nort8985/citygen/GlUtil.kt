package com.nort8985.citygen

import android.opengl.GLES30

object GlUtil {
    fun compile(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        val status = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(id)
            GLES30.glDeleteShader(id)
            throw RuntimeException("shader compile failed: $log")
        }
        return id
    }

    fun program(vsSrc: String, fsSrc: String): Int {
        val vs = compile(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, vs)
        GLES30.glAttachShader(p, fs)
        GLES30.glLinkProgram(p)
        val status = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(p)
            throw RuntimeException("program link failed: $log")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return p
    }
}

object Shaders {
    val WORLD_VS = """
        #version 300 es
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec3 aNormal;
        layout(location = 2) in vec3 aColor;
        layout(location = 3) in vec2 aUv;
        layout(location = 4) in float aLayer;
        uniform mat4 uMvp;
        out vec3 vNormal;
        out vec3 vColor;
        out vec3 vWorld;
        out vec2 vUv;
        out float vLayer;
        void main() {
            vNormal = aNormal;
            vColor = aColor;
            vWorld = aPos;
            vUv = aUv;
            vLayer = aLayer;
            gl_Position = uMvp * vec4(aPos, 1.0);
        }
    """.trimIndent()

    val WORLD_FS = """
        #version 300 es
        precision mediump float;
        precision mediump sampler2DArray;
        in vec3 vNormal;
        in vec3 vColor;
        in vec3 vWorld;
        in vec2 vUv;
        in float vLayer;
        uniform sampler2DArray uTex;
        uniform float uTexOn;
        uniform vec3 uEye;
        uniform vec3 uLightDir;
        uniform vec3 uSky;
        uniform float uAmbient;
        uniform float uFogStart;
        uniform float uFogEnd;
        uniform vec3 uTint;
        out vec4 fragColor;
        void main() {
            float nlen = length(vNormal);
            float emis = nlen < 0.5 ? 1.0 : 0.0;
            vec3 n = emis > 0.5 ? vec3(0.0, 1.0, 0.0) : normalize(vNormal);
            float diff = max(dot(n, normalize(uLightDir)), 0.0);
            float lit = uAmbient + (1.05 - uAmbient) * diff;
            vec3 albedo = vColor;
            if (uTexOn > 0.5) {
                // detail map: light low-contrast pattern, colour still comes from the vertex
                vec3 t = texture(uTex, vec3(vUv, vLayer)).rgb;
                albedo = clamp(vColor * t * 1.55, 0.0, 1.0);
            }
            vec3 col = albedo * (lit * (1.0 - emis) + emis) * uTint;
            float d = distance(vWorld, uEye);
            float fog = clamp((d - uFogStart) / max(uFogEnd - uFogStart, 0.001), 0.0, 1.0);
            col = mix(col, uSky, fog * 0.85);
            fragColor = vec4(col, 1.0);
        }
    """.trimIndent()

    val UI_VS = """
        #version 300 es
        layout(location = 0) in vec2 aPos;
        layout(location = 1) in vec2 aUv;
        layout(location = 2) in vec4 aColor;
        uniform mat4 uOrtho;
        out vec2 vUv;
        out vec4 vColor;
        void main() {
            vUv = aUv;
            vColor = aColor;
            gl_Position = uOrtho * vec4(aPos, 0.0, 1.0);
        }
    """.trimIndent()

    val UI_FS = """
        #version 300 es
        precision mediump float;
        in vec2 vUv;
        in vec4 vColor;
        uniform sampler2D uTex;
        out vec4 fragColor;
        void main() {
            float a = texture(uTex, vUv).a;
            fragColor = vec4(vColor.rgb, vColor.a * a);
        }
    """.trimIndent()
}
