package com.system.dashboard

import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES20

internal fun gpuName(): String? {
    val d = eglGetDisplay(EGL_DEFAULT_DISPLAY)
    if (d == EGL_NO_DISPLAY || !eglInitialize(d, IntArray(1), 0, IntArray(1), 0)) return null
    var surface = EGL_NO_SURFACE
    var context = EGL_NO_CONTEXT
    try {
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val spec = intArrayOf(EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_NONE)
        if (!eglChooseConfig(d, spec, 0, configs, 0, 1, count, 0) || count[0] == 0) return null
        context = eglCreateContext(d, configs[0], EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE), 0)
        surface = eglCreatePbufferSurface(d, configs[0], intArrayOf(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE), 0)
        if (context == EGL_NO_CONTEXT || surface == EGL_NO_SURFACE || !eglMakeCurrent(d, surface, surface, context)) return null
        return listOfNotNull(GLES20.glGetString(GLES20.GL_VENDOR), GLES20.glGetString(GLES20.GL_RENDERER)).joinToString(" · ")
    } finally {
        eglMakeCurrent(d, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
        if (surface != EGL_NO_SURFACE) eglDestroySurface(d, surface)
        if (context != EGL_NO_CONTEXT) eglDestroyContext(d, context)
        eglTerminate(d)
        eglReleaseThread()
    }
}
