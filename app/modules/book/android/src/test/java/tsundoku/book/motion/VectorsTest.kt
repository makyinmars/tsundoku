package tsundoku.book.motion

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.PI
import kotlin.math.abs

/**
 * Every port of the motion has to give the answers in vectors.json, so that a page turns alike on Android and iOS.
 *   tuning  the numbers of the paper
 *   calls   [function, [numbers in], [numbers out]], or null where there is no answer
 *   plays   whole gestures: what the finger does, by frame, and the leaves every few frames
 * They come from this code. After a change that is meant, this puts the new ones into the file, and those of SessionsTest into sessions.txt.
 * It leaves the ones that are still right:
 *   (cd android && WRITE_VECTORS=1 ./gradlew :book:testDebugUnitTest --tests '*VectorsTest' --tests '*SessionsTest')
 */
class VectorsTest {
  private val path = File("../shared/vectors.json")
  private val write = System.getenv("WRITE_VECTORS") != null
  private val file = Json(path.readText()).read() as Map<*, *>
  private val close = file["close"] as Double
  private val tuning = file["tuning"] as Map<*, *>
  /** How far ahead a release looks in these answers. In the app that depends on the screen. */
  private val glide = tuning["glide"] as Double

  private fun list(p: Pose) = listOf(p.root, p.top, p.bottom)
  private fun eyeAt(x: Double) = Eye(x, 0.0)
  private fun side(v: Double) = if (v > 0) PI else 0.0
  private fun numbers(of: Any?) = (of as List<*>).map { it as Double }

  /** The answer in the file. One that this code doesn't give is a fault, or is to be written. */
  private fun shared(what: String, want: List<Double>?, got: List<Double>?): List<Double>? {
    val same = want?.size == got?.size && want.orEmpty().zip(got.orEmpty()).all { (a, b) -> abs(a - b) <= close }
    assertTrue("$what: $got instead of $want", same || write)
    return if (same) want else got
  }

  private fun answer(name: Any?, v: List<Double>): List<Double>? = when (name) {
    "point" -> point(Arc(v[0], v[1]), v[2]).let { listOf(it.x, it.z) }
    "cut" -> listOf(cut(Pose(v[0], v[1], v[2]), v[3]).edge)
    "under" -> under(Arc(v[0], v[1]), v[2], eyeAt(v[3]))?.let { listOf(it) }
    "fingerBearing" -> listOf(fingerBearing(v[0], v[1], eyeAt(v[2])))
    "seen" -> listOf(seen(v[0], v[1], v[2]), unseen(v[0], v[1], v[2]))
    "lagged" -> listOf(lagged(v[0], v[1], v[2], v[3], v[4]))
    "ease" -> ease(Ease(v[0], v[1]), v[2], v[3], v[4]).let { listOf(it.at, it.speed) }
    "flown" -> {
      val f = launch(v[0], v[1], side(v[2]))
      flown(f, f.time * v[3]).let { listOf(f.time, it.root, it.speed) }
    }
    "gap" -> listOf(gap(Pose(v[0], v[1], v[2]), Pose(v[3], v[4], v[5])))
    "apart" -> apart(listOf(1, 4, 7).map { Pose(v[it], v[it + 1], v[it + 2]) }, v[0].toInt()).flatMap(::list)
    "hold" -> {
      val p = Pose(v[0], v[1], v[2])
      val grip = grab(p, v[3], v[4], v[5], eyeAt(v[6]), v[7])
      val x = v[4] + v[8]
      val eye = eyeAt(v[6] + gaze(v[8], 0.0).x)
      val next = hold(p, grip, x, eye, v[9], v[7])
      val f = release(next.pose, next.grip, x, x, v[10], eye, v[7], glide)
      listOf(grip.s, grip.slip, grip.off.at, grip.off.speed) + list(next.pose) +
        listOf(next.grip.off.at, next.grip.off.speed, f.speed, f.to, f.time)
    }
    "late" -> {
      val (p, eye) = Pose(v[0], v[1], v[2]) to eyeAt(v[5])
      release(p, grab(p, 0.0, v[3], v[4], eye, v[6]), v[3], v[3] + v[8], v[7], eye, v[6], glide).let { listOf(it.speed, it.to, it.time) }
    }
    "fly" -> list(fly(Pose(v[0], v[1], v[2]), launch(v[0], v[3], side(v[4])), v[6], v[7], v[5]))
    "fingerSpeed" -> {
      val path = Track()
      for ((time, x) in v.drop(1).chunked(2)) path.add(time, x)
      listOf(path.speed(v[0]))
    }
    else -> error("No test for $name")
  }

  /** The leaves after every frame of a gesture: the frame, how many lie on each side, the eye, and the ones in the air. */
  private fun played(play: Map<*, *>): List<List<Double>> {
    fun of(name: String) = play[name] as Double
    val height = of("height")
    val leaves = Leaves(of("start").toInt(), of("end").toInt())
    val events = (play["events"] as List<*>).map { it as List<*> }.groupBy { (it[0] as Double).toInt() }
    var x = 0.0
    return List(of("frames").toInt()) { frame ->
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
          "lift" -> leaves.letGo(x, v[0], glide)
          "drop" -> leaves.drop()
          "turn" -> leaves.turn(v[0])
          else -> error("No such touch: $event")
        }
      }
      leaves.step(x, 1 / of("hz"))
      listOf(frame, leaves.start, leaves.end).map(Int::toDouble) + leaves.eye.x + leaves.eye.y + leaves.air.flatMap { list(it.pose) }
    }
  }

  @Test fun everyFunctionAndEveryGestureGivesTheSharedAnswer() {
    val paper = Paper.run {
      mapOf(
        "lag" to LAG, "rest" to REST, "twist" to TWIST, "eye" to EYE, "gaze" to GAZE, "look" to LOOK, "lift" to LIFT, "hold" to HOLD, "give" to GIVE,
        "glide" to glide, "settle" to SETTLE, "top" to TOP,
      )
    }
    assertTrue("$paper instead of $tuning", paper == tuning || write)
    val calls = (file["calls"] as List<*>).map { call ->
      val (name, inputs, want) = call as List<*>
      listOf(name, inputs, shared("$name$inputs", want?.let(::numbers), answer(name, numbers(inputs))))
    }
    val plays = (file["plays"] as List<*>).map { play ->
      val got = played(play as Map<*, *>)
      val states = (play["states"] as List<*>).map(::numbers).map { want ->
        val frame = want[0].toInt()
        shared("${play["name"]}, frame $frame", want, got[frame])
      }
      play + ("states" to states)
    }
    if (write) path.writeText(text(file + mapOf("tuning" to paper, "calls" to calls, "plays" to plays)))
  }
}

/** The whole file, with a line for every call and every gesture. */
private fun text(file: Map<*, *>): String {
  fun of(v: Any?): String = when (v) {
    null -> "null"
    is Double -> BigDecimal(v).setScale(13, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    is List<*> -> v.joinToString(",", "[", "]", transform = ::of)
    is Map<*, *> -> v.entries.joinToString(",", "{", "}") { (name, value) -> "\"$name\":${of(value)}" }
    else -> "\"$v\""
  }
  return file.entries.joinToString(",\n", "{\n", "\n}\n") { (name, v) ->
    "  \"$name\": " + if (v is List<*>) v.joinToString(",\n", "[\n", "\n  ]") { "    ${of(it)}" } else of(v)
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
