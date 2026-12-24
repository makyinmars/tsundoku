package tsundoku.book

import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Choreographer
import android.view.Surface

/** What a loop draws. Every call comes on the loop's own thread with its GL context current. */
interface Scene {
  fun created()
  fun resized(width: Int, height: Int)

  /** Draws one frame. True asks for another one, so a still picture costs nothing. */
  fun draw(nanos: Long): Boolean
}

/** A thread with a GL context that draws one frame per refresh, and only while something moves. */
class RenderLoop(private val scene: Scene) : Choreographer.FrameCallback {
  private val thread = HandlerThread("book", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
  private val handler = Handler(thread.looper)
  private var egl: Egl? = null
  private var waiting = false

  fun start(surface: Surface, width: Int, height: Int) = run {
    egl = Egl(surface)
    scene.created()
    scene.resized(width, height)
    next()
  }

  fun resize(width: Int, height: Int) = run {
    scene.resized(width, height)
    next()
  }

  /** Changes the scene on its own thread, then draws it. */
  fun post(change: () -> Unit) = run {
    change()
    next()
  }

  fun stop(done: () -> Unit) = run {
    egl?.release()
    egl = null
    done()
  }

  private fun run(work: () -> Unit) {
    handler.post(work)
  }

  private fun next() {
    if (waiting || egl == null) return
    waiting = true
    Choreographer.getInstance().postFrameCallback(this)
  }

  override fun doFrame(nanos: Long) {
    waiting = false
    val egl = egl ?: return
    val more = scene.draw(nanos)
    egl.swap()
    if (more) next()
  }
}
