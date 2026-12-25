import Foundation

/*
 * One leaf of the book. Pure functions, no clock, no drawing. Units: page widths, radians, seconds.
 *
 * Leaf space: the spine is x = 0. A leaf starts flat on +x (angle 0) and ends flat on -x (angle pi). y runs up along
 * the spine, z points at the reader. Cut a leaf across the spine and you see a circular arc between two angles, where it
 * leaves the spine and at its free edge. Both stay in 0...pi, so no part of the sheet can dip below the page under it.
 */

/// How paper behaves. The numbers that are a matter of taste.
enum Paper {
  /// Seconds the free edge follows the root late.
  static let LAG = 0.04
  /// Bend of a leaf held still at vertical.
  static let REST = 0.35
  /// How far the other corner trails when one is pulled. 0 is a straight bend. Together with `REST` it has to stay below 1.
  static let TWIST = 0.25
  /// How high the eye is above the page, in page widths. The lower, the more a raised page swells.
  static let EYE = 6.0
  /// How far the eye goes along with the finger. 1 is straight above it, and 1 + EYE / 8 feels the same from any height.
  static let GAZE = 1.75
  /// How fast the eye drifts to its place while leaves are in the air, per second.
  static let LOOK = 20.0
  /// Only while the eye is not there yet: the way over which a flat page peels off.
  static let LIFT = 0.12
  /// Nothing nearer the spine than this can be the handle.
  static let HOLD = 0.2
  /// How fast a caught leaf settles under the finger, per second.
  static let GIVE = 70.0
  /// Seconds the root takes for a whole turn after a tap or a release.
  static let SETTLE = 0.36
  /// Nothing turns faster, in radians per second.
  static let TOP = 30.0
}

/// One cut across the spine: the sheet's angle at the spine and at its free edge.
struct Arc { let root, edge: Double }
/// A whole leaf: the free edge has one angle at each corner and runs straight between them.
struct Pose { let root, top, bottom: Double }
/// A value on its way to a goal.
struct Ease { var at = 0.0, speed = 0.0 }
/// The eye looks straight down at the page and the screen is the page's plane. What lies flat stays put when the eye
/// moves, so the eye is free to go where it makes dragging exact.
struct Eye { var x = 0.0, y = 0.0 }
struct Spot { let x, z: Double }

func clamp(_ x: Double, _ lo: Double, _ hi: Double) -> Double { min(hi, max(lo, x)) }
func smooth(_ p: Double) -> Double { p * p * (3 - 2 * p) }
/// sin(x) / x
func sinc(_ x: Double) -> Double { abs(x) < 1e-3 ? 1 - x * x / 6 : sin(x) / x }
private func wrap(_ x: Double) -> Double { x - 2 * .pi * floor(x / (2 * .pi) + 0.5) }

/// Critically damped and exact, so one long step equals many short ones.
func ease(_ v: Ease, _ goal: Double, _ rate: Double, _ dt: Double) -> Ease {
  let a = v.at - goal
  let b = v.speed + rate * a
  let e = exp(-rate * dt)
  let left = (a + b * dt) * e
  return Ease(at: goal + left, speed: b * e - rate * left)
}

// ---- the sheet

/// The leaf cut at a row, 0 at the top and 1 at the bottom.
func cut(_ p: Pose, _ row: Double) -> Arc { Arc(root: p.root, edge: p.top + (p.bottom - p.top) * row) }

/// The point of the sheet at distance `s` from the spine, measured along the paper.
func point(_ a: Arc, _ s: Double) -> Spot {
  let half = (a.root - a.edge) * s / 2
  let r = s * sinc(half)
  return Spot(x: r * cos(a.root - half), z: r * sin(a.root - half))
}

/// Angle and length of the straight line from the spine to the point at `s`.
func bearing(_ a: Arc, _ s: Double) -> Double { a.root - (a.root - a.edge) * s / 2 }
func reach(_ a: Arc, _ s: Double) -> Double { s * sinc((a.root - a.edge) * s / 2) }

// ---- the eye and the finger

