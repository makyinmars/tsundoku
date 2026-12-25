import Foundation

/// Where a closed book lies on the shelf, in pixels from the top left.
struct Slot { let x, y, wide, tall: Double }

/// The opening, in seconds, as pure functions of time. The numbers were measured from the reference video frame by frame and
/// redraw it to within a few pixels. Only the pause before the cover opens is gone: it felt better without.
enum Pace {
  /// The cover flies to the middle. It has leaned back after `LEAN`, and the shelf is dark after `DUSK`.
  static let LIFT = 0.46
  static let LEAN = 0.245
  static let DUSK = 0.33
  /// From the tap to the moment the cover starts to open, unless the pages are still missing then. 0.887 in the video.
  static let HOLD = 0.5
  /// The cover swings over. The book moves aside and down with it, so the spine ends in the middle.
  static let SWING = 0.397
  /// Leaves in the riffle, if the book has that many before the page it opens at.
  static let LEAVES = 5
  /// The first leaf follows this long after the cover, and every leaf takes `LEAF`.
  static let RIFFLE = 0.265
  static let LEAF = 0.25
  /// The camera comes round to straight above, this long after the cover.
  static let LEVEL = 0.372
  static let LEVELLING = 0.341
  /// The spread grows to fill the screen, this long after the cover.
  static let ZOOM = 0.376
  static let ZOOMING = 0.413
  /// How hard the closing book is pulled into its slot, in radians per second.
  static let PULL = 18.76

  /// The leaves follow each other a little slower every time.
  static func start(_ leaf: Int) -> Double { RIFFLE + 0.042 * Double(leaf) + 0.002 * Double(leaf) * Double(leaf) }

  static let landed = max(ZOOM + ZOOMING, LEVEL + LEVELLING)
}

/// How the book is held in front of the reader.
struct Stance {
  /// The middle of the spine, in pixels from the middle of the screen. y points up.
  var x = 0.0
  var y = 0.0
  /// Pixels per page width.
  var size = 1.0
  /// How far the book leans back, in radians.
  var tilt = 0.0
  /// How far the cover has swung, in radians. pi is all the way over.
  var cover = 0.0
  /// One divided by the distance of the eye, in screen heights. 0 is a drawing without perspective.
  var near = 0.0
  /// How far the eye is from the middle of the screen, in pixels. y points up. Flat paper looks the same from everywhere.
  var eyeX = 0.0
  var eyeY = 0.0
  /// 0 is flat as paper, 1 shows the boards and the stack.
  var thick = 0.0
  /// How much paper darkens as it stands up. 0 is a flat drawing, which the closing book is.
  var shade = 1.0
  /// How dark the shelf is.
  var dim = 0.0
  /// 1 while reading: what the pages leave of the screen is black then.
  var alone = 0.0
}

private func mix(_ a: Double, _ b: Double, _ t: Double) -> Double { a + (b - a) * t }

/// Sizes change by the same share in the same time, as they do for a thing that comes nearer.
private func grow(_ a: Double, _ b: Double, _ t: Double) -> Double { a * pow(b / a, t) }

func mix(_ a: Stance, _ b: Stance, _ t: Double) -> Stance {
  Stance(
    x: mix(a.x, b.x, t),
    y: mix(a.y, b.y, t),
    size: grow(a.size, b.size, t),
    tilt: mix(a.tilt, b.tilt, t),
    cover: mix(a.cover, b.cover, t),
    near: mix(a.near, b.near, t),
    eyeX: mix(a.eyeX, b.eyeX, t),
    eyeY: mix(a.eyeY, b.eyeY, t),
    thick: mix(a.thick, b.thick, t),
    shade: mix(a.shade, b.shade, t),
    dim: mix(a.dim, b.dim, t),
    alone: mix(a.alone, b.alone, t)
  )
}

/// The boards stand out over the pages by this much.
let BOARD = 1.0256
/// How dark the shelf gets behind an open book.
let DIM = 0.72
/// Thickness of a board and of all pages together, in page widths.
let PLANK = 0.007
let PAGES = 0.03

