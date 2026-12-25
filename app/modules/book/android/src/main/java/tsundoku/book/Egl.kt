package tsundoku.book

import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLExt
import android.opengl.EGLSurface

/** An OpenGL ES 3 context. A second one made with [share] sees the same textures. */
class Egl(share: EGLContext = EGL_NO_CONTEXT, samples: Int = 0) {
  private val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
  private val config: EGLConfig
  val context: EGLContext
  private var target: EGLSurface = EGL_NO_SURFACE

  init {
    check(eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) { "eglInitialize ${error()}" }
    config = checkNotNull(choose(samples) ?: choose(0)) { "eglChooseConfig ${error()}" }
    context = eglCreateContext(display, config, share, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
    check(context != EGL_NO_CONTEXT) { "eglCreateContext ${error()}" }
  }

  /** Smooth edges come from [samples]; a driver without such a config gets the plain one. */
  private fun choose(samples: Int): EGLConfig? {
    val wanted = intArrayOf(
      EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
      EGL_SURFACE_TYPE, if (samples > 0) EGL_WINDOW_BIT else EGL_WINDOW_BIT or EGL_PBUFFER_BIT,
      EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
      EGL_DEPTH_SIZE, 24,
      EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL_SAMPLES, samples,
      EGL_NONE,
    )
    val found = arrayOfNulls<EGLConfig>(1)
    val count = IntArray(1) // finding nothing also counts as success, and leaves a config that means nothing
    return if (eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) && count[0] > 0) found[0] else null
  }

  /** Draws to [window], a SurfaceTexture or a Surface, from here on. Call again when its size changes. */
  fun attach(window: Any) {
    detach()
    target = eglCreateWindowSurface(display, config, window, intArrayOf(EGL_NONE), 0)
    check(target != EGL_NO_SURFACE) { "eglCreateWindowSurface ${error()}" }
    check(eglMakeCurrent(display, target, target, context)) { "eglMakeCurrent ${error()}" }
  }

  /** For a thread that only uploads. */
  fun attachNothing() {
    target = eglCreatePbufferSurface(display, config, intArrayOf(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE), 0)
    check(eglMakeCurrent(display, target, target, context)) { "eglMakeCurrent ${error()}" }
  }

  fun detach() {
    // Another book view may draw on this thread already: Android ends an old activity only after the next one has come.
    if (eglGetCurrentContext() == context) eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
    if (target != EGL_NO_SURFACE) eglDestroySurface(display, target)
    target = EGL_NO_SURFACE
  }

  /** Hands the frame over, marked with [id]. EGL_SUCCESS, or EGL_CONTEXT_LOST (rebuild all), or EGL_BAD_SURFACE (attach again). */
  fun swap(id: Long): Int {
    EGLExt.eglPresentationTimeANDROID(display, target, id)
    return if (eglSwapBuffers(display, target)) EGL_SUCCESS else eglGetError()
  }

  fun release() {
    detach()
    eglDestroyContext(display, context)
  }

  private fun error() = "0x" + Integer.toHexString(eglGetError())
}
