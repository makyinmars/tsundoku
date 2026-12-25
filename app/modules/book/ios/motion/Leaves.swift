import Foundation

/*
 * Several leaves at once: which one the finger gets, who gives way, who may land. Pure, no clock, no drawing.
 * Units and leaf space are those of Leaf.swift.
 */

/// A leaf in the air. `way` is 1 when it set out from the start side, `at` the seconds since its `flight` began.
struct Leaf { var pose: Pose, way: Double, speed: Double, flight: Flight, at: Double }
/// The leaf in the finger's grip, and where the finger is.
struct Held { var i: Int, grip: Grip, x: Double, y: Double }
private struct Hit { let s, row, paper, z: Double }

/// `start` leaves lie on the start side and `end` on the end side. `air` holds the ones that are not flat, nearest the
/// end side first. Two rules keep the pile physical:
///   order    leaves never pass each other: the one last touched wins, the others are swung out of its way
///   targets  read from the end side they are always pi, pi, ... 0, 0: a leaf cannot come down through another
final class Leaves {
  private(set) var start: Int, end: Int
  private(set) var air: [Leaf] = []
  private(set) var held: Held?
  private(set) var eye = Eye()
  /// The last step changed nothing that anyone could see.
  private(set) var still = false
  private var lead = 0
  /// How far the eye still is from where it belongs.
  private var driftX = Ease()
  private var driftY = Ease()

  init(_ start: Int, _ end: Int) {
    self.start = start
    self.end = end
  }

  /// The leaf in the air that the finger lands on, the topmost if there are several. y = 0 is the page's middle, y up.
  func touched(_ x: Double, _ y: Double, _ height: Double) -> Int? {
    var best: Int?
    var top = -1.0
    for (i, leaf) in air.enumerated() {
      if let hit = meet(leaf, x, y, height), hit.s > 0.02, abs(hit.paper) <= height / 2, hit.z > top {
        top = hit.z
        best = i
      }
    }
    return best
  }

  /// The leaf a swipe or a tap means, taken off its stack if it was lying down. A leaf on its way back is turned round
  /// before a new one starts.
  func meant(_ way: Double) -> Int? {
    if let back = way > 0 ? air.firstIndex(where: { $0.flight.to == 0 }) : air.lastIndex(where: { $0.flight.to == .pi }) { return back }
    if way > 0 {
      if start == 0 { return nil }
      start -= 1
      air.append(fresh(way))
      return air.count - 1
    }
    if end == 0 { return nil }
    end -= 1
    air.insert(fresh(way), at: 0)
    return 0
  }

  /// Take hold of leaf `i` with the finger at (`x`, `y`). `height` is the page's height.
  func hold(_ i: Int, _ x: Double, _ y: Double, _ height: Double) {
    let leaf = air[i]
    let hit = meet(leaf, x, y, height) ?? Hit(s: 1, row: rowOf(y, height), paper: y, z: 0)
    // With everything flat nobody can see the eye move, so it goes straight to its place.
    let flat = air.count == 1 && sin(leaf.pose.root) + sin(leaf.pose.top) + sin(leaf.pose.bottom) < 1e-6
    if flat { eye = gaze(max(Paper.HOLD, hit.s) * cos(leaf.pose.root), hit.paper) }
    let grip = grab(leaf.pose, leaf.speed, x, hit.row, eye, leaf.way)
    let goal = gaze(handleX(grip, x), hit.paper)
    lead = i
    held = Held(i: i, grip: grip, x: x, y: hit.paper)
    driftX.at = eye.x - goal.x
    driftY.at = eye.y - goal.y
  }

  /// Let go at `x`, which may be further than the last frame had it. `vx` is the finger's speed across the screen, and `glide` how far ahead
  /// it counts, in seconds. A swipe has `sent` the leaf onwards (1) or back (-1).
  func letGo(_ x: Double, _ vx: Double, _ glide: Double, _ sent: Double = 0) {
    guard let h = held else { return }
    let leaf = air[h.i]
    freed(h, release(leaf.pose, h.grip, h.x, x, vx, eye, leaf.way, glide, sent), vx)
  }

  /// The finger lifted without having moved, or the system took the touch away: the leaf goes on to where it was going.
  func drop() {
    guard let h = held else { return }
    let leaf = air[h.i]
    freed(h, launch(leaf.pose.root, 0, leaf.flight.to), 0)
  }

  /// A tap.
  func turn(_ way: Double) {
    guard let i = meant(way) else { return }
    send(i, way > 0 ? .pi : 0)
    lead = i
  }

