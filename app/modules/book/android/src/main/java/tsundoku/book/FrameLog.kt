package tsundoku.book

import java.io.File

/**
 * Counts what the window showed of the book, because Android's own frame statistics do not see an OpenGL surface. The time
 * between two callbacks would not do: a frame can be drawn on time and still never be taken by the window.
 */
class FrameLog(private val file: File?) {
  private val slots = 4096
  private val vsync = LongArray(slots)
  private val taken = LongArray(slots)
  private val began = LongArray(slots)
  private val ended = LongArray(slots)
  private var count = 0
  private var open = false

  /** Starts a run. Only frames within a run are compared, so standing still never counts as a dropped frame. */
  fun begin() {
    if (!open) count = 0
    open = true
  }

  /** [taken] is the frame the window had when this one began, named by the refresh it was drawn for. */
  fun frame(vsync: Long, taken: Long, began: Long, ended: Long) {
    if (!open || count == slots) return
    this.vsync[count] = vsync
    this.taken[count] = taken
    this.began[count] = began
    this.ended[count] = ended
    count++
  }

  /**
   * Ends the run and says how it went, or nothing if it was too short to mean anything. [hz] is what the display does. The
   * time between callbacks would not do: a thread that always needs two refreshes would look like a slower display.
   */
  fun end(name: String, hz: Double): String? {
    if (!open) return null
    open = false
    if (count < 5) return null
    save()
    fun refreshes(from: Long, to: Long) = Math.round((to - from) * hz / 1e9).toInt()
    val fresh = (1 until count).filter { taken[it] != taken[it - 1] }.map { vsync[it] }
    // From the first frame of the run to its last, so a slow start and pictures lost at the end count too.
    val marks = listOf(vsync[0]) + fresh
    val lost = refreshes(marks.last(), vsync[count - 1])
    val gaps = marks.zipWithNext(::refreshes) + listOf(lost).filter { it > 1 }
    val work = (0 until count).map { (ended[it] - vsync[it]) / 1e6 }.sorted()
    return "%s: %d frames at %.0f Hz, %d reached the window, %.1f%% one refresh after the last, longest %d, work p50 %.1f p95 %.1f max %.1f ms".format(
      name, count, hz, fresh.size, 100.0 * gaps.count { it <= 1 } / gaps.size, gaps.max(),
      work[work.size / 2], work[work.size * 95 / 100], work.last(),
    )
  }

  /** For frames.py, which adds what SurfaceFlinger saw: run (its first refresh), refresh, frame the window had. */
  private fun save() {
    val text = (0 until count).joinToString("") { "${vsync[0]},${vsync[it]},${taken[it]}\n" }
    file?.let { Thread { it.appendText(text) }.start() }
  }
}
