package tsundoku.book.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * Plays vectors.json through this code. The answers in it come from a separate program, and every port of the motion has
 * to give the same ones, so that a page turns alike on Android and iOS.
 */
class VectorsTest {
  private val file = Json(javaClass.getResource("/vectors.json")!!.readText()).read() as Map<*, *>
  private val close = file["close"] as Double
  private val t = (file["tuning"] as Map<*, *>).let { v ->
    fun of(name: String) = v[name] as Double
    Paper(
      lag = of("lag"), rest = of("rest"), twist = of("twist"), eye = of("eye"), gaze = of("gaze"), look = of("look"), lift = of("lift"),
      hold = of("hold"), give = of("give"), glide = of("glide"), settle = of("settle"), top = of("top"),
    )
  }

  private fun list(p: Pose) = listOf(p.root, p.top, p.bottom)
  private fun eyeAt(x: Double) = Eye(x, 0.0, t.eye)
  private fun side(v: Double) = if (v > 0) PI else 0.0
  private fun numbers(of: Any?) = (of as List<*>).map { it as Double }

  private fun same(what: String, want: List<Double>?, got: List<Double>?) {
    assertEquals("$what gives an answer", want?.size, got?.size)
    if (want != null && got != null) for ((a, b) in want.zip(got)) assertTrue("$what: $got instead of $want", abs(a - b) <= close)
  }

  private fun answer(name: Any?, v: List<Double>): List<Double>? = when (name) {
    "point" -> point(Arc(v[0], v[1]), v[2]).let { listOf(it.x, it.z) }
    "cut" -> listOf(cut(Pose(v[0], v[1], v[2]), v[3]).edge)
    "under" -> under(Arc(v[0], v[1]), v[2], eyeAt(v[3]))?.let { listOf(it) }
    "fingerBearing" -> listOf(fingerBearing(v[0], v[1], eyeAt(v[2]), t))
    "seen" -> listOf(seen(v[0], v[1], v[2], t.eye), unseen(v[0], v[1], v[2], t.eye))
    "lagged" -> listOf(lagged(v[0], v[1], v[2], v[3], v[4]))
    "ease" -> ease(Ease(v[0], v[1]), v[2], v[3], v[4]).let { listOf(it.at, it.speed) }
    "flown" -> {
      val f = launch(v[0], v[1], side(v[2]), v[3])
      flown(f, f.time * v[4]).let { listOf(f.time, it.root, it.speed) }
    }
    "gap" -> listOf(gap(Pose(v[0], v[1], v[2]), Pose(v[3], v[4], v[5])))
    "apart" -> apart(listOf(1, 4, 7).map { Pose(v[it], v[it + 1], v[it + 2]) }, v[0].toInt()).flatMap(::list)
    "hold" -> {
      val p = Pose(v[0], v[1], v[2])
      val grip = grab(p, v[3], v[4], v[5], eyeAt(v[6]), v[7], t)
      val x = v[4] + v[8]
      val eye = eyeAt(v[6] + gaze(v[8], 0.0, t).x)
      val next = hold(p, grip, x, eye, v[9], v[7], t)
      val f = release(next.pose, next.grip, x, x, v[10], eye, v[7], t)
      listOf(grip.s, grip.slip, grip.off.at, grip.off.speed) + list(next.pose) +
        listOf(next.grip.off.at, next.grip.off.speed, f.speed, f.to, f.time)
    }
    "late" -> {
      val (p, eye) = Pose(v[0], v[1], v[2]) to eyeAt(v[5])
      release(p, grab(p, 0.0, v[3], v[4], eye, v[6], t), v[3], v[3] + v[8], v[7], eye, v[6], t).let { listOf(it.speed, it.to, it.time) }
    }
    "fly" -> list(fly(Pose(v[0], v[1], v[2]), launch(v[0], v[3], side(v[4]), t.settle), v[6], v[7], v[5], t))
    "fingerSpeed" -> {
      val path = Track()
      for ((time, x) in v.drop(1).chunked(2)) path.add(time, x)
      listOf(path.speed(v[0]))
    }
    else -> error("No test for $name")
  }

  @Test fun everyFunctionGivesTheSharedAnswer() {
    for (call in file["calls"] as List<*>) {
      val (name, inputs, want) = call as List<*>
      if (name == "light" || name == "shadow") continue // Painter.kt has these on the GPU
      same("$name$inputs", want?.let(::numbers), answer(name, numbers(inputs)))
    }
  }

  @Test fun everyGesturePlaysOutTheSame() {
    for (play in file["plays"] as List<*>) {
      val p = play as Map<*, *>
      fun of(name: String) = p[name] as Double
      val height = of("height")
      val leaves = Leaves(of("start").toInt(), of("end").toInt(), t)
      val events = (p["events"] as List<*>).map { it as List<*> }.groupBy { (it[0] as Double).toInt() }
      val states = (p["states"] as List<*>).map(::numbers).associateBy { it[0].toInt() }
      var x = 0.0
      for (frame in 0 until of("frames").toInt()) {
        for (event in events[frame].orEmpty()) {
          val v = numbers(event.drop(2))
          when (event[1]) {
            "touch" -> {
              x = v[0]
              leaves.touched(x, v[1], height)?.let { leaves.hold(it, x, v[1], height) }
            }
            "pull" -> {
              x = v[1]
              leaves.meant(v[0])?.let { leaves.hold(it, x, v[2], height) }
            }
            "move" -> x = v[0]
            "lift" -> leaves.letGo(x, v[0])
            "drop" -> leaves.drop()
            "turn" -> leaves.turn(v[0], v[1])
            else -> error("No such touch: $event")
          }
        }
        leaves.step(x, 1 / of("hz"))
        val want = states[frame] ?: continue
        val counts = listOf(frame, leaves.start, leaves.end).map(Int::toDouble)
        same("${p["name"]}, frame $frame", want, counts + leaves.eye.x + leaves.eye.y + leaves.air.flatMap { list(it.pose) })
      }
    }
  }
}

/** Just enough of a JSON reader for that file. Android's own is not there when tests run on the Mac. */
private class Json(private val s: String) {
  private var i = 0

  private fun next(): Char {
    while (s[i].isWhitespace() || s[i] == ',' || s[i] == ':') i++
    return s[i]
  }

  fun read(): Any? = when (next()) {
    '{' -> buildMap {
      i++
      while (next() != '}') put(read(), read())
      i++
    }
    '[' -> buildList {
      i++
      while (next() != ']') add(read())
      i++
    }
    '"' -> s.substring(i + 1, s.indexOf('"', i + 1)).also { i += it.length + 2 }
    'n' -> null.also { i += 4 }
    else -> {
      val from = i
      while (s[i] in "+-0123456789.eE") i++
      s.substring(from, i).toDouble()
    }
  }
}