/// The most the held cover may measure, in screen heights. A wider or taller one would swing its corner off the screen.
private let HELD_WIDE = 0.4117
private let HELD_TALL = 0.612
/// Where the middle of the held cover is, and how far below the middle the spine lies once the book is open, in screen heights.
private let HELD_LEFT = 0.0037
private let HELD_HIGH = 0.0087
private let OPEN_LOW = 0.1255
private let TILT = 36 * Double.pi / 180
private let NEAR = 1 / 1.75
private let BEND = 64 * Double.pi / 180

/// Flat on the shelf. `wide` and `high` are the screen.
func onShelf(_ slot: Slot, wide: Double, high: Double, mirror: Double) -> Stance {
  Stance(
    x: slot.x + slot.wide / 2 - wide / 2 + mirror * slot.wide / 2,
    y: high / 2 - slot.y - slot.tall / 2,
    size: slot.wide / BOARD,
    shade: 0
  )
}

extension Pace {
  /// The book `t` seconds after the tap. The cover began to open `s` seconds ago, or will in -`s`. A page is `tall` times
  /// as high as it is wide, and `page` pixels wide while reading.
  static func stance(_ t: Double, _ s: Double, _ shelf: Stance, page: Double, high: Double, tall: Double, mirror: Double) -> Stance {
    let up = glide(t / LIFT)
    let lean = glide(t / LEAN)
    let dusk = 1 - pow(1 - clamp(t / DUSK, 0, 1), 2)
    let aside = glide(s / SWING)
    let level = 1 - swell((s - LEVEL) / LEVELLING)
    let near = bezier((s - ZOOM) / ZOOMING, 0.27, 0, 0.56, 1)
    // The middle of the front cover flies in a straight line. It is nearer to the eye than the spine on the table, so it looks bigger.
    let x = mix(shelf.x - mirror * shelf.size * BOARD / 2, -mirror * HELD_LEFT * high, up)
    let y = mix(shelf.y, HELD_HIGH * high, up)
    let looks = grow(shelf.size, high * min(HELD_WIDE, HELD_TALL / tall) / BOARD, up)
    let thick = (2 * PLANK + PAGES) * lean
    let held = looks / (1 + looks / high * NEAR * thick * cos(TILT * lean))
    let bigger = held / looks
    return Stance(
      x: (x * bigger + mirror * held * BOARD / 2) * (1 - aside),
      y: mix(y * bigger - held * thick * sin(TILT * lean), -OPEN_LOW * high, aside) * (1 - near),
      size: grow(held, page, near),
      tilt: TILT * lean * level,
      cover: .pi * aside,
      near: NEAR * level,
      thick: lean * level,
      dim: DIM * dusk,
      alone: near
    )
  }

  /// The part of the way home that is left `t` seconds after the reader closed the book: a spring that never overshoots.
  static func left(_ t: Double) -> Double { (1 + PULL * t) * exp(-PULL * t) }
}

/// A leaf of the riffle at `p` of its way over. The spine leads and the free edge trails.
func riffled(_ p: Double) -> Pose {
  let middle = .pi * swell(p)
  let bend = BEND * sin(.pi * p) / 2
  let edge = max(0, middle - bend)
  return Pose(root: min(.pi, middle + bend), top: edge, bottom: edge)
}

private func glide(_ p: Double) -> Double { bezier(p, 0.30, 0.27, 0.44, 1) }

private func swell(_ p: Double) -> Double { (1 - cos(.pi * clamp(p, 0, 1))) / 2 }

/// A cubic Bezier easing from 0 to 1, as in CSS.
private func bezier(_ p: Double, _ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double) -> Double {
  if p <= 0 { return 0 }
  if p >= 1 { return 1 }
  func at(_ t: Double, _ a: Double, _ b: Double) -> Double { 3 * (1 - t) * (1 - t) * t * a + 3 * (1 - t) * t * t * b + t * t * t }
  var lo = 0.0
  var hi = 1.0
  for _ in 0..<24 {
    let mid = (lo + hi) / 2
    if at(mid, x1, x2) < p { lo = mid } else { hi = mid }
  }
  return at((lo + hi) / 2, y1, y2)
}
