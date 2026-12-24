package tsundoku.book

import android.util.Log
import java.io.File

/**
 * Counts which frames the window really took, because Android's own frame statistics do not see an OpenGL surface. The time
 * between two callbacks would not do: a frame can be drawn on time and still never be taken by the window.
 */
class FrameLog(private val file: File?, private val rate: () -> Double) {
  private val slots = 4096
  private val vsync = LongArray(slots)
  private val ended = LongArray(slots)
  private val taken = BooleanArray(slots)
  private var count = 0
  /** The run that is being counted, and the one the next frame belongs to. "" is none. */
  private var run = ""
  private var next = ""

  /** From the next frame on. Only frames within a run are compared, so standing still never counts as a dropped frame. */
  fun begin(name: String) {
    next = name
  }

  /** The frame that is being drawn is the last one of its run. */
  fun end() {
    next = ""
  }

  /**
   * Comes at every refresh before anything is drawn, and once more after the last frame. [had] is the frame the window has,
   * named by the refresh it was drawn for. Only now does anyone know what became of the frame before.
   */
  fun look(had: Long) {
    if (count > 0) taken[count - 1] = had == vsync[count - 1]
    if (run == next) return
    if (count >= 5) report() // fewer say nothing
    run = next
    count = 0
  }

  fun drawn(vsync: Long, ended: Long) {
    if (run == "" || count == slots) return
    this.vsync[count] = vsync
    this.ended[count] = ended
    count++
  }

  private fun report() {
    // What the display does, not what the callbacks do: a thread that always needs two refreshes would look like a slower display.
    val hz = rate()
    val shown = (0 until count).filter { taken[it] }.map { vsync[it] }
    // From the refresh before the first frame, so a slow start counts too. A last frame that was not taken comes later still.
    val marks = listOf(vsync[0] - (1e9 / hz).toLong()) + shown + listOfNotNull((vsync[count - 1] + 1e9 / hz).toLong().takeIf { !taken[count - 1] })
    val gaps = marks.zipWithNext { a, b -> Math.round((b - a) * hz / 1e9).toInt() }
    val work = (0 until count).map { (ended[it] - vsync[it]) / 1e6 }.sorted()
    Log.i("tsundoku", "%s: %d frames at %.0f Hz, %d reached the window, %.1f%% one refresh after the last, longest %d, work p50 %.1f p95 %.1f max %.1f ms".format(
      run, count, hz, shown.size, 100.0 * gaps.count { it <= 1 } / gaps.size, gaps.max(), work[work.size / 2], work[work.size * 95 / 100], work.last(),
    ))
    // For scripts/measure.py: the run and its first refresh, then every refresh and whether the window took its frame.
    val text = (0 until count).joinToString("") { "$run,${vsync[0]},${vsync[it]},${if (taken[it]) 1 else 0}\n" }
    file?.let { Thread { it.appendText(text) }.start() }
  }
}
