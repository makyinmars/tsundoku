package tsundoku.book.motion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Where a closed book lies on the shelf, in pixels from the top left. */
data class Slot(val x: Double, val y: Double, val wide: Double, val tall: Double)

/**
 * The opening, in seconds, as pure functions of time. The numbers were measured from the reference video frame by frame and
 * redraw it to within a few pixels. Only the pause before the cover opens is gone: it felt better without.
 */
data class Pace(
  /** The cover flies to the middle. It has leaned back after [lean], and the shelf is dark after [dusk]. */
  val lift: Double = 0.46,
  val lean: Double = 0.245,
  val dusk: Double = 0.33,
  /** From the tap to the moment the cover starts to open, unless the pages are still missing then. 0.887 in the video. */
  val hold: Double = 0.5,
  /** The cover swings over. The book moves aside and down with it, so the spine ends in the middle. */
  val swing: Double = 0.397,
  /** The first leaf follows this long after the cover, and every leaf takes [leaf]. */
  val riffle: Double = 0.265,
  val leaf: Double = 0.25,
  /** The camera comes round to straight above, this long after the cover. */
  val level: Double = 0.372,
  val levelling: Double = 0.341,
  /** The spread grows to fill the screen, this long after the cover. */
  val zoom: Double = 0.376,
  val zooming: Double = 0.413,
  /** How hard the closing book is pulled into its slot, in radians per second. */
  val pull: Double = 18.76,
) {
  /** The leaves follow each other a little slower every time. */
  fun start(leaf: Int) = riffle + 0.042 * leaf + 0.002 * leaf * leaf

  val landed get() = maxOf(zoom + zooming, level + levelling)

  companion object {
    /** Leaves in the riffle, if the book has that many before the page it opens at. */
    const val LEAVES = 5
  }
}

/** How the book is held in front of the reader. */
data class Stance(
  /** The middle of the spine, in pixels from the middle of the screen. y points up. */
  val x: Double = 0.0,
  val y: Double = 0.0,
  /** Pixels per page width. */
  val size: Double = 1.0,
  /** How far the book leans back, in radians. */
  val tilt: Double = 0.0,
  /** One divided by the distance of the eye, in screen heights. 0 is a drawing without perspective. */
  val near: Double = 0.0,
  /** How far the eye is from the middle of the screen, in pixels. y points up. Flat paper looks the same from everywhere. */
  val eyeX: Double = 0.0,
  val eyeY: Double = 0.0,
  /** 0 is flat as paper, 1 shows the boards and the stack. */
  val thick: Double = 0.0,
  /** How much paper darkens as it stands up. 0 is a flat drawing, which the closing book is. */
  val shade: Double = 1.0,
  /** How dark the shelf is. */
  val dim: Double = 0.0,
  /** 1 while reading: what the pages leave of the screen is black then. */
  val alone: Double = 0.0,
)

private fun mix(a: Double, b: Double, t: Double) = a + (b - a) * t

/** Sizes change by the same share in the same time, as they do for a thing that comes nearer. */
private fun grow(a: Double, b: Double, t: Double) = a * (b / a).pow(t)

fun mix(a: Stance, b: Stance, t: Double) = Stance(
  x = mix(a.x, b.x, t),
  y = mix(a.y, b.y, t),
  size = grow(a.size, b.size, t),
  tilt = mix(a.tilt, b.tilt, t),
  near = mix(a.near, b.near, t),
  eyeX = mix(a.eyeX, b.eyeX, t),
  eyeY = mix(a.eyeY, b.eyeY, t),
  thick = mix(a.thick, b.thick, t),
  shade = mix(a.shade, b.shade, t),
  dim = mix(a.dim, b.dim, t),
  alone = mix(a.alone, b.alone, t),
)

/** The boards stand out over the pages by this much. */
const val BOARD = 1.0256
/** How dark the shelf gets behind an open book. */
const val DIM = 0.72
/** Thickness of a board and of all pages together, in page widths. */
const val PLANK = 0.007
const val PAGES = 0.03

