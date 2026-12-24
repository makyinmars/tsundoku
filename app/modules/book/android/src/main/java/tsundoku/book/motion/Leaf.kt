package tsundoku.book.motion

import kotlin.math.*

/*
 * One leaf of the book. Pure functions, no clock, no drawing. Units: page widths, radians, seconds.
 *
 * Leaf space: the spine is x = 0. A leaf starts flat on +x (angle 0) and ends flat on -x (angle PI). y runs up along
 * the spine, z points at the reader. Cut a leaf across the spine and you see a circular arc between two angles, where it
 * leaves the spine and at its free edge. Both stay in 0..PI, so no part of the sheet can dip below the page under it.
 */

/** How paper behaves. The numbers that are a matter of taste. */
data class Paper(
  /** Seconds the free edge follows the root late. */
  val lag: Double = 0.04,
  /** Bend of a leaf held still at vertical. */
  val rest: Double = 0.35,
  /** How far the other corner trails when one is pulled. 0 is a straight bend. */
  val twist: Double = 0.25,
  /** How high the eye is above the page, in page widths. The lower, the more a raised page swells. */
  val eye: Double = 6.0,
  /** How far the eye goes along with the finger. 1 is straight above it. */
  val gaze: Double = 1.75,
  /** How fast the eye drifts to its place while leaves are in the air, per second. */
  val look: Double = 20.0,
  /** Only while the eye is not there yet: the way over which a flat page peels off. */
  val lift: Double = 0.12,
  /** Nothing nearer the spine than this can be the handle. */
  val hold: Double = 0.2,
  /** How fast a caught leaf settles under the finger, per second. */
  val give: Double = 70.0,
  /** How far ahead a release looks, in seconds. [Book] sets it for its screen. */
  val glide: Double = 0.3,
  /** Seconds the root takes for a whole turn after a tap or a release. */
  val settle: Double = 0.36,
  /** Nothing turns faster, in radians per second. */
  val top: Double = 30.0,
)

/** One cut across the spine: the sheet's angle at the spine and at its free edge. */
data class Arc(val root: Double, val edge: Double)
/** A whole leaf: the free edge has one angle at each corner and runs straight between them. */
data class Pose(val root: Double, val top: Double, val bottom: Double)
/** A value on its way to a goal. */
data class Ease(val at: Double = 0.0, val speed: Double = 0.0)
/**
 * The eye looks straight down at the page and the screen is the page's plane. What lies flat stays put when the eye
 * moves, so the eye is free to go where it makes dragging exact.
 */
data class Eye(val x: Double = 0.0, val y: Double = 0.0, val h: Double = 6.0)
data class Spot(val x: Double, val z: Double)

fun clamp(x: Double, lo: Double, hi: Double) = min(hi, max(lo, x))
fun smooth(p: Double) = p * p * (3 - 2 * p)
/** sin(x) / x */
fun sinc(x: Double) = if (abs(x) < 1e-3) 1 - x * x / 6 else sin(x) / x
private fun wrap(x: Double) = x - 2 * PI * floor(x / (2 * PI) + 0.5)

/** Critically damped and exact, so one long step equals many short ones. */
fun ease(v: Ease, goal: Double, rate: Double, dt: Double): Ease {
  val a = v.at - goal
  val b = v.speed + rate * a
  val e = exp(-rate * dt)
  val left = (a + b * dt) * e
  return Ease(goal + left, b * e - rate * left)
}

// ---- the sheet

/** The leaf cut at a row, 0 at the top and 1 at the bottom. */
fun cut(p: Pose, row: Double) = Arc(p.root, p.top + (p.bottom - p.top) * row)

fun flat(way: Double): Pose {
  val a = if (way > 0) 0.0 else PI
  return Pose(a, a, a)
}

/** The point of the sheet at distance [s] from the spine, measured along the paper. */
fun point(a: Arc, s: Double): Spot {
  val half = (a.root - a.edge) * s / 2
  val r = s * sinc(half)
  return Spot(r * cos(a.root - half), r * sin(a.root - half))
}

/** The sheet's own angle at [s]. */
fun angle(a: Arc, s: Double) = a.root + (a.edge - a.root) * s
/** Angle and length of the straight line from the spine to the point at [s]. */
fun bearing(a: Arc, s: Double) = a.root - (a.root - a.edge) * s / 2
fun reach(a: Arc, s: Double) = s * sinc((a.root - a.edge) * s / 2)

