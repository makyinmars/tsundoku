package tsundoku.book.motion

import kotlin.math.max
import kotlin.math.min

/** One finger's recent path from side to side. Times are seconds on the clock that frames use, positions are pixels. */
class Track {
  private class Sample(val time: Double, var x: Double)

  private val path = ArrayDeque<Sample>()
  /** Where the newest sample was. */
  val last get() = path.last().x

  fun add(time: Double, x: Double) {
    // Two samples in one millisecond: keep the later one.
    if (path.isEmpty() || time > path.last().time) path.add(Sample(time, x)) else path.last().x = x
    if (path.size > SIZE) path.removeFirst()
  }

  /**
   * Where the finger was at [time]. A little past the newest sample it runs on, as Android's own resampler does.
   * A finger at rest sends nothing, so after [REST] the newest sample is the answer.
   */
  fun at(time: Double): Double {
    var i = path.lastIndex
    while (i > 0 && path[i - 1].time >= time) i--
    val b = path[i]
    if (i == 0) return b.x
    val a = path[i - 1]
    val gap = b.time - a.time
    val past = time - b.time
    if (past > REST || past > 0 && (gap < 0.002 || gap > REST)) return b.x
    val to = if (past > 0) b.time + min(past, min(gap / 2, 0.008)) else time
    return a.x + (b.x - a.x) * (to - a.time) / gap
  }

  /** The finger has sent nothing for so long that [at] says where it rests, now and until it moves again. */
  fun rests(time: Double) = time - path.last().time > REST

  /**
   * Pixels per second when the finger lifts at [time]: the slope of a parabola through the last 100 ms, as in Android's
   * VelocityTracker. After a sudden stop that parabola points backwards, so the answer is one of the speeds just seen.
   */
  fun speed(time: Double): Double {
    val last = path.last()
    if (path.size < 2 || time - last.time > 0.04) return 0.0
    var n = 0
    var sx = 0.0
    var sy = 0.0
    var sxx = 0.0
    var sxy = 0.0
    var sx3 = 0.0
    var sx2y = 0.0
    var sx4 = 0.0
    var slowest = Double.POSITIVE_INFINITY
    var fastest = Double.NEGATIVE_INFINITY
    for (i in path.lastIndex downTo max(0, path.size - 20)) {
      val at = path[i]
      val x = at.time - last.time
      if (x < -0.1) break
      val y = at.x - last.x
      if (n > 0 && last.time - path[i + 1].time < 0.04) {
        val step = (path[i + 1].x - at.x) / (path[i + 1].time - at.time)
        slowest = min(slowest, step)
        fastest = max(fastest, step)
      }
      n++
      sx += x
      sy += y
      sxx += x * x
      sxy += x * y
      sx3 += x * x * x
      sx2y += x * x * y
      sx4 += x * x * x * x
    }
    if (n < 2) return 0.0
    val a = sxx - sx * sx / n
    val b = sxy - sx * sy / n
    if (n == 2) return b / a
    val d = sx3 - sx * sxx / n
    val e = sx2y - sxx * sy / n
    val f = sx4 - sxx * sxx / n
    val under = a * f - d * d
    return if (under == 0.0) 0.0 else min(fastest, max(slowest, (b * f - e * d) / under))
  }

  companion object {
    private const val REST = 0.02
    private const val SIZE = 64
  }
}
