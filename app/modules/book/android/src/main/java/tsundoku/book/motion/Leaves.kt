package tsundoku.book.motion

import kotlin.math.*

/*
 * Several leaves at once: which one the finger gets, who gives way, who may land. Pure, no clock, no drawing.
 * Units and leaf space are those of Leaf.kt.
 */

/** A leaf in the air. [way] is 1 when it set out from the start side, [at] the seconds since its [flight] began. */
data class Leaf(val pose: Pose, val way: Double, val speed: Double, val flight: Flight, val at: Double)
/** The leaf in the finger's grip, and where the finger is. */
data class Held(val i: Int, val grip: Grip, val x: Double, val y: Double)
private data class Hit(val s: Double, val row: Double, val paper: Double, val z: Double)

/**
 * [start] leaves lie on the start side and [end] on the end side. [air] holds the ones that are not flat, nearest the
 * end side first. Two rules keep the pile physical:
 *   order    leaves never pass each other: the one last touched wins, the others are swung out of its way
 *   targets  read from the end side they are always PI, PI, ... 0, 0: a leaf cannot come down through another
 */
class Leaves(var start: Int, var end: Int, var t: Paper) {
  var air = listOf<Leaf>()
    private set
  var held: Held? = null
    private set
  var eye = Eye(h = t.eye)
    private set
  /** The last step changed nothing that anyone could see. */
  var still = false
    private set
  private var lead = 0
  /** How far the eye still is from where it belongs. */
  private var driftX = Ease()
  private var driftY = Ease()

  /** The leaf in the air that the finger lands on, the topmost if there are several. y = 0 is the page's middle, y up. */
  fun touched(x: Double, y: Double, height: Double): Int? {
    var best: Int? = null
    var top = -1.0
    air.forEachIndexed { i, leaf ->
      val hit = meet(leaf, x, y, height)
      if (hit != null && hit.s > 0.02 && abs(hit.paper) <= height / 2 && hit.z > top) {
        top = hit.z
        best = i
      }
    }
    return best
  }

  /**
   * The leaf a swipe or a tap means, taken off its stack if it was lying down. A leaf on its way back is turned round
   * before a new one starts.
   */
  fun meant(way: Double): Int? {
    val back = if (way > 0) air.indexOfFirst { it.flight.to == 0.0 } else air.indexOfLast { it.flight.to == PI }
    if (back >= 0) return back
    if (way > 0) {
      if (start == 0) return null
      start--
      air = air + fresh(way)
      return air.size - 1
    }
    if (end == 0) return null
    end--
    lead++
    air = listOf(fresh(way)) + air
    return 0
  }

  /** Take hold of leaf [i] with the finger at ([x], [y]). [height] is the page's height. */
  fun hold(i: Int, x: Double, y: Double, height: Double) {
    val leaf = air[i]
    val hit = meet(leaf, x, y, height) ?: Hit(1.0, rowOf(y, height), y, 0.0)
    // With everything flat nobody can see the eye move, so it goes straight to its place.
    val flat = air.size == 1 && leaf.speed == 0.0 && sin(leaf.pose.root) < 1e-6
    if (flat) eye = gaze(max(t.hold, hit.s) * leaf.way, hit.paper, t)
    val grip = grab(leaf.pose, leaf.speed, x, hit.row, eye, leaf.way, t)
    val goal = gaze(handleX(grip, x), hit.paper, t)
    lead = i
    held = Held(i, grip, x, hit.paper)
    driftX = driftX.copy(at = eye.x - goal.x)
    driftY = driftY.copy(at = eye.y - goal.y)
  }

  /** Let go at [x], which may be further than the last frame had it. [vx] is the finger's speed across the screen. */
  fun letGo(x: Double, vx: Double) {
    val h = held ?: return
    val leaf = air[h.i]
    freed(h, release(leaf.pose, h.grip, h.x, x, vx, eye, leaf.way, t), vx)
  }

  /** The finger lifted without having moved, or the system took the touch away: the leaf goes on to where it was going. */
  fun drop() {
    val h = held ?: return
    val leaf = air[h.i]
    freed(h, launch(leaf.pose.root, 0.0, leaf.flight.to, t.settle), 0.0)
  }

  /** A tap, or one page of a riffle. [whole] is the time for a full turn. */
  fun turn(way: Double, whole: Double) {
    val i = meant(way) ?: return
    air = air.mapIndexed { j, leaf -> if (j == i) send(leaf, if (way > 0) PI else 0.0, whole) else leaf }
    lead = i
    aim(i, whole)
  }

