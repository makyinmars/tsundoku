package tsundoku.book

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.TextureView

/** What a loop draws. Every call comes on the UI thread with the GL context current. */
interface Scene {
  fun created()
  fun resized(width: Int, height: Int)

  /** Draws one frame. True asks for another one, so a still picture costs nothing. */
  fun draw(nanos: Long): Boolean

  /** The frame just drawn has been handed over. */
  fun shown()
}

/**
 * Draws one frame per refresh, and only while something moves. It runs on the UI thread, because a TextureView's picture
 * reaches the screen with that thread's window draw and no other way: a second clock races it and loses pictures.
 */
class RenderLoop(private val view: TextureView, private val scene: Scene, private val log: FrameLog) : Choreographer.FrameCallback {
  private val ui = Handler(Looper.getMainLooper())
  private val choreographer = Choreographer.getInstance()
  private var egl: Egl? = null
  private var waiting = false
  /** The next refresh has something to draw. */
  private var busy = false

  /** For a new surface, and for the same one at a new size. */
  fun start(texture: SurfaceTexture, width: Int, height: Int) {
    val fresh = egl == null
    (egl ?: Egl(samples = 4).also { egl = it }).attach(texture)
    if (fresh) scene.created()
    scene.resized(width, height)
    next()
  }

  /** Changes the scene, then draws it. Any thread may call. */
  fun post(change: () -> Unit) {
    if (Looper.myLooper() != ui.looper) {
      ui.post { post(change) }
      return
    }
    change()
    next()
  }

  fun stop() {
    rest()
    egl?.release()
    egl = null
  }

  /** The GPU was reset and has forgotten everything, so everything is made anew. The book itself knows nothing of it. */
  private fun again() {
    stop()
    view.surfaceTexture?.let { start(it, view.width, view.height) }
  }

  private fun next() {
    busy = true
    if (waiting || egl == null) return
    waiting = true
    choreographer.postFrameCallback(this)
  }

  private fun rest() {
    choreographer.removeFrameCallback(this)
    waiting = false
  }

  override fun doFrame(nanos: Long) {
    val egl = egl ?: return
    log.look(view.surfaceTexture?.timestamp ?: 0)
    if (!busy) return rest()
    choreographer.postFrameCallback(this) // before the work: a slow frame then costs one refresh, not two
    busy = scene.draw(nanos)
    val result = egl.swap(nanos)
    if (result != EGL14.EGL_SUCCESS) Log.e("tsundoku", "eglSwapBuffers 0x%x".format(result))
    if (result == EGL14.EGL_CONTEXT_LOST) return again()
    takeNow()
    log.drawn(nanos, System.nanoTime())
    scene.shown()
  }

  /**
   * Makes the window draw of this same refresh take the frame just swapped. A TextureView takes one only while its update
   * flag is set, and Android sets it with a message that comes after the draw. Changing isOpaque sets it at once.
   */
  private fun takeNow() = repeat(2) { view.isOpaque = !view.isOpaque }
}