/// Where a point at `a` and height `z` is seen on screen, and where on the paper a point seen at `on` is.
func seen(_ a: Double, _ z: Double, _ eye: Double) -> Double { (a * Paper.EYE - eye * z) / (Paper.EYE - z) }
func unseen(_ on: Double, _ z: Double, _ eye: Double) -> Double { (on * (Paper.EYE - z) + eye * z) / Paper.EYE }
/// Where the eye belongs while a finger holds the spot seen at (`x`, `y`).
func gaze(_ x: Double, _ y: Double) -> Eye { Eye(x: Paper.GAZE * x, y: y) }

/// The bearing at which a point `r` from the spine is seen at `x`. Exact, except when the finger is farther out than the
/// eye: a lifted page then first swings outward, the exact answer starts at 2d instead of 0, and that jump is spread over
/// the last part of the page's reach.
func fingerBearing(_ x: Double, _ r: Double, _ eye: Eye) -> Double {
  let side = x < 0 ? -1.0 : 1.0
  let far = abs(x)
  if far >= r { return side > 0 ? 0 : .pi }
  let d = atan2((x - eye.x) * side, Paper.EYE)
  let left = 1 - min(1, (r - far) / min(Paper.LIFT, r))
  let up = d + acos(clamp(far / r * cos(d), -1, 1)) - 2 * max(0, d) * left * left
  return side > 0 ? up : .pi - up
}

/// Which part of the sheet is under the finger: its distance from the spine, or nil if the finger misses the sheet.
func under(_ a: Arc, _ x: Double, _ eye: Eye) -> Double? {
  func inside(_ s: Double) -> Bool { s >= -1e-9 && s <= 1 + 1e-9 }
  let d = atan2(x - eye.x, Paper.EYE)
  let k = a.root - a.edge
  let c = a.root - d
  if abs(k) < 1e-6 {
    let s = x * cos(d) / cos(c)
    return inside(s) ? clamp(s, 0, 1) : nil
  }
  let q = k * x * cos(d) - sin(c)
  if abs(q) > 1 { return nil }
  let turn = asin(q)
  var best: Double?
  for ks in [wrap(c + turn), wrap(c + .pi - turn)] {
    let s = ks / k
    if inside(s), best.map({ point(a, s).z > point(a, $0).z }) ?? true { best = clamp(s, 0, 1) }
  }
  return best
}

// ---- how the free edge follows

/// Where the free edge wants to be for a given root angle: behind it in the air, flat at both ends.
func follow(_ root: Double, _ way: Double) -> Double { root - Paper.REST * way * sin(root) }

/// The extra angle at one row while the finger holds another: none at the held row, trailing towards the far corner.
private func trailing(_ root: Double, _ row: Double, _ held: Double?, _ way: Double) -> Double {
  held.map { way * Paper.TWIST * (2 * $0 - 1) * (row - $0) * sin(root) } ?? 0
}

/// Exact first-order lag over `dt` while the goal moves in a straight line.
func lagged(_ now: Double, _ from: Double, _ to: Double, _ dt: Double, _ lag: Double) -> Double {
  if dt <= 0 { return now }
  let e = exp(-dt / lag)
  let q = lag / dt * (1 - e)
  return to * (1 - q) + from * (q - e) + now * e
}

/// The leaf after its root went to `root` in `dt`: both corners lag. `held` is the row in the finger's grip.
private func trail(_ p: Pose, _ root: Double, _ held: Double?, _ dt: Double, _ way: Double) -> Pose {
  func goal(_ root: Double, _ row: Double) -> Double { follow(root, way) + trailing(root, row, held, way) }
  func corner(_ now: Double, _ row: Double) -> Double { lagged(now, goal(p.root, row), goal(root, row), dt, Paper.LAG) }
  return Pose(root: root, top: corner(p.top, 0), bottom: corner(p.bottom, 1))
}

/// How fast the free edge is closing in on the root.
private func edgeSpeed(_ p: Pose, _ a: Arc, _ way: Double) -> Double { (follow(p.root, way) - a.edge) / Paper.LAG }

// ---- held by a finger

/// The handle is `s` from the spine at height `row`. `slip` is how far it was from the finger at the grab, at `x0`, and
/// `off` what is left of the leaf's own motion after a catch.
struct Grip { var s, row, x0, slip: Double, off: Ease }
struct Step { let pose: Pose, grip: Grip }

/// The finger moved onto the handle. The gap closes as the finger travels, never faster than the finger itself.
func handleX(_ g: Grip, _ x: Double) -> Double {
  g.slip == 0 ? x : x + g.slip * (1 - smooth(min(1, abs(x - g.x0) / (1.5 * abs(g.slip)))))
}