// ---- the eye and the finger

/** Where a point at [a] and height [z] is seen on screen, and where on the paper a point seen at [on] is. */
fun seen(a: Double, z: Double, eye: Double, h: Double) = (a * h - eye * z) / (h - z)
fun unseen(on: Double, z: Double, eye: Double, h: Double) = (on * (h - z) + eye * z) / h
/** Where the eye belongs while a finger holds the spot seen at ([x], [y]). */
fun gaze(x: Double, y: Double, t: Paper) = Eye(t.gaze * x, y, t.eye)

/**
 * The bearing at which a point [r] from the spine is seen at [x]. Exact, except when the finger is farther out than the
 * eye: a lifted page then first swings outward, the exact answer starts at 2d instead of 0, and that jump is spread over
 * the last part of the page's reach.
 */
fun fingerBearing(x: Double, r: Double, eye: Eye, t: Paper): Double {
  val side = if (x < 0) -1.0 else 1.0
  val far = abs(x)
  if (far >= r) return if (side > 0) 0.0 else PI
  val d = atan2((x - eye.x) * side, eye.h)
  val left = 1 - min(1.0, (r - far) / min(t.lift, r))
  val up = d + acos(clamp(far / r * cos(d), -1.0, 1.0)) - 2 * max(0.0, d) * left * left
  return if (side > 0) up else PI - up
}

/** Which part of the sheet is under the finger: its distance from the spine, or null if the finger misses the sheet. */
fun under(a: Arc, x: Double, eye: Eye): Double? {
  fun inside(s: Double) = s >= -1e-9 && s <= 1 + 1e-9
  val d = atan2(x - eye.x, eye.h)
  val k = a.root - a.edge
  val c = a.root - d
  if (abs(k) < 1e-6) {
    val s = x * cos(d) / cos(c)
    return if (inside(s)) clamp(s, 0.0, 1.0) else null
  }
  val q = k * x * cos(d) - sin(c)
  if (abs(q) > 1) return null
  val turn = asin(q)
  var best: Double? = null
  for (ks in doubleArrayOf(wrap(c + turn), wrap(c + PI - turn))) {
    val s = ks / k
    if (inside(s) && (best == null || point(a, s).z > point(a, best).z)) best = clamp(s, 0.0, 1.0)
  }
  return best
}

// ---- how the free edge follows

/** Where the free edge wants to be for a given root angle: behind it in the air, flat at both ends. */
fun follow(root: Double, way: Double, t: Paper) = root - t.rest * way * sin(root)

/** The extra angle at one row while the finger holds another: none at the held row, trailing towards the far corner. */
private fun trailing(root: Double, row: Double, held: Double?, way: Double, t: Paper) =
  if (held == null) 0.0 else way * t.twist * (2 * held - 1) * (row - held) * sin(root)

/** Exact first-order lag over [dt] while the goal moves in a straight line. */
fun lagged(now: Double, from: Double, to: Double, dt: Double, lag: Double): Double {
  if (dt <= 0) return now
  val e = exp(-dt / lag)
  val q = lag / dt * (1 - e)
  return to * (1 - q) + from * (q - e) + now * e
}

/** The leaf after its root went to [root] in [dt]: both corners lag. [held] is the row in the finger's grip. */
private fun trail(p: Pose, root: Double, held: Double?, dt: Double, way: Double, t: Paper): Pose {
  fun goal(root: Double, row: Double) = follow(root, way, t) + trailing(root, row, held, way, t)
  fun corner(now: Double, row: Double) = lagged(now, goal(p.root, row), goal(root, row), dt, t.lag)
  return Pose(root, corner(p.top, 0.0), corner(p.bottom, 1.0))
}

/** How fast the free edge is closing in on the root. */
private fun edgeSpeed(p: Pose, a: Arc, way: Double, t: Paper) = (follow(p.root, way, t) - a.edge) / t.lag

// ---- held by a finger

/**
 * The handle is [s] from the spine at height [row]. [slip] is how far it was from the finger at the grab, at [x0], and
 * [off] what is left of the leaf's own motion after a catch.
 */
