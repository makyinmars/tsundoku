import Foundation
import simd

/// What the outside hears. Only finished things, never frames.
enum News: Equatable {
  case opened
  /// Once every page in the air is down, this many leaves will have turned.
  case place(Int)
  case middle
  /// The cover is back over its slot.
  case home
}

/// A book that can be opened, leafed through and closed. It is told about time and touches and says what to draw.
final class Book {
  /// Waiting is the shelf too: a book that is to lie open without a motion, as soon as its pages are there.
  private enum Stage { case shelf, waiting, opening, open, closing }

  private final class Finger {
    let x0: Double, y0: Double, t0: Double
    let path = Track()
    /// The furthest it has been from the spot where it came down, in pixels.
    var reach = 0.0
    /// The way it pulls a page off its stack: 1 onwards, -1 back, 0 not yet.
    var way = 0.0
    /// How far to the side it has pulled its page at most, in pixels. More than `slop`, and it decides where the page goes. More than a slip,
    /// and it keeps that page wherever it goes. One that it caught in the air is its own from the start.
    var pulled = 0.0

    init(_ x: Double, _ y: Double, _ time: Double) {
      (x0, y0, t0) = (x, y, time)
      path.add(time, x)
    }
  }

  /// Pixels per point.
  private var dp: Double
  /// How far a finger may wander and still tap, in pixels.
  private var slop: Double

  /// -1 for a book that reads from left to right.
  var mirror = 1.0
  /// A page is printed on the inside of the cover, so the paper there has to be as big as a page.
  var printed = false
  /// Reduce motion: no page follows the finger, and a tap or a swipe changes it at once.
  var calm = false
  /// Taps near the left and right edges turn pages.
  var edgeTaps = true
  /// Swaps which edge tap turns forward and which turns back.
  var swapTaps = false
  var news: [News] = []

  /// This many leaves will have turned once every page in the air is down. The outside has set it, or has heard of it.
  private(set) var place = 0

  private var stage = Stage.shelf
  /// All leaves of the book, and the ones of the riffle: from `first` to `place`. Those before stick to the cover until the book lies open.
  private var total = 0
  private var first = 0
  private var wide = 1.0
  private var high = 1.0
  /// Asked for again and again, because the shelf may move meanwhile. The book keeps this, so a view that owns the book has to pass one with
  /// `[weak self]`.
  private var slot = { Slot(x: 0, y: 0, wide: 1, tall: 1.5) }
  /// Seconds since this stage began.
  private var clock = 0.0
  /// When the cover begins to open. It moves back while pages are still missing, but an open cover never shuts again.
  private var due = 0.0
  private var stance = Stance()
  /// Where the book was when it began to close.
  private var from = Stance()
  private var leaves = Leaves(0, 0)
  private var finger: Finger?

  /// What lies on the right and what is in the air, nearest the right first.
  private var turned = 0
  private var air: [Pose] = []
  /// Nothing lies on the right yet, so the inside of the cover shows.
  private var bare: Bool { turned == first }

  /// The cover is about as big as it is on the shelf.
  var small: Bool { stage != .open && stance.size * BOARD < slot().wide * 1.1 }
  /// It is drawn, so the shelf's own cover has to hide.
  var out: Bool { stage != .shelf && stage != .waiting }
  /// How big a page is on screen while reading, in whole pixels.
  private(set) var pageWide = 1
  private(set) var pageTall = 1
  private var tall: Double { Double(pageTall) / Double(pageWide) }

  init(dp: Double, slop: Double) {
    self.dp = dp
    self.slop = slop
  }

  func scale(_ scale: Double) {
    dp = scale
    slop = 8 * scale
  }

  func room(_ width: Int, _ height: Int, tall: Double) {
    wide = Double(width)
    high = Double(height)
    pageWide = min(width / 2, roundToInt(high / tall))
    // Whole pixels above and below as well, so that a page at rest is drawn one to one.
    pageTall = height - 2 * roundToInt((high - Double(pageWide) * tall) / 2)
  }

