package at.aaron.liminal

import android.content.Context
import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Rendert eine Liminal-Szene EINMAL mit der GPU (OpenGL ES 3, unsichtbar im Hintergrund)
 * in ein Bitmap. Gerendert wird in Streifen, damit die GPU nie zu lange an einem Stück rechnet.
 * Muss auf einem eigenen Thread laufen.
 */
object LiminalRenderer {

    const val HALL = 0f
    const val CEILING = 1f
    const val NIGHT = 2f

    @Volatile
    var lastError: String? = null
        private set

    private var shaderBody: String? = null

    private fun body(ctx: Context): String =
        shaderBody ?: ctx.assets.open("liminal.glsl").bufferedReader().use { it.readText() }.also { shaderBody = it }

    /** aa = Kantenglättung (2 → 4 Strahlen pro Pixel). */
    fun render(ctx: Context, scene: Float, hour: Float, w: Int, h: Int, aa: Int = 2): Bitmap? {
        val dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) {
            lastError = "EGL init fehlgeschlagen"
            return null
        }
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        EGL14.eglChooseConfig(
            dpy, intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            ), 0, cfgs, 0, 1, num, 0
        )
        val config = cfgs[0]
        if (num[0] < 1 || config == null) {
            lastError = "Keine OpenGL-ES-3-Konfiguration"
            return null
        }
        val context = EGL14.eglCreateContext(
            dpy, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0
        )
        val surface = EGL14.eglCreatePbufferSurface(dpy, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(dpy, surface, surface, context)

        var result: Bitmap? = null
        try {
            result = draw(ctx, scene, hour, w, h, aa)
        } catch (e: Throwable) {
            lastError = e.message ?: e.toString()
        } finally {
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(dpy, surface)
            EGL14.eglDestroyContext(dpy, context)
            // eglTerminate NICHT aufrufen – das Display wird vom System-Zeichnen mitbenutzt
        }
        return result
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(s)
            GLES30.glDeleteShader(s)
            throw IllegalStateException("Shader-Fehler: $log")
        }
        return s
    }

    private fun draw(ctx: Context, scene: Float, hour: Float, w: Int, h: Int, aa: Int): Bitmap {
        val vs = compile(
            GLES30.GL_VERTEX_SHADER,
            "#version 300 es\nlayout(location=0) in vec2 p;\nvoid main(){ gl_Position=vec4(p,0.,1.); }\n"
        )
        val fs = compile(
            GLES30.GL_FRAGMENT_SHADER,
            "#version 300 es\nprecision highp float;\nprecision highp int;\n" + body(ctx)
        )
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val linked = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) throw IllegalStateException("Link-Fehler: " + GLES30.glGetProgramInfoLog(prog))
        GLES30.glUseProgram(prog)

        // Vollbild-Rechteck
        val quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        quad.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
        val vbo = IntArray(1)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 8 * 4, quad, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)

        // Ziel-Textur in voller Auflösung
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        val fbo = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[0], 0)
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            throw IllegalStateException("Framebuffer unvollständig")
        }

        GLES30.glViewport(0, 0, w, h)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(prog, "uRes"), w.toFloat(), h.toFloat())
        GLES30.glUniform2f(GLES30.glGetUniformLocation(prog, "uOffset"), 0f, 0f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uScene"), scene)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uHour"), hour)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uAA"), aa.coerceIn(1, 2))

        // In Streifen rendern (verhindert GPU-Zeitüberschreitung)
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        val strip = 64
        var y = 0
        while (y < h) {
            GLES30.glScissor(0, y, w, minOf(strip, h - y))
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glFinish()
            y += strip
        }
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)

        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        buf.position(0)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // Shader zeichnet mit y nach unten → Zeile 0 ist bereits oben
        bmp.copyPixelsFromBuffer(buf)

        GLES30.glDeleteFramebuffers(1, fbo, 0)
        GLES30.glDeleteTextures(1, tex, 0)
        GLES30.glDeleteBuffers(1, vbo, 0)
        GLES30.glDeleteProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        lastError = null
        return bmp
    }
}