data class Grip(val s: Double, val row: Double, val x0: Double, val slip: Double, val off: Ease)
data class Step(val pose: Pose, val grip: Grip)

/** The finger moved onto the handle. The gap closes as the finger travels, never faster than the finger itself. */
fun handleX(g: Grip, x: Double) =
  if (g.slip == 0.0) x else x + g.slip * (1 - smooth(min(1.0, abs(x - g.x0) / (1.5 * abs(g.slip)))))

/** Take hold of a leaf. [speed] is how fast its root is turning now. */
fun grab(p: Pose, speed: Double, x: Double, row: Double, eye: Eye, way: Double, t: Paper): Grip {
  val a = cut(p, row)
  val s = max(t.hold, under(a, x, eye) ?: 1.0)
  val at = point(a, s)
  val slip = seen(at.x, at.z, eye.x, eye.h) - x
  val off = Ease(
    at = bearing(a, s) - fingerBearing(x + slip, reach(a, s), eye, t),
    speed = speed * (1 - s / 2) + edgeSpeed(p, a, way, t) * s / 2,
  )
  return Grip(s, row, x, if (abs(slip) < 1e-9) 0.0 else slip, off)
}

/** One step of a held leaf: the handle ends up under the finger, the free edge lags. */
fun hold(p: Pose, g: Grip, x: Double, eye: Eye, dt: Double, way: Double, t: Paper): Step {
  val off = ease(g.off, 0.0, t.give, dt)
  val on = handleX(g, x)
  val h = g.s / 2
  val now = cut(p, g.row)
  val e = exp(-dt / t.lag)
  val q = if (dt > 0) t.lag / dt * (1 - e) else 1.0
  val kept = follow(p.root, way, t) * (q - e) + now.edge * e
  val was = bearing(now, g.s)
  val most = t.top * dt
  var root = now.root
  var edge = now.edge
  var free = now.edge
  // The bend shortens the handle's distance from the spine a little, so go round a few times.
  repeat(5) {
    val aim = fingerBearing(on, g.s * sinc((root - edge) * h), eye, t) + off.at
    val want = clamp(clamp(aim, was - most, was + most), 0.0, PI)
    repeat(3) {
      val miss = root * (1 - h) + h * (follow(root, way, t) * (1 - q) + kept) - want
      root -= miss / (1 - h + h * (1 - q) * (1 - t.rest * way * cos(root)))
    }
    root = clamp(root, 0.0, PI)
    free = follow(root, way, t) * (1 - q) + kept
    // Once the root has met the page the finger moves the free edge instead, but near the spine it has little say.
    edge = clamp(free + ((want - root * (1 - h)) / h - free) * min(1.0, 4 * g.s * g.s), 0.0, PI)
  }
  val next = trail(p, root, g.row, dt, way, t)
  val push = edge - free
  return Step(Pose(root, clamp(next.top + push, 0.0, PI), clamp(next.bottom + push, 0.0, PI)), g.copy(off = off))
}

// ---- let go

/** The root on its way from where it was let go to flat. */
data class Flight(val from: Double, val speed: Double, val to: Double, val time: Double)
data class Turn(val root: Double, val speed: Double)

/** Send the root to [to], starting at the speed it has, without overshoot. [whole] is the time for a full turn. */
fun launch(from: Double, speed: Double, to: Double, whole: Double): Flight {
  val left = abs(to - from)
  val closing = if (to > from) speed else -speed
  var time = whole * sqrt(left / PI)
  if (closing > 0) time = min(time, 3 * left / closing)
  return Flight(from, speed, to, time)
}

/** The root's angle and speed [at] seconds after launch. */
fun flown(f: Flight, at: Double): Turn {
  if (at >= f.time) return Turn(f.to, 0.0)
  val p = at / f.time
  val run = f.from - f.to
  return Turn(
    clamp(f.to + run * (1 - smooth(p)) + f.speed * f.time * p * (1 - p) * (1 - p), 0.0, PI),
    -6 * p * (1 - p) * run / f.time + f.speed * (1 - p) * (1 - 3 * p),
  )
}

/** How fast a finger that is at [x] and moves with [vx] turns a page, if it holds it at the bearing [of] its place. */
private fun turning(x: Double, vx: Double, of: (Double) -> Double) = (of(x + 1e-4) - of(x - 1e-4)) / 2e-4 * vx