/// Take hold of a leaf. `speed` is how fast its root is turning now.
func grab(_ p: Pose, _ speed: Double, _ x: Double, _ row: Double, _ eye: Eye, _ way: Double) -> Grip {
  let a = cut(p, row)
  let s = max(Paper.HOLD, under(a, x, eye) ?? 1)
  let at = point(a, s)
  let slip = seen(at.x, at.z, eye.x) - x
  let off = Ease(
    at: bearing(a, s) - fingerBearing(x + slip, reach(a, s), eye),
    speed: speed * (1 - s / 2) + edgeSpeed(p, a, way) * s / 2
  )
  return Grip(s: s, row: row, x0: x, slip: abs(slip) < 1e-9 ? 0 : slip, off: off)
}

/// One step of a held leaf: the handle ends up under the finger, the free edge lags.
func hold(_ p: Pose, _ g: Grip, _ x: Double, _ eye: Eye, _ dt: Double, _ way: Double) -> Step {
  let off = ease(g.off, 0, Paper.GIVE, dt)
  let on = handleX(g, x)
  let h = g.s / 2
  let now = cut(p, g.row)
  let e = exp(-dt / Paper.LAG)
  let q = dt > 0 ? Paper.LAG / dt * (1 - e) : 1
  let kept = follow(p.root, way) * (q - e) + now.edge * e
  let was = bearing(now, g.s)
  let most = Paper.TOP * dt
  var root = now.root
  var edge = now.edge
  var free = now.edge
  // The bend shortens the handle's distance from the spine a little, so go round a few times.
  for _ in 0..<5 {
    let aim = fingerBearing(on, g.s * sinc((root - edge) * h), eye) + off.at
    let want = clamp(clamp(aim, was - most, was + most), 0, .pi)
    for _ in 0..<3 {
      let miss = root * (1 - h) + h * (follow(root, way) * (1 - q) + kept) - want
      root -= miss / (1 - h + h * (1 - q) * (1 - Paper.REST * way * cos(root)))
    }
    root = clamp(root, 0, .pi)
    free = follow(root, way) * (1 - q) + kept
    // Once the root has met the page the finger moves the free edge instead, but near the spine it has little say.
    edge = clamp(free + ((want - root * (1 - h)) / h - free) * min(1, 4 * g.s * g.s), 0, .pi)
  }
  let next = trail(p, root, g.row, dt, way)
  let push = edge - free
  var grip = g
  grip.off = off
  return Step(pose: Pose(root: root, top: clamp(next.top + push, 0, .pi), bottom: clamp(next.bottom + push, 0, .pi)), grip: grip)
}

// ---- let go

/// The root on its way from where it was let go to flat.
struct Flight { let from, speed, to, time: Double }
struct Turn { let root, speed: Double }

/// Send the root to `to`, starting at the speed it has, without overshoot.
func launch(_ from: Double, _ speed: Double, _ to: Double) -> Flight {
  let left = abs(to - from)
  let closing = to > from ? speed : -speed
  var time = Paper.SETTLE * sqrt(left / .pi)
  if closing > 0 { time = min(time, 3 * left / closing) }
  return Flight(from: from, speed: speed, to: to, time: time)
}

/// The root's angle and speed `at` seconds after launch.
func flown(_ f: Flight, _ at: Double) -> Turn {
  if at >= f.time { return Turn(root: f.to, speed: 0) }
  let p = at / f.time
  let run = f.from - f.to
  return Turn(
    root: clamp(f.to + run * (1 - smooth(p)) + f.speed * f.time * p * (1 - p) * (1 - p), 0, .pi),
    speed: -6 * p * (1 - p) * run / f.time + f.speed * (1 - p) * (1 - 3 * p)
  )
}

/// How fast a finger that is at `x` and moves with `vx` turns a page, if it holds it at the bearing `of` its place.
private func turning(_ x: Double, _ vx: Double, _ of: (Double) -> Double) -> Double { (of(x + 1e-4) - of(x - 1e-4)) / 2e-4 * vx }