  // ---------- opening and closing ----------

  /// Takes the book out of its `slot` and opens it at `place`.
  func open(_ slot: @escaping () -> Slot, leaves: Int, place: Int) {
    prepare(leaves, place, Pace.LEAVES)
    self.slot = slot
    stage = .opening
    clock = 0
    due = Pace.HOLD
    riffle()
    stance = shelf
  }

  /// Lays the book open at `place`, without a motion. An open one changes at once. Any other lies there as soon as its pages have come:
  /// sooner it would show blank paper.
  func lay(leaves: Int, place: Int) {
    prepare(leaves, place, 1)
    if stage != .open {
      stage = .waiting
      return
    }
    lie(place)
    look()
  }

  /// Folds the book, from however it is, into its `slot`.
  func close(_ slot: @escaping () -> Slot) {
    if !out { // nobody has seen it leave
      putAway()
      news.append(.home)
      return
    }
    self.slot = slot
    from = stance
    // Flat paper looks the same from everywhere, so the perspective can go before the cover folds over.
    if stage == .open && air.isEmpty { (from.near, from.eyeX, from.eyeY, from.shade) = (0, 0, 0, 0) }
    stage = .closing
    clock = 0
  }

  /// Back to the shelf at once.
  func putAway() {
    stage = .shelf
    news.removeAll()
  }

  private func prepare(_ leaves: Int, _ place: Int, _ riffled: Int) {
    finger = nil
    total = leaves
    self.place = place
    first = place - min(riffled, place)
  }

  private var home: Bool { stage == .closing && Pace.left(clock) < UNSEEN }

  private var shelf: Stance { onShelf(slot(), wide: wide, high: high, mirror: mirror) }

  /// The eye stays over the finger while a page is held.
  private var reading: Stance {
    let page = Double(pageWide)
    return Stance(
      size: page,
      cover: .pi,
      near: high / page / Paper.EYE,
      eyeX: -mirror * page * leaves.eye.x,
      eyeY: page * leaves.eye.y,
      dim: DIM,
      alone: 1
    )
  }

  /// The leaves of the opening, for the moment the clock shows.
  private func riffle() {
    let t = clock - due
    turned = first
    air = []
    for k in 0..<(place - first) {
      let p = (t - Pace.start(k)) / Pace.LEAF
      if p >= 1 { turned += 1 } else if p > 0 { air.append(riffled(p)) }
    }
  }

  private func advanceOpening(_ dt: Double, _ ready: Bool) {
    let shut = clock <= due
    clock += dt
    if shut && !ready { due = max(due, clock) }
    riffle()
    stance = Pace.stance(clock, clock - due, shelf, page: Double(pageWide), high: high, tall: tall, mirror: mirror)
    if clock - due >= Pace.landed { landed() }
  }

  private func landed() {
    stage = .open
    lie(place)
    if let finger { pull(finger) } // it may have come down while there was no page to pull yet
    look()
    news.append(.opened)
  }

  /// The last leaf lies on the back cover and stays.
  private func lie(_ place: Int) {
    first = 0
    leaves = Leaves(max(0, total - place - 1), place)
  }

  private func advanceClosing(_ dt: Double) {
    clock += dt
    let left = home ? 0 : Pace.left(clock)
    stance = mix(shelf, from, left)
    air = air.map { Pose(root: min($0.root, stance.cover), top: min($0.top, stance.cover), bottom: min($0.bottom, stance.cover)) }
    if home {
      air = []
      news.append(.home)
    }
  }

  // ---------- reading ----------

  /// Leaf space for a screen position.
  private func leafX(_ x: Double) -> Double { -mirror * (x - wide / 2) / Double(pageWide) }
  private func leafY(_ y: Double) -> Double { (high / 2 - y) / Double(pageWide) }

  /// Where a tap at `x` sends a page, or nil in the middle or when edge taps are off.
  private func side(_ x: Double) -> Double? {
    let at = leafX(x)
    if abs(at) <= TURN_ZONE || !edgeTaps { return nil }
    return (at > 0) != swapTaps ? .pi : 0
  }

