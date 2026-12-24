package tsundoku.book

import android.util.Log
import java.io.File
import java.io.IOException

/**
 * Counts which frames the window really took, because Android's own frame statistics do not see an OpenGL surface. The time
 * between two callbacks would not do: a frame can be drawn on time and still never be taken by the window.
 */
class FrameLog(private val file: File?, private val rate: () -> Double) {
  /** One movement, from its first frame to its last. */
  private class Run(val name: String) {
    var turned = 0
    var whole = false
  }

  private val slots = 4096
  private val vsync = LongArray(slots)
  private val ended = LongArray(slots)
  private val taken = BooleanArray(slots)
  private var count = 0
  private var reports = 0
  /** The run that is being counted, and the one the next frame belongs to. */
  private var run: Run? = null
  private var next: Run? = null

  /** From the next frame on. Only frames within a run are compared, so standing still never counts as a dropped frame. */
  fun begin(name: String) {
    next = Run(name)
  }

  /** The frame that is being drawn is the last one of its run. It is [whole] if the movement came to its own end. */
  fun end(whole: Boolean) {
    if (whole) run?.whole = true
    next = null
  }

  /** A finger let go of so many [pages], for good. */
  fun turned(pages: Int) {
    next?.let { it.turned += pages } // a quick tap comes and goes before the first frame of its run
  }

  /**
   * Comes at every refresh before anything is drawn, and once more after the last frame. [had] is the frame the window has,
   * named by the refresh it was drawn for. Only now does anyone know what became of the frame before.
   */
  fun look(had: Long) {
    if (count > 0) taken[count - 1] = had == vsync[count - 1]
    if (run === next) return
    run?.takeIf { count >= 5 }?.let(::report) // fewer say nothing
    run = next
    count = 0
  }

  fun drawn(vsync: Long, ended: Long) {
    if (run == null || count == slots) return
    this.vsync[count] = vsync
    this.ended[count] = ended
    count++
  }

  private fun report(run: Run) {
    // What the display does, not what the callbacks do: a thread that always needs two refreshes would look like a slower display.
    val hz = rate()
    val refresh = (1e9 / hz).toLong()
    // The window can't take a frame before it is finished, so one that took longer than a refresh was seen later than it was meant.
    // Another frame soon covers one that wasn't taken in time. Nothing covers the last, so it was seen, one refresh later or more.
    val seen = LongArray(count) {
      val late = (ended[it] - vsync[it]) / refresh
      if (taken[it]) vsync[it] + late * refresh else if (it == count - 1) vsync[it] + (late + 1) * refresh else 0
    }
    // From the refresh before the first frame, so a slow start counts too.
    val marks = listOf(vsync[0] - refresh) + seen.filter { it > 0 }
    val gaps = marks.zipWithNext { a, b -> Math.round((b - a) * hz / 1e9).toInt() }
    val work = (0 until count).map { (ended[it] - vsync[it]) / 1e6 }.sorted()
    Log.i("tsundoku", "%s%s: %d frames at %.0f Hz, %d reached the window, %d pages, %.1f%% one refresh after the last, longest %d, work p50 %.1f p95 %.1f max %.1f ms".format(
      run.name, if (run.whole) "" else " (cut short)", count, hz, (0 until count).count { taken[it] }, run.turned, 100.0 * gaps.count { it <= 1 } / gaps.size, gaps.max(), work[work.size / 2], work[work.size * 95 / 100], work.last(),
    ))
    // For scripts/measure.py: for every frame the refresh it was meant for and the one it was seen at, or 0. The last line has the number of
    // frames and of pages, and 1 if the run came to its own end.
    val name = "${run.name},${++reports}"
    val text = (0 until count).joinToString("") { "$name,${vsync[it]},${seen[it]}\n" } + "$name,end,$count,${run.turned},${if (run.whole) 1 else 0}\n"
    file?.let {
      Thread {
        try {
          if (it.length() > FULL) it.delete()
          it.appendText(text)
        } catch (e: IOException) {
          Log.w("tsundoku", "The frames were not written: $e") // on a full disk one can still read
        }
      }.start()
    }
  }

  private companion object {
    /** The file starts over at this size, a few hundred turned pages. */
    const val FULL = 1L shl 20
  }
}