/// Let go of a held leaf. The finger left at `x` with the speed `vx`, in page widths per second. The leaf and the `eye` are
/// those of the last frame, when the finger was at `drawn`. The leaf goes to the side where the finger would have it `glide` seconds later,
/// unless a swipe has `sent` it.
func release(
  _ p: Pose, _ g: Grip, _ drawn: Double, _ x: Double, _ vx: Double, _ eye: Eye, _ way: Double, _ glide: Double, _ sent: Double = 0
) -> Flight {
  // The finger alone decides where the page goes. A frame that came late has bent it otherwise, so take a flat one.
  func meant(_ x: Double) -> Double {
    let on = handleX(g, x)
    return fingerBearing(on, g.s, gaze(on, 0))
  }
  let ahead = sent != 0 ? sent : meant(x) + turning(x, vx, meant) * glide - .pi / 2
  let to = ahead > 0 ? .pi : 0.0
  // The page itself goes on at the speed it was seen to have. The eye rides along with the finger, so it is part of that.
  let a = cut(p, g.row)
  let on = handleX(g, drawn)
  func shown(_ x: Double) -> Double {
    let now = handleX(g, x)
    return fingerBearing(now, reach(a, g.s), Eye(x: eye.x + Paper.GAZE * (now - on), y: eye.y))
  }
  let speed = (turning(x, vx, shown) + g.off.speed - edgeSpeed(p, a, way) * g.s / 2) / (1 - g.s / 2)
  return launch(p.root, clamp(speed, -Paper.TOP, Paper.TOP), to)
}

/// One step of a free leaf, from `at` to `at` + `dt` seconds after launch.
func fly(_ p: Pose, _ f: Flight, _ at: Double, _ dt: Double, _ way: Double) -> Pose { trail(p, flown(f, at + dt).root, nil, dt, way) }

/// Flat enough to become part of the stack.
func landed(_ p: Pose, _ f: Flight, _ at: Double) -> Bool { at >= f.time && max(abs(p.top - f.to), abs(p.bottom - f.to)) < 0.004 }

// ---- several leaves at once

/// Smallest angle between two arcs at equal distance from the spine. `ahead` is nearer pi. Negative: they cross.
private func arcGap(_ ahead: Arc, _ behind: Arc) -> Double {
  let ka = ahead.root - ahead.edge
  let kb = behind.root - behind.edge
  let r = min(sinc(ka / 2), sinc(kb / 2))
  func tilt(_ k: Double) -> Double { asin(clamp(k * r / 2, -1, 1)) }
  return min(ahead.root - behind.root, ahead.root - tilt(ka) - (behind.root - tilt(kb)))
}

/// The same for whole leaves: the worse of the two corners, which bound every row between them.
func gap(_ ahead: Pose, _ behind: Pose) -> Double {
  min(arcGap(cut(ahead, 0), cut(behind, 0)), arcGap(cut(ahead, 1), cut(behind, 1)))
}

/// Swing a leaf about the spine. What the root cannot take because it has met the page goes to the free edge, and back.
private func swing(_ p: Pose, _ by: Double) -> Pose {
  let root = clamp(p.root + by, 0, .pi)
  let rest = by + (p.root + by - root)
  let top = clamp(p.top + rest, 0, .pi)
  let bottom = clamp(p.bottom + rest, 0, .pi)
  let shortTop = p.top + rest - top
  let shortBottom = p.bottom + rest - bottom
  let short = by > 0 ? min(shortTop, shortBottom) : max(shortTop, shortBottom)
  return Pose(root: clamp(root + short, 0, .pi), top: top, bottom: bottom)
}

/// Swing `start` forward (1) or back (-1) until it no longer crosses its neighbour.
private func clear(_ start: Pose, _ neighbour: Pose, _ sign: Double) -> Pose {
  var p = start
  for _ in 0..<16 {
    let cross = -(sign > 0 ? gap(p, neighbour) : gap(neighbour, p))
    if cross <= 1e-9 { return p }
    p = swing(p, sign * cross)
  }
  return p
}

/// Keep leaves in order, index 0 nearest pi. The `lead` stays, the others are swung out of its way.
func apart(_ leaves: [Pose], _ lead: Int) -> [Pose] {
  var out = leaves
  for i in stride(from: lead - 1, through: 0, by: -1) { out[i] = clear(out[i], out[i + 1], 1) }
  for i in stride(from: lead + 1, to: out.count, by: 1) { out[i] = clear(out[i], out[i - 1], -1) }
  return out
}
