package tsundoku.book.files

import java.io.Closeable
import java.util.concurrent.Executors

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
class PageLoader<T>(private val workers: Int, private val load: (Int) -> T, private val ready: (Int, T) -> Unit) : Closeable {
  private val pool = Executors.newFixedThreadPool(workers)
  private var wanted = emptyList<Int>()
  private val busy = HashSet<Int>()
  private val done = HashSet<Int>()

  /** Cheap when nothing changed, so it may be called on every frame. */
  @Synchronized fun want(pages: List<Int>) {
    if (pages == wanted) return
    wanted = pages
    done.retainAll(pages.toSet())
    repeat(workers) { pool.execute(::work) }
  }

  @Synchronized override fun close() {
    wanted = emptyList()
    pool.shutdown()
  }

  /** Loads until nothing on the list is left. */
  private fun work() {
    while (true) {
      val next = synchronized(this) { wanted.firstOrNull { it !in busy && it !in done }?.also { busy += it } } ?: return
      val page = load(next)
      synchronized(this) {
        busy -= next
        if (next in wanted) {
          done += next
          ready(next, page)
        }
      }
    }
  }
}