  /** Go on by [dt] seconds. While a leaf is held, [x] is where the finger is now. */
  fun step(x: Double, dt: Double) {
    val before = eye
    held = held?.copy(x = x)
    look(dt)
    val were = air
    val moved = air.mapIndexed { i, leaf ->
      val h = held
      if (h?.i == i) {
        val next = hold(leaf.pose, h.grip, x, eye, dt, leaf.way, t)
        held = h.copy(grip = next.grip)
        next.pose
      } else {
        fly(leaf.pose, leaf.flight, leaf.at, dt, leaf.way, t)
      }
    }
    val poses = apart(moved, lead)
    air = air.mapIndexed { i, leaf ->
      val pose = poses[i]
      val speed = clamp((pose.root - leaf.pose.root) / dt, -t.top, t.top)
      when {
        held?.i == i -> leaf.copy(pose = pose, speed = speed)
        // A leaf that was pushed goes on from where it was pushed to, at the speed it was given.
        differs(pose, moved[i], 1e-9) ->
          leaf.copy(pose = pose, speed = speed, flight = launch(pose.root, speed, leaf.flight.to, t.settle), at = 0.0)
        else -> leaf.copy(pose = pose, speed = flown(leaf.flight, leaf.at + dt).speed, at = leaf.at + dt)
      }
    }
    still = abs(eye.x - before.x) + abs(eye.y - before.y) < 1e-5 && poses.indices.all { !differs(poses[it], were[it].pose, 1e-5) }
    land()
  }

  private fun fresh(way: Double): Leaf {
    val pose = flat(way)
    return Leaf(pose, way, 0.0, launch(pose.root, 0.0, pose.root, 1.0), 0.0)
  }

  private fun send(leaf: Leaf, to: Double, whole: Double) =
    leaf.copy(flight = launch(leaf.pose.root, leaf.speed, to, whole), at = 0.0)

  private fun rowOf(paper: Double, height: Double) = clamp(0.5 - paper / height, 0.0, 1.0)

  /** Where the finger meets a leaf. The row depends on the leaf's height there and the other way round, so three rounds. */
  private fun meet(leaf: Leaf, x: Double, y: Double, height: Double): Hit? {
    var paper = y
    var hit: Hit? = null
    repeat(3) {
      val row = rowOf(paper, height)
      val arc = cut(leaf.pose, row)
      val s = under(arc, x, eye) ?: return null
      val z = point(arc, s).z
      paper = unseen(y, z, eye.y, eye.h)
      hit = Hit(s, row, paper, z)
    }
    return hit
  }

  private fun freed(h: Held, flight: Flight, vx: Double) {
    val goal = gaze(handleX(h.grip, h.x), h.y, t)
    air = air.mapIndexed { j, leaf -> if (j == h.i) leaf.copy(flight = flight, at = 0.0, speed = flight.speed) else leaf }
    driftX = Ease(goal.x + driftX.at, t.gaze * vx + driftX.speed)
    driftY = driftY.copy(at = goal.y + driftY.at)
    held = null
    aim(h.i, t.settle)
  }

  /** Leaf [i] has a new target: whoever is in its way must share it. */
  private fun aim(i: Int, whole: Double) {
    val to = air[i].flight.to
    air = air.mapIndexed { j, leaf ->
      val inTheWay = if (to == PI) j < i else j > i
      if (inTheWay && leaf.flight.to != to && held?.i != j) send(leaf, to, whole) else leaf
    }
  }

  private fun look(dt: Double) {
    if (air.isEmpty()) {
      driftX = Ease()
      driftY = Ease()
    } else {
      driftX = ease(driftX, 0.0, t.look, dt)
      driftY = ease(driftY, 0.0, t.look, dt)
    }
    val goal = held?.let { gaze(handleX(it.grip, it.x), it.y, t) } ?: Eye()
    eye = Eye(goal.x + driftX.at, goal.y + driftY.at, t.eye)
  }

  private fun differs(a: Pose, b: Pose, by: Double) = abs(a.root - b.root) + abs(a.top - b.top) + abs(a.bottom - b.bottom) > by

  /** Only the outermost leaf may land, or one still in the air would be left under a flat page. */
  private fun land() {
    while (air.isNotEmpty() && down(0, PI)) {
      air = air.drop(1)
      end++
      lead--
      held = held?.let { it.copy(i = it.i - 1) }
    }
    while (air.isNotEmpty() && down(air.size - 1, 0.0)) {
      air = air.dropLast(1)
      start++
    }
    lead = lead.coerceIn(0, max(0, air.size - 1))
  }

  private fun down(i: Int, to: Double): Boolean {
    val leaf = air[i]
    return held?.i != i && leaf.flight.to == to && landed(leaf.pose, leaf.flight, leaf.at)
  }
}