/**
 * Let go of a held leaf. The finger left at [x] with the speed [vx], in page widths per second. The leaf and the [eye] are
 * those of the last frame, when the finger was at [drawn]. The finger's place and speed say where the leaf goes, unless a swipe has [sent] it.
 */
fun release(p: Pose, g: Grip, drawn: Double, x: Double, vx: Double, eye: Eye, way: Double, t: Paper, sent: Double = 0.0): Flight {
  // The finger alone decides where the page goes. A frame that came late has bent it otherwise, so take a flat one.
  fun meant(x: Double) = handleX(g, x).let { fingerBearing(it, g.s, gaze(it, 0.0, t), t) }
  val ahead = if (sent != 0.0) sent else meant(x) + turning(x, vx, ::meant) * t.glide - PI / 2
  val to = if (ahead > 0) PI else 0.0
  // The page itself goes on at the speed it was seen to have. The eye rides along with the finger, so it is part of that.
  val a = cut(p, g.row)
  val on = handleX(g, drawn)
  fun shown(x: Double) = handleX(g, x).let { fingerBearing(it, reach(a, g.s), eye.copy(x = eye.x + t.gaze * (it - on)), t) }
  val speed = (turning(x, vx, ::shown) + g.off.speed - edgeSpeed(p, a, way, t) * g.s / 2) / (1 - g.s / 2)
  return launch(p.root, clamp(speed, -t.top, t.top), to, t.settle)
}

/** One step of a free leaf, from [at] to [at] + [dt] seconds after launch. */
fun fly(p: Pose, f: Flight, at: Double, dt: Double, way: Double, t: Paper) =
  trail(p, flown(f, at + dt).root, null, dt, way, t)

/** Flat enough to become part of the stack. */
fun landed(p: Pose, f: Flight, at: Double) = at >= f.time && max(abs(p.top - f.to), abs(p.bottom - f.to)) < 0.004

// ---- several leaves at once

/** Smallest angle between two arcs at equal distance from the spine. [ahead] is nearer PI. Negative: they cross. */
private fun arcGap(ahead: Arc, behind: Arc): Double {
  val ka = ahead.root - ahead.edge
  val kb = behind.root - behind.edge
  val r = min(sinc(ka / 2), sinc(kb / 2))
  fun tilt(k: Double) = asin(clamp(k * r / 2, -1.0, 1.0))
  return min(ahead.root - behind.root, ahead.root - tilt(ka) - (behind.root - tilt(kb)))
}

/** The same for whole leaves: the worse of the two corners, which bound every row between them. */
fun gap(ahead: Pose, behind: Pose) =
  min(arcGap(cut(ahead, 0.0), cut(behind, 0.0)), arcGap(cut(ahead, 1.0), cut(behind, 1.0)))

/** Swing a leaf about the spine. What the root cannot take because it has met the page goes to the free edge, and back. */
private fun swing(p: Pose, by: Double): Pose {
  val root = clamp(p.root + by, 0.0, PI)
  val rest = by + (p.root + by - root)
  val top = clamp(p.top + rest, 0.0, PI)
  val bottom = clamp(p.bottom + rest, 0.0, PI)
  val shortTop = p.top + rest - top
  val shortBottom = p.bottom + rest - bottom
  val short = if (by > 0) min(shortTop, shortBottom) else max(shortTop, shortBottom)
  return Pose(clamp(root + short, 0.0, PI), top, bottom)
}

/** Swing [start] forward (1) or back (-1) until it no longer crosses its neighbour. */
private fun clear(start: Pose, neighbour: Pose, sign: Double): Pose {
  var p = start
  repeat(16) {
    val cross = -(if (sign > 0) gap(p, neighbour) else gap(neighbour, p))
    if (cross <= 1e-9) return p
    p = swing(p, sign * cross)
  }
  return p
}

/** Keep leaves in order, index 0 nearest PI. The [lead] stays, the others are swung out of its way. */
fun apart(leaves: List<Pose>, lead: Int): List<Pose> {
  val out = leaves.toMutableList()
  for (i in lead - 1 downTo 0) out[i] = clear(out[i], out[i + 1], 1.0)
  for (i in lead + 1 until out.size) out[i] = clear(out[i], out[i - 1], -1.0)
  return out
}