/** The most the held cover may measure, in screen heights. A wider or taller one would swing its corner off the screen. */
private const val HELD_WIDE = 0.4117
private const val HELD_TALL = 0.612
/** Where the middle of the held cover is, and how far below the middle the spine lies once the book is open, in screen heights. */
private const val HELD_LEFT = 0.0037
private const val HELD_HIGH = 0.0087
private const val OPEN_LOW = 0.1255
private const val TILT = 36 * PI / 180
private const val NEAR = 1 / 1.75
private const val BEND = 64 * PI / 180

/** Flat on the shelf. [wide] and [high] are the screen. */
fun onShelf(slot: Slot, wide: Double, high: Double, mirror: Double) = Stance(
  x = slot.x + slot.wide / 2 - wide / 2 + mirror * slot.wide / 2,
  y = high / 2 - slot.y - slot.tall / 2,
  size = slot.wide / BOARD,
  shade = 0.0,
)

/**
 * The book [t] seconds after the tap. The cover began to open [s] seconds ago, or will in -[s]. A page is [tall] times
 * as high as it is wide, and [page] pixels wide while reading.
 */
fun Pace.stance(t: Double, s: Double, shelf: Stance, page: Double, high: Double, tall: Double, mirror: Double): Stance {
  val up = glide(t / lift)
  val lean = glide(t / lean)
  val dusk = 1 - (1 - (t / dusk).coerceIn(0.0, 1.0)).pow(2)
  val aside = glide(s / swing)
  val level = 1 - swell((s - level) / levelling)
  val near = bezier((s - zoom) / zooming, 0.27, 0.0, 0.56, 1.0)
  // The middle of the front cover flies in a straight line. It is nearer to the eye than the spine on the table, so it looks bigger.
  val x = mix(shelf.x - mirror * shelf.size * BOARD / 2, -mirror * HELD_LEFT * high, up)
  val y = mix(shelf.y, HELD_HIGH * high, up)
  val looks = grow(shelf.size, high * min(HELD_WIDE, HELD_TALL / tall) / BOARD, up)
  val thick = (2 * PLANK + PAGES) * lean
  val held = looks / (1 + looks / high * NEAR * thick * cos(TILT * lean))
  val bigger = held / looks
  return Stance(
    x = (x * bigger + mirror * held * BOARD / 2) * (1 - aside),
    y = mix(y * bigger - held * thick * sin(TILT * lean), -OPEN_LOW * high, aside) * (1 - near),
    size = grow(held, page, near),
    tilt = TILT * lean * level,
    near = NEAR * level,
    thick = lean * level,
    dim = DIM * dusk,
    alone = near,
  )
}

/** How far the cover has swung, [s] seconds after it began. */
fun Pace.cover(s: Double) = PI * glide(s / swing)

/** A leaf of the riffle at [p] of its way over. The spine leads and the free edge trails. */
fun riffled(p: Double): Pose {
  val middle = PI * swell(p)
  val bend = BEND * sin(PI * p) / 2
  val edge = (middle - bend).coerceAtLeast(0.0)
  return Pose((middle + bend).coerceAtMost(PI), edge, edge)
}

/** The part of the way home that is left [t] seconds after the reader closed the book: a spring that never overshoots. */
fun Pace.left(t: Double) = (1 + pull * t) * exp(-pull * t)

private fun glide(p: Double) = bezier(p, 0.30, 0.27, 0.44, 1.0)

private fun swell(p: Double) = (1 - cos(PI * p.coerceIn(0.0, 1.0))) / 2

/** A cubic Bezier easing from 0 to 1, as in CSS. */
private fun bezier(p: Double, x1: Double, y1: Double, x2: Double, y2: Double): Double {
  if (p <= 0) return 0.0
  if (p >= 1) return 1.0
  fun at(t: Double, a: Double, b: Double) = 3 * (1 - t) * (1 - t) * t * a + 3 * (1 - t) * t * t * b + t * t * t
  var lo = 0.0
  var hi = 1.0
  repeat(24) {
    val mid = (lo + hi) / 2
    if (at(mid, x1, x2) < p) lo = mid else hi = mid
  }
  return at((lo + hi) / 2, y1, y2)
}
