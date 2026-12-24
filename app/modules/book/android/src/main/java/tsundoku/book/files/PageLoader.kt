package tsundoku.book.files

import java.io.Closeable
import kotlin.concurrent.thread

/**
 * Loads the pages the view wants, most wanted first.
 *
 * [want] replaces the whole list each time the view moves. A worker always takes its next page from the newest list,
 * so pages that nobody wants any more are never started. One that is already being decoded can't be stopped, and its
 * result is dropped. A page that leaves the list is loaded again when it comes back.
 *
 * Both functions run on the workers. [ready] gets one page at a time, and only ones that are still on the list. It has to
 * return at once.
 */
class PageLoader<T>(workers: Int, private val load: (Int) -> T, private val ready: (Int, T) -> Unit) : Closeable {
  private val lock = Object()
  private var wanted = emptyList<Int>()
  private val busy = HashSet<Int>()
  private val done = HashSet<Int>()
  private var closed = false

  init {
    repeat(workers) { thread(name = "pages $it") { work() } }
  }

  /** Cheap when nothing changed, so it may be called on every frame. */
  fun want(pages: List<Int>) {
    synchronized(lock) {
      if (pages == wanted) return
      wanted = pages
      done.retainAll(pages.toSet())
      lock.notifyAll()
    }
  }

  /** Everything has to be loaded again, because the surface that held the textures is gone. */
  fun forget() = synchronized(lock) {
    done.clear()
    lock.notifyAll()
  }

  override fun close() = synchronized(lock) {
    closed = true
    lock.notifyAll()
  }

  private fun work() {
    while (true) {
      val next = synchronized(lock) {
        while (!closed && next() == null) lock.wait()
        if (closed) return
        next()!!.also { busy += it }
      }
      val page = load(next)
      synchronized(lock) {
        busy -= next
        if (!closed && next in wanted) {
          done += next
          ready(next, page)
        }
      }
    }
  }

  private fun next() = wanted.firstOrNull { it !in busy && it !in done }
}