  /// Go on by `dt` seconds. While a leaf is held, `x` is where the finger is now.
  func step(_ x: Double, _ dt: Double) {
    let before = eye
    held?.x = x
    look(dt)
    let were = air
    let moved = were.enumerated().map { i, leaf in
      guard let h = held, h.i == i else { return fly(leaf.pose, leaf.flight, leaf.at, dt, leaf.way) }
      let next = Book::hold(leaf.pose, h.grip, x, eye, dt, leaf.way) // the function, not the method above
      held?.grip = next.grip
      return next.pose
    }
    let poses = apart(moved, lead)
    for (i, leaf) in were.enumerated() {
      let pose = poses[i]
      air[i].pose = pose
      air[i].speed = clamp((pose.root - leaf.pose.root) / dt, -Paper.TOP, Paper.TOP)
      if held?.i == i { continue }
      if differs(pose, moved[i], 1e-9) {
        // A leaf that was pushed goes on from where it was pushed to, at the speed it was given.
        send(i, leaf.flight.to)
      } else {
        air[i].speed = flown(leaf.flight, leaf.at + dt).speed
        air[i].at = leaf.at + dt
      }
    }
    still = abs(eye.x - before.x) + abs(eye.y - before.y) < 1e-5 && poses.indices.allSatisfy { !differs(poses[$0], were[$0].pose, 1e-5) }
    land()
  }

  private func fresh(_ way: Double) -> Leaf {
    let pose = stiff(way > 0 ? 0 : .pi)
    return Leaf(pose: pose, way: way, speed: 0, flight: launch(pose.root, 0, pose.root), at: 0)
  }

  private func send(_ i: Int, _ to: Double) {
    air[i].flight = launch(air[i].pose.root, air[i].speed, to)
    air[i].at = 0
  }

  private func rowOf(_ paper: Double, _ height: Double) -> Double { clamp(0.5 - paper / height, 0, 1) }

  /// Where the finger meets a leaf. The row depends on the leaf's height there and the other way round, so three rounds.
  private func meet(_ leaf: Leaf, _ x: Double, _ y: Double, _ height: Double) -> Hit? {
    var paper = y
    var hit: Hit?
    for _ in 0..<3 {
      let row = rowOf(paper, height)
      let arc = cut(leaf.pose, row)
      guard let s = under(arc, x, eye) else { return nil }
      let z = point(arc, s).z
      paper = unseen(y, z, eye.y)
      hit = Hit(s: s, row: row, paper: paper, z: z)
    }
    return hit
  }

  private func freed(_ h: Held, _ flight: Flight, _ vx: Double) {
    let goal = gaze(handleX(h.grip, h.x), h.y)
    for j in air.indices {
      let inTheWay = flight.to == .pi ? j < h.i : j > h.i
      if j == h.i {
        air[j].flight = flight
        air[j].at = 0
        air[j].speed = flight.speed
      } else if inTheWay && air[j].flight.to != flight.to {
        send(j, flight.to) // it has to go the same way
      }
    }
    driftX = Ease(at: goal.x + driftX.at, speed: Paper.GAZE * vx + driftX.speed)
    driftY.at = goal.y + driftY.at
    held = nil
  }

  private func look(_ dt: Double) {
    if air.isEmpty {
      driftX = Ease()
      driftY = Ease()
    } else {
      driftX = ease(driftX, 0, Paper.LOOK, dt)
      driftY = ease(driftY, 0, Paper.LOOK, dt)
    }
    let goal = held.map { gaze(handleX($0.grip, $0.x), $0.y) } ?? Eye()
    eye = Eye(x: goal.x + driftX.at, y: goal.y + driftY.at)
  }

  private func differs(_ a: Pose, _ b: Pose, _ by: Double) -> Bool { abs(a.root - b.root) + abs(a.top - b.top) + abs(a.bottom - b.bottom) > by }

  /// Only the outermost leaf may land, or one still in the air would be left under a flat page.
  private func land() {
    while !air.isEmpty && down(0, .pi) {
      air.removeFirst()
      end += 1
      lead -= 1
      held?.i -= 1
    }
    while !air.isEmpty && down(air.count - 1, 0) {
      air.removeLast()
      start += 1
    }
    lead = max(0, min(lead, air.count - 1))
  }

  private func down(_ i: Int, _ to: Double) -> Bool {
    let leaf = air[i]
    return held?.i != i && leaf.flight.to == to && landed(leaf.pose, leaf.flight, leaf.at)
  }
}
