package tsundoku.book.files

import java.io.Closeable
import kotlin.concurrent.thread

/** A page the view needs. A quick one only flies past, so it may be rough. */
data class Want(val page: Int, val quick: Boolean = false)

/**
 * Loads the pages the view wants, most wanted first.
 *
 * [want] replaces the whole list each time the view moves. A worker always takes its next page from the newest list,
 * so pages that nobody wants any more are never started. One that is already being decoded can't be stopped, and its
 * result is dropped. A page that leaves the list is loaded again when it comes back.
 *
 * Both functions run on the workers. [ready] gets one page at a time, only ones that are still on the list, and never a
 * quick one after the real one. It has to return at once.
 */
class PageLoader<T>(workers: Int, private val load: (Want) -> T, private val ready: (Want, T) -> Unit) : Closeable {
  private val lock = Object()
  private var wanted = emptyList<Want>()
  private val busy = HashSet<Want>()
  private val done = HashSet<Want>()
  private var closed = false

  init {
    repeat(workers) { thread(name = "pages $it") { work() } }
  }

  /** Cheap when nothing changed, so it may be called on every frame. */
  fun want(pages: List<Want>) {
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
        if (!closed && next in wanted && isMissing(next)) {
          done += next
          ready(next, page)
        }
      }
    }
  }

  private fun next() = wanted.firstOrNull { it !in busy && isMissing(it) }

  private fun isMissing(it: Want) = it !in done && !(it.quick && Want(it.page) in done)
}
