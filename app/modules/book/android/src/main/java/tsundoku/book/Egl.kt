package tsundoku.book

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.view.Surface

/** An OpenGL ES 3 context drawing to one surface with a see-through background. */
class Egl(private val surface: Surface) {
  private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
  private val context: android.opengl.EGLContext
  private val window: android.opengl.EGLSurface

  init {
    check(EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) { "eglInitialize: ${error()}" }
    val wanted = intArrayOf(
      EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
      EGL14.EGL_RED_SIZE, 8,
      EGL14.EGL_GREEN_SIZE, 8,
      EGL14.EGL_BLUE_SIZE, 8,
      EGL14.EGL_ALPHA_SIZE, 8,
      EGL14.EGL_NONE,
    )
    val configs = arrayOfNulls<EGLConfig>(1)
    val found = IntArray(1)
    check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, found, 0) && found[0] > 0) { "eglChooseConfig: ${error()}" }
    context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
    check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext: ${error()}" }
    window = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
    check(window != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface: ${error()}" }
    check(EGL14.eglMakeCurrent(display, window, window, context)) { "eglMakeCurrent: ${error()}" }
  }

  fun swap(): Boolean = EGL14.eglSwapBuffers(display, window)

  fun release() {
    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
    EGL14.eglDestroySurface(display, window)
    EGL14.eglDestroyContext(display, context)
    EGL14.eglReleaseThread()
    surface.release()
  }

  private fun error() = "0x" + Integer.toHexString(EGL14.eglGetError())
}