  func down(_ x: Double, _ y: Double, _ time: Double) {
    if stage != .opening && stage != .open { return }
    // The newest finger has the page. One that was moving a page lets go at its own speed, one that only came to rest there did nothing.
    letGo(time, (finger?.reach ?? 0) <= ROLL * dp)
    let f = Finger(x, y, time)
    finger = f
    if stage == .opening { return }
    guard let i = leaves.touched(leafX(x), leafY(y), tall) else { return }
    // Quick taps and flicks at the edge each want a page of their own, not the one just sent off.
    if leaves.air[i].flight.to == side(x) { return }
    leaves.hold(i, leafX(x), leafY(y), tall)
    f.pulled = .infinity
  }

  func move(_ x: Double, _ y: Double, _ time: Double) {
    guard let f = finger else { return }
    f.path.add(time, x)
    f.reach = max(f.reach, hypot(x - f.x0, y - f.y0))
    if stage == .open { pull(f) }
  }

  /// Gives the finger the page it means by the way it has gone from where it came down.
  private func pull(_ f: Finger) {
    if calm { return }
    let dx = f.path.last - f.x0
    let way = dx * mirror > 0 ? 1.0 : -1.0
    // A finger often slips or rolls a little the wrong way as it lands. Back past that spot it takes the page of the other stack.
    if f.pulled <= SLIP * slop && way != f.way && abs(dx) > slop / 4 {
      f.way = way
      f.pulled = 0
      leaves.drop()
      if let i = leaves.meant(way) { leaves.hold(i, leafX(f.x0), leafY(f.y0), tall) }
    }
    if leaves.held != nil { f.pulled = max(f.pulled, abs(dx)) }
  }

  func up(_ time: Double) { letGo(time, false) }

  /// The system took the finger away: the page falls to the nearer side, and nothing counts as a tap.
  func cancel(_ time: Double) { letGo(time, true) }

  private func letGo(_ time: Double, _ lost: Bool) {
    guard let f = finger else { return }
    finger = nil
    if stage != .open { return }
    leave(f, time, lost)
    // The page is turned now, and not when it has landed. The system may end the app in between.
    let was = place
    place = leaves.end + leaves.air.count { $0.flight.to == .pi }
    if place != was { news.append(.place(place)) }
  }

  private func leave(_ f: Finger, _ time: Double, _ lost: Bool) {
    // Nobody takes hold of a page and thinks better of it in so short a time. So a brief touch is a tap or a swipe.
    let brief = !lost && time - f.t0 <= BRIEF
    let tap = brief && f.reach <= ROLL * dp
    let dx = (f.path.last - f.x0) * mirror
    let across = abs(dx) > f.reach / 2
    if calm && !tap {
      if !lost && across && abs(dx) > slop { turn(dx > 0 ? 1 : -1) }
      return
    }
    if f.pulled > slop && !tap {
      // A quick stroke down the page means nothing to the page it began to lift. One it caught in the air is let go where it is.
      if brief && !across && f.way != 0 { return leaves.drop() }
      let speed = lost ? 0 : mirror * f.path.speed(time)
      // A flick is a movement of the hand, so what counts is its speed in points, not in page widths.
      let glide = Double(pageWide) / dp / FLICK
      // A swipe turns its page, however gentle it was, unless the finger was on its way back to where it began.
      let swipe = brief && across && (dx + speed * glide) * f.way > 0
      leaves.letGo(leafX(f.path.last), -speed / Double(pageWide), glide, swipe ? f.way : 0)
      return
    }
    // A page the tap touched carries on as it was, and one that had only just begun to lift lies down again.
    leaves.drop()
    if !tap { return }
    switch side(f.x0) {
    case .pi: turn(1)
    case 0: turn(-1)
    default: if abs(leafX(f.x0)) <= TURN_ZONE { news.append(.middle) }
    }
  }

