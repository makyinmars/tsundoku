package tsundoku.book.motion

import kotlin.math.max
import kotlin.math.min

/** One finger's recent path from side to side. Times are seconds on the clock that frames use, positions are pixels. */
class Track {
  private val times = DoubleArray(SIZE)
  private val places = DoubleArray(SIZE)
  private var count = 0

  private val newest get() = times[(count - 1) % SIZE]
  /** Where the newest sample was. */
  val last get() = places[(count - 1) % SIZE]

  fun add(time: Double, x: Double) {
    // Two samples in one millisecond: keep the later one.
    if (count == 0 || time > newest) times[count++ % SIZE] = time
    places[(count - 1) % SIZE] = x
  }

  /**
   * Where the finger was at [time]. A little past the newest sample it runs on, as Android's own resampler does.
   * A finger at rest sends nothing, so after [REST] the newest sample is the answer.
   */
  fun at(time: Double): Double {
    val first = max(0, count - SIZE)
    var i = count - 1
    while (i > first && times[(i - 1) % SIZE] >= time) i--
    val b = i % SIZE
    if (i <= first) return places[b]
    val a = (i - 1) % SIZE
    val gap = times[b] - times[a]
    val past = time - times[b]
    if (past > REST || past > 0 && (gap < 0.002 || gap > REST)) return places[b]
    val to = if (past > 0) times[b] + min(past, min(gap / 2, 0.008)) else time
    return places[a] + (places[b] - places[a]) * (to - times[a]) / gap
  }

  /** The finger has sent nothing for so long that [at] says where it rests, now and until it moves again. */
  fun rests(time: Double) = time - newest > REST

  /**
   * Pixels per second when the finger lifts at [time]: the slope of a parabola through the last 100 ms, as in Android's
   * VelocityTracker. After a sudden stop that parabola points backwards, so the answer is one of the speeds just seen.
   */
  fun speed(time: Double): Double {
    if (count < 2 || time - newest > 0.04) return 0.0
    val last = (count - 1) % SIZE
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
    for (i in count - 1 downTo max(0, count - 20)) {
      val x = times[i % SIZE] - times[last]
      if (x < -0.1) break
      val y = places[i % SIZE] - places[last]
      if (n > 0 && times[last] - times[(i + 1) % SIZE] < 0.04) {
        val step = (places[(i + 1) % SIZE] - places[i % SIZE]) / (times[(i + 1) % SIZE] - times[i % SIZE])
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
