package tsundoku.book

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.util.Log
import android.view.Choreographer
import android.view.TextureView

/**
 * Draws one frame per refresh, and only while something moves. It runs on the UI thread, because a TextureView's picture
 * reaches the screen with that thread's window draw and no other way: a second clock races it and loses pictures.
 */
class RenderLoop(private val view: Screen, private val reader: Reader, private val log: FrameLog) : Choreographer.FrameCallback {
  private val choreographer = Choreographer.getInstance()
  private var egl: Egl? = null
  private var waiting = false
  /** The next refresh has something to draw. */
  private var busy = false

  /** There is a surface to draw on. */
  val runs get() = egl != null

  /** For a new surface, and for the same one at a new size. */
  fun start(texture: SurfaceTexture, width: Int, height: Int) {
    val fresh = egl == null
    (egl ?: Egl(samples = 4).also { egl = it }).attach(texture)
    if (fresh) reader.created()
    reader.resized(width, height)
    wake()
  }

  /** Something has changed, so the next refresh has something to draw. */
  fun wake() {
    busy = true
    if (waiting || egl == null) return
    waiting = true
    choreographer.postFrameCallback(this)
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

  private fun rest() {
    choreographer.removeFrameCallback(this)
    waiting = false
  }

  override fun doFrame(nanos: Long) {
    val egl = egl ?: return
    log.look(view.surfaceTexture?.timestamp ?: 0)
    if (!busy) return rest()
    choreographer.postFrameCallback(this) // before the work: a slow frame then costs one refresh, not two
    busy = reader.draw(nanos)
    val result = egl.swap(nanos)
    if (result != EGL14.EGL_SUCCESS) Log.e("tsundoku", "eglSwapBuffers 0x%x".format(result))
    if (result == EGL14.EGL_CONTEXT_LOST) return again()
    view.take()
    log.drawn(nanos, System.nanoTime())
    reader.shown()
  }
}

/** The book's picture in the window. The window's draw takes a new one only when it was told to. */
class Screen(context: Context) : TextureView(context) {
  /**
   * The next draw takes the newest picture, also when it is the one from before. Android says so too, but with a message that comes after the
   * draw of the same refresh, and not at all when it has dropped the picture. At once it says so only to a view that comes into sight.
   */
  fun take() = onVisibilityChanged(this, VISIBLE)
}