  private func turn(_ way: Int) {
    if !calm { return leaves.turn(Double(way)) }
    lie(max(0, min(leaves.end + way, leaves.end + leaves.start)))
    look()
  }

  private func advanceReading(_ dt: Double, _ now: Double) {
    if dt > 0 { leaves.step(finger.map { leafX($0.path.at(now - AIM)) } ?? 0, dt) }
    look()
  }

  private func look() {
    turned = leaves.end
    air = leaves.air.map(\.pose)
    stance = reading
  }

  // ---------- time ----------

  /// Moves everything on by `dt` seconds, to `now`. `ready` says whether the pages of the opening are there. True while something moves.
  func advance(_ dt: Double, now: Double, ready: Bool) -> Bool {
    switch stage {
    case .shelf: break
    case .waiting: if ready { landed() }
    case .opening: advanceOpening(dt, ready)
    case .open: advanceReading(dt, now)
    case .closing: if !home { advanceClosing(dt) }
    }
    return switch stage {
    case .shelf, .waiting: false // the next page that comes wakes the book
    case .opening: true
    // A page held still is a still picture. The next touch wakes the book.
    case .open: !air.isEmpty && !(leaves.still && finger?.path.rests(now - AIM) == true)
    case .closing: !home
    }
  }

  // ---------- what to draw ----------

  /// What the opening shows, in the order it comes into view. It waits for these, so nothing else belongs here.
  func urgent() -> [Face] {
    if stage != .opening && stage != .waiting { return [] }
    return [.cover, .inside] + stride(from: 2 * first + 1, through: min(2 * place + 1, 2 * total), by: 1).map(Face.page)
  }

  /// The faces that are or soon will be on screen, most urgent first.
  func faces() -> [Face] {
    if stage == .shelf { return [] }
    var out = urgent()
    func add(_ face: Face) { if !out.contains(face) { out.append(face) } }
    add(.cover)
    // Leaves that still stick to the cover are never seen: its inside shows instead. A book that is laid open has none.
    let stuck = stage == .waiting ? 0 : first
    func leaf(_ n: Int) {
      if n == stuck { add(.inside) }
      if n > stuck && n <= total {
        add(.page(2 * n - 1))
        add(.page(2 * n))
      }
    }
    let near = stage == .waiting ? place : turned
    let last = (stage == .opening || stage == .waiting ? place : turned + air.count) + 1
    for n in near...last { leaf(n) }
    for step in 1...3 {
      leaf(last + step)
      leaf(near - step)
    }
    return out
  }

