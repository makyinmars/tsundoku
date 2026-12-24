package tsundoku.book.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the outside hears. Only finished things, never frames. */
sealed interface News {
  data object Opened : News
  /** Once every page in the air is down, this many leaves will have turned. */
  data class Place(val leaf: Int) : News
  data object Middle : News
  /** The cover is back over its slot. */
  data object Home : News
}

/** A book that can be opened, leafed through and closed. It is told about time and touches and says what to draw. */
class Book(
  /** Pixels per dp. */
  private val dp: Double,
  /** How far a finger may wander and still tap, in pixels. */
  private val slop: Double,
) {
  /** Waiting is the shelf too: a book that is to lie open without a motion, as soon as its pages are there. */
  private enum class Stage { Shelf, Waiting, Opening, Open, Closing }

  private class Finger(val x0: Double, val y0: Double, val t0: Double) {
    val path = Track().also { it.add(t0, x0) }
    /** The furthest it has been from the spot where it came down, in pixels. */
    var reach = 0.0
    /** The way it pulls a page off its stack: 1 onwards, -1 back, 0 not yet. */
    var way = 0.0
    /** It decides where its page goes: it caught it in the air, or went far enough to the side. */
    var sure = false
    /** It keeps its page, wherever it goes: it caught it in the air, or pulled it further than a slip. */
    var keeps = false
  }

  var paper = Paper()
    set(value) {
      field = value
      leaves.t = here
    }
  /** The paper on this screen. A flick is a movement of the hand, so what counts is its speed in dp, not in page widths. */
  private val here get() = paper.copy(glide = pageWide / dp / FLICK)
  var pace = Pace()
  /** -1 for a book that reads from left to right. */
  var mirror = 1.0
  /** A page is printed on the inside of the cover, so the paper there has to be as big as a page. */
  var printed = false
  /** Reduce motion: no page follows the finger, and a tap or a swipe changes it at once. */
  var calm = false
  val news = ArrayDeque<News>()

  private var stage = Stage.Shelf
  /** All leaves of the book, and the ones of the riffle: from [first] to [goal]. */
  private var total = 0
  private var first = 0
  private var goal = 0
  private var wide = 1.0
  private var high = 1.0
  private var tall = 1.5
  private var slot = { Slot(0.0, 0.0, 1.0, 1.5) }
  /** Seconds since this stage began. */
  private var clock = 0.0
  /** When the cover begins to open. It moves back while pages are still missing, but an open cover never shuts again. */
  private var due = 0.0
  private var stance = Stance()
  /** Where the book was when it began to close. */
  private var from = stance
  private var coverFrom = 0.0
  private var cover = 0.0
  private var leaves = Leaves(0, 0, paper)
  private var finger: Finger? = null

  /** What lies on the right and what is in the air, nearest the right first. */
  private var turned = 0
  private var air = emptyList<Pose>()
  /** Nothing lies on the right yet, so the inside of the cover shows. */
  private var bare = false
  /** The place the outside was last told about. */
  private var told = 0

  /** The cover is about as big as it is on the shelf. */
  val small get() = stage != Stage.Open && stance.size * BOARD < slot().wide * 1.1
  /** It is drawn, so the shelf's own cover has to hide. */
  val out get() = stage != Stage.Shelf && stage != Stage.Waiting
  /** How big a page is on screen while reading, in whole pixels. */
  var pageWide = 1
    private set
  var pageTall = 1
    private set

  fun room(width: Int, height: Int, tall: Double) {
    wide = width.toDouble()
    high = height.toDouble()
    pageWide = min(width / 2, (high / tall).roundToInt())
    // Whole pixels above and below as well, so that a page at rest is drawn one to one.
    pageTall = height - 2 * ((height - pageWide * tall) / 2).roundToInt()
    this.tall = pageTall.toDouble() / pageWide
    leaves.t = here
  }

  // ---------- opening and closing ----------

  /** Takes the book out of its [slot] and opens it at [place]. */
  fun open(slot: Slot, leaves: Int, place: Int) {
    prepare(leaves, place, Pace.LEAVES)
    this.slot = { slot }
    stage = Stage.Opening
    clock = 0.0
    due = pace.hold
    riffle()
    stance = shelf
  }

  /**
   * Lays the book open at [place], without a motion. An open one changes at once. Any other lies there as soon as its pages have come:
   * sooner it would show blank paper.
   */
  fun lay(leaves: Int, place: Int) {
    prepare(leaves, place, 1)
    if (stage != Stage.Open) {
      stage = Stage.Waiting
      return
    }
    lie(place)
    look()
  }

  /** Folds the book, from however it is, into its [slot]. That is asked for again and again, because the shelf may scroll meanwhile. */
  fun close(slot: () -> Slot) {
    if (!out) { // nobody has seen it leave
      putAway()
      news.add(News.Home)
      return
    }
    this.slot = slot
    // Flat paper looks the same from everywhere, so the perspective can go before the cover folds over.
    from = if (stage == Stage.Open && air.isEmpty()) stance.copy(near = 0.0, eyeX = 0.0, eyeY = 0.0, shade = 0.0) else stance
    coverFrom = cover
    stage = Stage.Closing
    clock = 0.0
  }

  /** Back to the shelf at once. */
  fun putAway() {
    stage = Stage.Shelf
  }

  private fun prepare(leaves: Int, place: Int, riffled: Int) {
    finger = null
    total = leaves
    goal = place
    first = place - min(riffled, place)
  }

  private val home get() = stage == Stage.Closing && pace.left(clock) < UNSEEN

  private val shelf get() = onShelf(slot(), wide, high, mirror)

  /** The eye stays over the finger while a page is held. */
  private val reading get() = Stance(
    size = pageWide.toDouble(),
    near = high / pageWide / leaves.eye.h,
    eyeX = -mirror * pageWide * leaves.eye.x,
    eyeY = pageWide * leaves.eye.y,
    dim = DIM,
    alone = 1.0,
  )

  /** The cover and the leaves of the opening, for the moment the clock shows. */
  private fun riffle() {
    val t = clock - due
    cover = pace.cover(t)
    turned = first
    air = buildList {
      for (k in 0 until goal - first) {
        val p = (t - pace.start(k)) / pace.leaf
        if (p >= 1) turned++ else if (p > 0) add(riffled(p))
      }
    }
    bare = turned == first
  }

  private fun advanceOpening(dt: Double, ready: Boolean) {
    val shut = clock <= due
    clock += dt
    if (shut && !ready) due = max(due, clock)
    riffle()
    stance = pace.stance(clock, clock - due, shelf, pageWide.toDouble(), high, tall, mirror)
    if (clock - due >= pace.landed) landed()
  }

  private fun landed() {
    stage = Stage.Open
    cover = PI
    lie(goal)
    finger?.let(::pull) // it may have come down while there was no page to pull yet
    look()
    news.add(News.Opened)
  }

  private fun lie(place: Int) {
    leaves = lying(place)
    told = place
  }

  /** The last leaf lies on the back cover and stays. */
  private fun lying(place: Int) = Leaves(max(0, total - place - 1), place, here)

  private fun advanceClosing(dt: Double) {
    clock += dt
    val left = if (home) 0.0 else pace.left(clock)
    stance = mix(shelf, from, left)
    cover = coverFrom * left
    air = air.map { Pose(min(it.root, cover), min(it.top, cover), min(it.bottom, cover)) }
    if (home) {
      air = emptyList()
      news.add(News.Home)
    }
  }

  // ---------- reading ----------

  /** Leaf space for a screen position. */
  private fun leafX(x: Double) = -mirror * (x - wide / 2) / pageWide
  private fun leafY(y: Double) = (high / 2 - y) / pageWide

  /** Where a tap at [x] sends a page, or null in the middle. */
  private fun side(x: Double): Double? {
    val at = leafX(x)
    return if (at > TURN_ZONE) PI else if (at < -TURN_ZONE) 0.0 else null
  }

  fun down(x: Double, y: Double, time: Double) {
    if (stage != Stage.Opening && stage != Stage.Open) return
    // The newest finger has the page. One that was moving a page lets go at its own speed, one that only came to rest there did nothing.
    letGo(time, (finger?.reach ?: 0.0) <= ROLL * dp)
    val f = Finger(x, y, time)
    finger = f
    if (stage == Stage.Opening) return
    val i = leaves.touched(leafX(x), leafY(y), tall) ?: return
    // Quick taps and flicks at the edge each want a page of their own, not the one just sent off.
    if (leaves.air[i].flight.to == side(x)) return
    leaves.hold(i, leafX(x), leafY(y), tall)
    f.sure = true
    f.keeps = true
  }

  fun move(x: Double, y: Double, time: Double) {
    val f = finger ?: return
    f.path.add(time, x)
    f.reach = max(f.reach, hypot(x - f.x0, y - f.y0))
    if (stage == Stage.Open) pull(f)
  }

  /** Gives the finger the page it means by the way it has gone from where it came down. */
  private fun pull(f: Finger) {
    if (calm) return
    val dx = f.path.last - f.x0
    val way = if (dx * mirror > 0) 1.0 else -1.0
    // A finger often slips or rolls a little the wrong way as it lands. Back past that spot it takes the page of the other stack.
    if (!f.keeps && way != f.way && abs(dx) > slop / 4) {
      f.way = way
      f.sure = false
      leaves.drop()
      leaves.meant(way)?.let { leaves.hold(it, leafX(f.x0), leafY(f.y0), tall) }
    }
    if (leaves.held == null) return
    if (abs(dx) > slop) f.sure = true
    if (abs(dx) > SLIP * slop) f.keeps = true
  }

  fun up(time: Double) = letGo(time, false)

  /** The system took the finger away: the page falls to the nearer side, and nothing counts as a tap. */
  fun cancel(time: Double) = letGo(time, true)

  private fun letGo(time: Double, lost: Boolean) {
    val f = finger ?: return
    finger = null
    if (stage != Stage.Open) return
    leave(f, time, lost)
    // The page is turned now, and not when it has landed. Android may end the app in between.
    val place = leaves.end + leaves.air.count { it.flight.to == PI }
    if (place != told) news.add(News.Place(place))
    told = place
  }

  private fun leave(f: Finger, time: Double, lost: Boolean) {
    // Nobody takes hold of a page and thinks better of it in so short a time. So a brief touch is a tap or a swipe.
    val brief = !lost && time - f.t0 <= BRIEF
    val tap = brief && f.reach <= ROLL * dp
    val dx = (f.path.last - f.x0) * mirror
    val across = abs(dx) > f.reach / 2
    if (calm && !tap) {
      if (!lost && across && abs(dx) > slop) turn(if (dx > 0) 1 else -1)
      return
    }
    if (f.sure && !tap) {
      // A quick stroke down the page means nothing to the page it began to lift. One it caught in the air is let go where it is.
      if (brief && !across && f.way != 0.0) return leaves.drop()
      val speed = if (lost) 0.0 else mirror * f.path.speed(time)
      // A swipe turns its page, however gentle it was, unless the finger was on its way back to where it began.
      val swipe = brief && across && (dx + speed * leaves.t.glide) * f.way > 0
      leaves.letGo(leafX(f.path.last), -speed / pageWide, if (swipe) f.way else 0.0)
      return
    }
    // A page the tap touched carries on as it was, and one that had only just begun to lift lies down again.
    leaves.drop()
    if (tap) when (side(f.x0)) {
      PI -> turn(1)
      0.0 -> turn(-1)
      else -> news.add(News.Middle)
    }
  }

  private fun turn(way: Int) {
    if (!calm) return leaves.turn(way.toDouble(), paper.settle)
    leaves = lying((leaves.end + way).coerceIn(0, leaves.end + leaves.start))
    look()
  }

  private fun advanceReading(dt: Double, now: Double) {
    if (dt > 0) leaves.step(finger?.let { leafX(it.path.at(now - AIM)) } ?: 0.0, dt)
    look()
  }

  private fun look() {
    turned = leaves.end
    air = leaves.air.map { it.pose }
    bare = turned == 0
    stance = reading
  }

  // ---------- time ----------

  /** Moves everything on by [dt] seconds, to [now]. [ready] says whether the pages of the opening are there. True while something moves. */
  fun advance(dt: Double, now: Double, ready: Boolean): Boolean {
    when (stage) {
      Stage.Shelf -> {}
      Stage.Waiting -> if (ready) landed()
      Stage.Opening -> advanceOpening(dt, ready)
      Stage.Open -> advanceReading(dt, now)
      Stage.Closing -> if (!home) advanceClosing(dt)
    }
    return when (stage) {
      Stage.Shelf, Stage.Waiting -> false // the next page that comes wakes the book
      Stage.Opening -> true
      // A page held still is a still picture. The next touch wakes the book.
      Stage.Open -> air.isNotEmpty() && !(leaves.still && finger?.path?.rests(now - AIM) == true)
      Stage.Closing -> !home
    }
  }

  // ---------- what to draw ----------

  /** What the opening shows, in the order it comes into view. It waits for these, so nothing else belongs here. */
  fun urgent(): List<Face> =
    if (stage != Stage.Opening && stage != Stage.Waiting) emptyList() else listOf(Face.Cover, Face.Inside) + (2 * first + 1..min(2 * goal + 1, 2 * total)).map { Face.Page(it) }

  /** The faces that are or soon will be on screen, most urgent first. */
  fun faces(): List<Face> {
    if (stage == Stage.Shelf) return emptyList()
    val out = LinkedHashSet(urgent())
    out.add(Face.Cover)
    fun leaf(n: Int) {
      if (n == 0) out.add(Face.Inside)
      if (n in 1..total) {
        out.add(Face.Page(2 * n - 1))
        out.add(Face.Page(2 * n))
      }
    }
    val near = if (stage == Stage.Waiting) goal else turned
    val last = (if (stage == Stage.Opening || stage == Stage.Waiting) goal else turned + air.size) + 1
    for (n in near..last) leaf(n)
    for (step in 1..3) {
      leaf(last + step)
      leaf(near - step)
    }
    return out.toList()
  }

  fun draw(picture: Picture) {
    picture.clear()
    if (!out) return
    val s = stance
    // The black beside pages that don't fill the screen comes last and goes first.
    picture.dim = (1 - (1 - s.dim) * (1 - s.alone.pow(8))).toFloat()
    picture.shade = s.shade.toFloat()
    camera(picture.camera, s)
    val thick = s.thick.toFloat()
    val board = PLANK.toFloat() * thick
    val stack = PAGES.toFloat() * thick
    val right = if (bare) 0f else stack * turned / total
    val left = stack - right
    val swing = cover.toFloat()
    // Paper lies a hair above what is under it. Two flat pages have nothing under them, and lie where they are drawn one to one.
    val lift = if (thick > 0f) 0.0008f else 0f
    // The spine turns half as far as the cover. So the cover's hinge starts on top of the pages and ends beside them, on the table.
    val hingeX = (board + stack) * sin(swing / 2)
    val hinge = board + stack * cos(swing / 2)
    val boardTall = (tall * BOARD).toFloat()
    val half = tall.toFloat()

    // A soft shadow that shows only below the book.
    picture.shadow[0] = -BOARD.toFloat() + 0.05f
    picture.shadow[1] = max(0f, -cos(swing)) * (hingeX + BOARD.toFloat()) - 0.05f
    picture.shadow[2] = boardTall / 2
    picture.shadow[3] = 0.045f
    picture.shadow[4] = 0.1f * thick
    picture.shadow[5] = 0.22f * thick

    if (thick > 0.001f) {
      picture.addSlab().set(0f, 0f, 0f, 0f, board, BOARD.toFloat(), boardTall, false)
      picture.addSlab().set(0f, 0f, 0f, board, board + left, 1f, half, true)
      picture.addSlab().set(atan2(hinge, -hingeX), 0f, 0f, -board / 4, 0f, hypot(hinge, hingeX), boardTall, false)
      picture.addSlab().set(swing, hingeX, hinge, 0f, board, BOARD.toFloat(), boardTall, false)
      if (right > 0f) picture.addSlab().set(swing, 0f, hinge, -right, 0f, 1f, half, true)
    }

    // From the left to the right, because each sheet shades the ones beside it.
    val open = stiff(cover)
    val unread = turned + air.size
    picture.addSheet().run {
      set(LEFT, 1f, 0f, board + left, half)
      upper = if (unread < total) Face.Page(2 * unread + 1) else Face.Inside
      page = unread < total
    }
    for (i in air.indices.reversed()) picture.addSheet().run {
      val leaf = turned + 1 + i
      set(air[i], 1f, 0f, board + left + (right - left) * (1 - cos(air[i].root).toFloat()) / 2 + 0.0012f, half)
      upper = Face.Page(2 * leaf - 1)
      lower = Face.Page(2 * leaf)
    }
    fun Sheet.on(cover: Float, above: Float, length: Float, tall: Float) =
      set(open, length, cover - sin(swing) * above, hinge - cos(swing) * above, tall)
    picture.addSheet().run {
      if (bare) {
        if (printed) on(hingeX, lift, 1f, half) else on(hingeX, lift, BOARD.toFloat() * 0.99f, boardTall * 0.985f)
        lower = Face.Inside
        page = printed
      } else {
        on(0f, right + lift, 1f, half)
        lower = Face.Page(2 * turned)
      }
    }
    picture.addSheet().run {
      on(hingeX, -board - 0.0016f, BOARD.toFloat(), boardTall)
      upper = Face.Cover
      page = false
    }
  }

  /** From page widths to clip space. */
  private fun camera(m: FloatArray, s: Stance) {
    // Pixels: x to the right, y up, z towards the reader. The book turns about its own middle line.
    val c = cos(s.tilt)
    val n = sin(s.tilt)
    column(m, 0, s, s.size * mirror, 0.0, 0.0, 0.0)
    column(m, 1, s, 0.0, s.size * c, -s.size * n, 0.0)
    column(m, 2, s, 0.0, s.size * n, s.size * c, 0.0)
    column(m, 3, s, s.x, s.y, 0.0, 1.0)
  }

  private fun column(m: FloatArray, i: Int, s: Stance, x: Double, y: Double, z: Double, one: Double) {
    val lean = z / high * s.near
    m[i * 4] = ((x - s.eyeX * lean) * 2 / wide).toFloat()
    m[i * 4 + 1] = ((y - s.eyeY * lean) * 2 / high).toFloat()
    // Everything between one DEEP before and one DEEP behind the screen gets a depth, at any distance of the eye.
    m[i * 4 + 2] = (-z / high / DEEP + one * s.near * DEEP).toFloat()
    m[i * 4 + 3] = (one - lean).toFloat()
  }

  companion object {
    /** Nothing comes nearer than this or goes further, in screen heights. */
    private const val DEEP = 1.3
    /** A tap or a swipe is shorter than this, in seconds. */
    private const val BRIEF = 0.4
    /** A thumb may roll this far and still tap, in dp. Android's own 8 dp are less than two millimetres on a big screen. */
    private const val ROLL = 24.0
    /** Pages follow the finger this long before the frame, because a newer sample may not have come yet. */
    private const val AIM = 0.005
    /** A finger may go this many slops the wrong way before it means it. */
    private const val SLIP = 2
    /** A page let go at this speed, in dp per second, goes on for one page width. */
    private const val FLICK = 900.0
    /** Taps further than this from the spine turn a page. */
    private const val TURN_ZONE = 0.45
    /** The last part of the way home, less than a pixel on any screen. */
    private const val UNSEEN = 1 / 2000.0
  }
}