  /// What to draw now, or nil while the book is on the shelf.
  func picture() -> Picture? {
    if !out { return nil }
    let s = stance
    let thick = Float(s.thick)
    let board = Float(PLANK) * thick
    let stack = Float(PAGES) * thick
    let right = bare ? 0 : stack * Float(turned) / Float(total)
    let left = stack - right
    let swing = Float(s.cover)
    // Paper lies a hair above what is under it. Two flat pages have nothing under them, and lie where they are drawn one to one.
    let lift: Float = thick > 0 ? 0.0008 : 0
    // The spine turns half as far as the cover. So the cover's hinge starts on top of the pages and ends beside them, on the table.
    let hingeX = (board + stack) * sin(swing / 2)
    let hinge = board + stack * cos(swing / 2)
    let boardTall = Float(tall * BOARD)
    let half = Float(tall)

    var slabs: [Slab] = []
    if thick > 0.001 {
      slabs = [
        Slab(angle: 0, x: 0, z: 0, from: 0, to: board, reach: Float(BOARD), tall: boardTall, paper: false),
        Slab(angle: 0, x: 0, z: 0, from: board, to: board + left, reach: 1, tall: half, paper: true),
        Slab(angle: atan2(hinge, -hingeX), x: 0, z: 0, from: -board / 4, to: 0, reach: hypot(hinge, hingeX), tall: boardTall, paper: false),
        Slab(angle: swing, x: hingeX, z: hinge, from: 0, to: board, reach: Float(BOARD), tall: boardTall, paper: false),
      ]
      if right > 0 { slabs.append(Slab(angle: swing, x: 0, z: hinge, from: -right, to: 0, reach: 1, tall: half, paper: true)) }
    }

    var sheets: [Sheet] = []
    let unread = turned + air.count
    sheets.append(Sheet(LEFT, 1, 0, board + left, half, unread < total ? .page(2 * unread + 1) : .inside, nil, page: unread < total))
    for i in air.indices.reversed() {
      let leaf = turned + 1 + i
      let z = board + left + (right - left) * (1 - Float(cos(air[i].root))) / 2 + 0.0012
      sheets.append(Sheet(air[i], 1, 0, z, half, .page(2 * leaf - 1), .page(2 * leaf)))
    }
    // These two swing together, each so far `above` the inside of the cover.
    let open = stiff(s.cover)
    func swung(_ x: Float, _ above: Float, _ length: Float, _ tall: Float, _ upper: Face?, _ lower: Face?, page: Bool) {
      sheets.append(Sheet(open, length, x - sin(swing) * above, hinge - cos(swing) * above, tall, upper, lower, page: page))
    }
    if !bare {
      swung(0, right + lift, 1, half, nil, .page(2 * turned), page: true)
    } else if printed {
      swung(hingeX, lift, 1, half, nil, .inside, page: true)
    } else {
      swung(hingeX, lift, Float(BOARD) * 0.99, boardTall * 0.985, nil, .inside, page: false)
    }
    swung(hingeX, -board - 0.0016, Float(BOARD), boardTall, .cover, nil, page: false)

    return Picture(
      camera: camera(s),
      // The black beside pages that don't fill the screen comes last and goes first.
      dim: Float(1 - (1 - s.dim) * (1 - pow(s.alone, 8))),
      shade: Float(s.shade),
      // It shows only below the book.
      shadow: Shadow(
        left: -Float(BOARD) + 0.05, right: max(0, -cos(swing)) * (hingeX + Float(BOARD)) - 0.05, half: boardTall / 2, blur: 0.045,
        drop: 0.1 * thick, strength: 0.22 * thick
      ),
      slabs: slabs, sheets: sheets
    )
  }

  /// From page widths to clip space.
  private func camera(_ s: Stance) -> simd_float4x4 {
    // Pixels: x to the right, y up, z towards the reader. The book turns about its own middle line.
    let c = cos(s.tilt)
    let n = sin(s.tilt)
    return simd_float4x4(
      column(s, s.size * mirror, 0, 0, 0),
      column(s, 0, s.size * c, -s.size * n, 0),
      column(s, 0, s.size * n, s.size * c, 0),
      column(s, s.x, s.y, 0, 1)
    )
  }

  private func column(_ s: Stance, _ x: Double, _ y: Double, _ z: Double, _ one: Double) -> SIMD4<Float> {
    let lean = z / high * s.near
    return [
      Float((x - s.eyeX * lean) * 2 / wide),
      Float((y - s.eyeY * lean) * 2 / high),
      // Everything between one DEEP before and one DEEP behind the screen gets a depth, at any distance of the eye.
      Float(-z / high / DEEP + one * s.near * DEEP),
      Float(one - lean),
    ]
  }
}

/// Nothing comes nearer than this or goes further, in screen heights.
private let DEEP = 1.3
/// A tap or a swipe is shorter than this, in seconds.
private let BRIEF = 0.4
/// A thumb may roll this far and still tap, in points.
private let ROLL = 24.0
/// Pages follow the finger this long before the frame, because a newer sample may not have come yet.
private let AIM = 0.005
/// A finger may go this many slops the wrong way before it means it.
private let SLIP = 2.0
/// A page let go at this speed, in points per second, goes on for one page width.
private let FLICK = 900.0
/// Taps further than this from the spine turn a page.
private let TURN_ZONE = 0.45
/// The last part of the way home, less than a pixel on any screen.
private let UNSEEN = 1 / 2000.0
