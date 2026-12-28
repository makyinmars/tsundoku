package tsundoku.book.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private const val FRAME = 1.0 / 60
private const val WIDE = 2424
private const val HIGH = 1080
private const val SPINE = 1212.0
private const val PAGE = 720.0
const val DP = 2.625
const val SLOP = 20.0
private val SLOT = Slot(100.0, 100.0, 200.0, 300.0)
/** How often a screen may look for the finger, times a second. */
private val RATES = listOf(60, 120, 240)

/** A book on a Pixel 9 in landscape, driven by a clock of its own. */
private class Desk(private val leaves: Int = 24, place: Int = 9, mirror: Double = 1.0, tall: Double = 1.5, open: Boolean = true) {
  val slot = if (mirror > 0) SLOT else SLOT.copy(x = WIDE - SLOT.x - SLOT.wide)
  val book = Book(DP, SLOP).also {
    it.mirror = mirror
    it.room(WIDE, HIGH, tall)
    it.open(slot, leaves, place)
  }
  /** The last one that showed the book. */
  lateinit var picture: Picture
  val news = ArrayList<News>()
  var now = 100.0

  init {
    if (open) {
      run(3.0)
      assertTrue(News.Opened in news)
      news.clear()
    }
  }

  /** Says whether the book asks for another one. */
  fun frame(ready: Boolean = true): Boolean {
    now += FRAME
    val more = book.advance(FRAME, now, ready)
    while (book.news.isNotEmpty()) news.add(book.news.removeFirst())
    book.picture()?.let {
      picture = it
      check()
    }
    return more
  }

  fun run(seconds: Double) = repeat((seconds / FRAME).toInt()) { frame() }

  /** What must hold in every frame: real numbers, no paper under the page or through another, and sheets that belong together. */
  private fun check() {
    val sheets = picture.sheets
    for ((i, s) in sheets.withIndex()) for (corner in 1..2) {
      val arc = Arc(s.pose[0].toDouble(), s.pose[corner].toDouble())
      for (p in 0..32) {
        val at = point(arc, p / 32.0)
        if (!at.x.isFinite() || !at.z.isFinite()) fail("sheet $i is not a number at $now")
        if (s.lie[2] + s.lie[0] * at.z <= -0.02) fail("sheet $i dips to ${at.z} at $now")
      }
    }
    for (c in picture.camera) if (!c.isFinite()) fail("the camera is not a number at $now")
    // Between two sheets lies a spread, and each side is shaded by the sheet it faces. The drawing relies on that.
    val asked = book.faces()
    var leaf = if (sheets[0].upper == Face.Inside) leaves else (sheets[0].upper as Face.Page).index / 2
    for ((i, sheet) in sheets.withIndex()) {
      val right = when (i) {
        0 -> sheet.lower == null && sheet.page == sheet.upper is Face.Page
        sheets.size - 1 -> sheet.upper == Face.Cover && sheet.lower == null && !sheet.page
        sheets.size - 2 -> sheet.upper == null && (sheet.lower == Face.Page(2 * leaf) && sheet.page || sheet.lower == Face.Inside && !sheet.page)
        else -> sheet.upper == Face.Page(2 * leaf - 1) && sheet.lower == Face.Page(2 * leaf--) && sheet.page
      }
      if (!right) fail("sheet $i of ${sheets.size} shows ${sheet.upper} and ${sheet.lower} at $now")
      // Behind the last leaf it says Inside for bare board.
      for (face in listOfNotNull(sheet.upper, sheet.lower)) if (face !in asked && (i > 0 || face != Face.Inside)) fail("nobody asked for the $face that shows at $now")
      if (i > 0 && gap(pose(sheet), pose(sheets[i - 1])) < -1e-5) fail("sheet $i goes through the one before it at $now")
    }
    val flat = sheets[0].lie[2] == 0f
    if (picture.slabs.size > 5 || flat && (picture.slabs.isNotEmpty() || picture.shadow[5] > 0)) fail("${picture.slabs.size} boards and stacks at $now, and a shadow of ${picture.shadow[5]}")
  }

  private fun pose(sheet: Sheet) = sheet.pose.map { it.toDouble() }.let { (root, top, bottom) -> Pose(root, top, bottom) }

  /** The spine's ends and the free corners of every sheet on the screen. */
  fun corners() = picture.sheets.flatMap { listOf(seen(it, 0.0, 0.0), seen(it, 0.0, 1.0), seen(it, 1.0, 0.0), seen(it, 1.0, 1.0)) }

  /** Where a spot of a sheet is on the screen, and how deep: [s] of the way from the spine to the free edge, and [row] of the way down. */
  fun seen(sheet: Sheet, s: Double, row: Double): List<Double> {
    val (length, x, z, half) = sheet.lie
    val at = point(cut(pose(sheet), row), s)
    val spot = doubleArrayOf(x - length * at.x, half * (1 - 2 * row), z + length * at.z, 1.0)
    fun line(i: Int) = (0..3).sumOf { picture.camera[it * 4 + i] * spot[it] }
    return listOf((line(0) / line(3) + 1) * WIDE / 2, (1 - line(1) / line(3)) * HIGH / 2, line(2) / line(3))
  }

  /** The last place that was told, and the one that can be seen: the page on the left says which one it is. */
  val place get() = (news.lastOrNull { it is News.Place } as News.Place?)?.leaf
  val open get() = (picture.sheets[0].upper as Face.Page).index / 2

  fun tap(x: Double) {
    book.down(x, 600.0, now)
    run(0.05)
    book.up(now)
  }

  /**
   * A finger on a screen that looks for it [rate] times a second: whole pixels at whole milliseconds. [at] says where it is
   * after so many seconds. The frame that falls on the last sample can come too late to be drawn. Says when that was.
   */
  fun swipe(rate: Int, seconds: Double, late: Boolean = false, at: (Double) -> Double): Double {
    val start = now
    for (i in 0..(seconds * rate).roundToInt()) {
      val t = i.toDouble() / rate
      val stamp = start + (t * 1000).roundToInt() / 1000.0
      val x = at(t).roundToInt().toDouble()
      if (i == 0) book.down(x, 600.0, stamp) else book.move(x, 600.0, stamp)
      while (now + FRAME < start + t + 1e-6 && !(late && now + FRAME > start + seconds - 1e-6)) frame()
    }
    return start + seconds
  }

  fun drag(from: Double, to: Double, seconds: Double) {
    book.down(from, 600.0, now)
    val steps = (seconds * 120).toInt()
    for (i in 1..steps) {
      now += 1.0 / 240
      book.move(from + (to - from) * i / steps, 600.0, now)
      if (i % 2 == 0) {
        now -= FRAME - 1.0 / 120 // frame() adds a whole frame
        frame()
      }
    }
  }

  /** The finger that is down goes on to these places, one in each frame. */
  fun pull(vararg places: Double) = places.forEach {
    book.move(it, 600.0, now + 0.004)
    frame()
  }
}

class BookTest {
  @Test fun everyQuickTapTurnsAPage() {
    for (pause in listOf(0.0, 0.03, 0.06, 0.12, 0.3)) for ((x, sign) in listOf(540.0 to 1, 1880.0 to -1)) {
      val desk = Desk(place = 12)
      repeat(6) {
        desk.tap(x)
        desk.run(pause)
      }
      desk.run(1.5)
      assertEquals("taps at $x, $pause s apart", 12 + 6 * sign, desk.place)
    }
  }

  @Test fun quickFlicksEachTurnAPage() {
    for (pause in listOf(0.02, 0.05, 0.1)) for ((from, to, sign) in listOf(Triple(600.0, 1100.0, 1), Triple(1820.0, 1300.0, -1))) {
      val desk = Desk(place = 12)
      repeat(5) {
        desk.drag(from, to, 0.09)
        desk.book.up(desk.now)
        desk.run(pause)
      }
      desk.run(1.5)
      assertEquals("flicks from $from, $pause s apart", 12 + 5 * sign, desk.place)
    }
  }

  @Test fun aPagePulledBackStaysWhereItWas() {
    val desk = Desk(place = 9)
    desk.drag(560.0, 1700.0, 0.8)
    for (x in 1700 downTo 700 step 20) {
      desk.book.move(x.toDouble(), 600.0, desk.now + 0.001)
      desk.frame()
    }
    desk.run(0.2)
    desk.book.up(desk.now)
    desk.run(1.0)
    assertEquals(null, desk.place)
  }

  @Test fun aLeafCaughtInTheAirCanGoEitherWay() {
    for (goal in listOf(700.0 to 9, 1800.0 to 10)) {
      val desk = Desk(place = 9)
      desk.drag(600.0, 1000.0, 0.09)
      desk.book.up(desk.now)
      desk.run(0.10)
      desk.drag(1300.0, goal.first, 0.4)
      desk.run(0.1)
      desk.book.up(desk.now)
      desk.run(1.0)
      assertEquals("let go at ${goal.first}", goal.second, desk.place)
    }
  }

  @Test fun theEndsOfTheBookHold() {
    val start = Desk(place = 0)
    start.tap(1880.0)
    start.drag(1800.0, 700.0, 0.2)
    start.book.up(start.now)
    start.run(1.0)
    assertEquals(null, start.place)
    val end = Desk(leaves = 24, place = 24)
    end.tap(540.0)
    end.drag(600.0, 1700.0, 0.2)
    end.book.up(end.now)
    end.run(1.0)
    assertEquals(null, end.place)
  }

  @Test fun aTapInTheMiddleAsksForTheMenus() {
    val desk = Desk()
    desk.tap(1300.0)
    desk.frame()
    assertEquals(listOf<News>(News.Middle), desk.news)
    desk.news.clear()
    desk.book.down(1300.0, 600.0, desk.now)
    desk.run(0.05)
    desk.book.cancel(desk.now)
    desk.frame()
    assertEquals(emptyList<News>(), desk.news)
  }

  @Test fun aBookThatReadsFromLeftToRightIsTheMirrorImage() {
    val desk = Desk(place = 9, mirror = -1.0)
    desk.tap(1880.0)
    desk.run(1.0)
    assertEquals(10, desk.place)
    desk.drag(600.0, 1100.0, 0.09)
    desk.book.up(desk.now)
    desk.run(1.0)
    assertEquals(9, desk.place)
  }

  @Test fun edgeTapsCanBeTurnedOffOrSwapped() {
    val off = Desk(place = 9)
    off.book.edgeTaps = false
    off.tap(540.0)
    off.tap(1880.0)
    off.run(0.5)
    assertEquals(9, off.book.place)
    assertEquals(emptyList<News>(), off.news)
    // Middle tap still toggles menus, and dragging still turns pages.
    off.tap(1300.0)
    off.frame()
    assertEquals(listOf<News>(News.Middle), off.news)
    off.drag(600.0, 1400.0, 0.15)
    off.book.up(off.now)
    off.run(1.0)
    assertEquals(10, off.book.place)

    val swapped = Desk(place = 9)
    swapped.book.swapTaps = true
    swapped.tap(1880.0) // right edge turns forward in RTL when swapped
    swapped.run(1.0)
    assertEquals(10, swapped.book.place)
    swapped.tap(540.0) // left edge turns back in RTL when swapped
    swapped.run(1.0)
    assertEquals(9, swapped.book.place)
  }

  @Test fun putAwayClearsUnreadNews() {
    val book = Book(2.0, 16.0)
    book.room(1000, 600, 1.5)
    book.lay(10, 3)
    book.close { Slot(0.0, 0.0, 100.0, 150.0) }
    assertEquals(listOf<News>(News.Home), book.news.toList())
    book.putAway()
    assertEquals(emptyList<News>(), book.news.toList())
  }

  /** The finger does anything at all. Nothing may break, and the book must come to rest on a page that exists. */
  @Test fun wildFingers() {
    (1..1000).toList().parallelStream().forEach { seed ->
      val random = Random(seed)
      val leaves = random.nextInt(0, 12)
      val start = random.nextInt(0, maxOf(1, leaves))
      val desk = Desk(leaves, start, if (random.nextBoolean()) 1.0 else -1.0)
      var down = false
      var x = 0.0
      repeat(random.nextInt(5, 150)) {
        when (random.nextInt(if (down) 8 else 4)) {
          0, 1 -> desk.run(random.nextDouble() * 0.1)
          2, 3 -> {
            if (down) desk.book.up(desk.now)
            x = SPINE + (random.nextDouble() * 2.6 - 1.3) * PAGE
            desk.book.down(x, 600.0, desk.now)
            down = true
          }
          4 -> {
            if (random.nextInt(8) == 0) desk.book.cancel(desk.now) else desk.book.up(desk.now)
            down = false
          }
          else -> repeat(random.nextInt(1, 6)) {
            x += (random.nextDouble() - 0.5) * 300
            desk.book.move(x, 600.0, desk.now + 0.004)
            desk.frame()
          }
        }
      }
      if (down) desk.book.up(desk.now)
      desk.run(2.0)
      assertTrue("seed $seed never came to rest", !desk.book.advance(FRAME, desk.now, true))
      if (leaves > 0) assertEquals("seed $seed says another place than it shows, of $leaves", desk.open, desk.place ?: start)
    }
  }

  @Test fun closingWorksFromAnywhere() {
    for (step in 0..120) {
      val book = Book(DP, SLOP)
      book.room(WIDE, HIGH, 1.5)
      book.open(SLOT, 24, 9)
      val asked = book.faces()
      var now = 0.0
      repeat(step) {
        now += FRAME
        book.advance(FRAME, now, true)
      }
      book.news.clear()
      book.close { SLOT }
      assertEquals("closed after $step frames, it asks for more", emptyList<Face>(), book.faces() - asked)
      repeat(40) {
        now += FRAME
        book.advance(FRAME, now, true)
      }
      assertEquals("closed after $step frames", listOf<News>(News.Home), book.news.toList())
      book.putAway()
      assertTrue(!book.out)
    }
  }

  /** The shelf can change while a book is open, and scroll while it goes home. The book lands where its slot is by then. */
  @Test fun theBookLandsOnItsSlot() {
    for (scrolled in listOf(0.0, 20.0)) { // pixels a frame
      val desk = Desk(place = 9)
      var y = 360.0
      desk.book.close { Slot(1800.0, y, 204.0, 306.0) }
      repeat(60) {
        if (desk.news.isNotEmpty()) return@repeat
        y -= scrolled
        desk.frame()
      }
      assertEquals(listOf<News>(News.Home), desk.news)
      val m = desk.picture.camera
      // The hinge of a closed right-to-left book is the right edge of its slot.
      assertEquals(2004.0, (m[12] / m[15] + 1) * WIDE / 2.0, 0.01)
      assertEquals(y + 153, (1 - m[13] / m[15]) * HIGH / 2.0, 0.01)
      assertEquals(0f, desk.picture.dim, 1e-6f)
    }
  }

  /** The window can change in any frame, also in the one that brings the book home. It has to say so once all the same. */
  @Test fun aNarrowerWindowDoesNotKeepTheBookAway() {
    val stuck = (0..60).filter { step ->
      val desk = Desk(place = 9)
      desk.book.close { SLOT }
      repeat(step) { desk.frame() }
      desk.book.room(WIDE / 2, HIGH, 1.5)
      desk.run(2.0)
      desk.news != listOf<News>(News.Home)
    }
    assertEquals("never home if the window changes after these frames", emptyList<Int>(), stuck)
  }

  /** Whatever the book was doing, it lies still at once. One that nobody has seen yet waits for its pages, and one that is put away is gone. */
  @Test fun layingItDownWorksFromAnywhere() {
    for (step in 0..150 step 3) for (closing in listOf(null, 0, 5, 40)) {
      val desk = Desk(place = 9, open = false)
      desk.run(step * FRAME)
      if (closing != null) {
        desk.book.close { SLOT }
        desk.run(closing * FRAME)
      }
      desk.news.clear()
      desk.book.down(540.0, 600.0, desk.now)
      desk.book.lay(24, 14)
      desk.book.move(900.0, 600.0, desk.now + 0.01) // the finger that is still down has nothing to pull any more
      desk.book.up(desk.now + 0.02)
      val what = "after $step frames, closing for $closing"
      assertTrue("$what it still moves", !desk.book.advance(FRAME, desk.now + FRAME, true))
      assertTrue(what, desk.book.out)
      desk.frame()
      assertEquals(what, listOf(28, 29), desk.picture.run { listOf(sheets[1].lower, sheets[0].upper).map { (it as Face.Page).index } })
      assertEquals("$what its cover is not open", PI.toFloat(), desk.picture.sheets[2].pose[0], 1e-6f)
      assertTrue(what, News.Home !in desk.news && desk.news.none { it is News.Place })
      desk.tap(540.0)
      desk.run(1.0)
      assertEquals(what, 15, desk.place)
    }
  }

  /** A book that waits for its pages can be closed too. Nobody saw it leave, so it is home at once. */
  @Test fun closingABookThatNobodyHasSeen() {
    val book = Book(DP, SLOP)
    book.room(WIDE, HIGH, 1.5)
    book.lay(24, 9)
    assertTrue(!book.advance(FRAME, 1.0, false))
    book.close { SLOT }
    assertEquals(listOf<News>(News.Home), book.news.toList())
    assertTrue(!book.out && !book.advance(FRAME, 2.0, true) && !book.out)
  }

  /** The point that was grabbed stays under the finger, wherever it was grabbed and however the page is pulled. */
  @Test fun thePageStaysUnderTheFinger() {
    for (start in listOf(0.35, 0.6, 0.93)) for (y in listOf(-0.7, 0.0, 0.5)) {
      val leaves = Leaves(5, 5)
      leaves.hold(leaves.meant(1.0)!!, start, y, 1.5)
      var x = start
      var worst = 0.0
      while (x > -start) {
        x -= 0.02
        leaves.step(x, FRAME)
        val held = leaves.held!!
        val at = point(cut(leaves.air[0].pose, held.grip.row), held.grip.s)
        worst = maxOf(worst, abs(seen(at.x, at.z, leaves.eye.x) - x))
      }
      assertTrue("grabbed at $start, $y: off by up to $worst page widths", worst < 0.015)
    }
  }

  /** In every frame of the riffle the leaves lie in order, and none comes through another. */
  @Test fun theRiffleKeepsItsOrder() {
    for (step in 0..600) {
      val poses = (0 until Pace.LEAVES).map { (step / 1000.0 - Pace.start(it)) / Pace.LEAF }.filter { it > 0 && it < 1 }.map(::riffled)
      for ((ahead, behind) in poses.zipWithNext()) assertTrue("they cross by ${-gap(ahead, behind)} after $step ms", gap(ahead, behind) > -1e-9)
    }
  }

  /** Quick flicks with two thumbs overlap. The first page must fly on, not jump to the second thumb. */
  @Test fun aSecondThumbLeavesTheFirstPageFlying() {
    val desk = Desk(place = 9)
    desk.drag(600.0, 1100.0, 0.09)
    desk.book.down(600.0, 600.0, desk.now)
    desk.run(0.05)
    desk.drag(600.0, 1100.0, 0.09)
    desk.book.up(desk.now)
    desk.run(1.5)
    assertEquals(11, desk.place)
  }

  /** A thumb that holds the tablet at its edge is not a tap, however soon another finger comes. */
  @Test fun aRestingThumbTurnsNothing() {
    for (thumb in listOf(540.0, 1212.0, 1880.0)) for (pause in listOf(0.05, 0.2, 0.39)) {
      val desk = Desk(place = 9)
      desk.book.down(thumb, 600.0, desk.now)
      desk.run(pause)
      desk.tap(1212.0)
      desk.run(1.0)
      assertEquals("a thumb at $thumb and a tap after $pause s", listOf<News>(News.Middle), desk.news)
    }
  }

  /** Not when it lands: Android may end the app in between. */
  @Test fun aPageCountsAsSoonAsTheFingerLetsGo() {
    for ((x, place) in listOf(540.0 to 10, 1880.0 to 8)) for (pause in listOf(0.0, 0.1, 0.3)) {
      val desk = Desk(place = 9)
      desk.tap(x)
      assertEquals(listOf<News>(News.Place(place)), desk.book.news.toList())
      desk.run(pause)
      desk.book.close { SLOT }
      desk.run(1.0)
      assertEquals("closed $pause s after a tap at $x", listOf(News.Place(place), News.Home), desk.news)
    }
    val flick = Desk(place = 9)
    flick.drag(600.0, 1100.0, 0.09)
    assertEquals(emptyList<News>(), flick.news)
    flick.book.up(flick.now)
    assertEquals(listOf<News>(News.Place(10)), flick.book.news.toList())
  }

  /** Two pages fly, and a finger takes one of them back. The front one takes the one behind it along. */
  @Test fun aPageThatIsTakenBackCountsNoMore() {
    val places = (700..1700 step 50).map { x ->
      val desk = Desk(place = 9)
      desk.tap(540.0)
      desk.run(0.1)
      desk.tap(540.0)
      desk.run(0.1)
      assertEquals(listOf<News>(News.Place(10), News.Place(11)), desk.news)
      desk.drag(x.toDouble(), x - 1300.0, 0.3)
      desk.book.up(desk.now)
      desk.run(1.0)
      assertEquals("caught at $x", desk.open, desk.place)
      desk.place
    }
    assertEquals(setOf(9, 10), places.toSet())
  }

  /** A finger that lands often slides a little the wrong way before it sets off. */
  @Test fun aFingerThatSlipsFirstStillTurnsThePage() {
    for (mirror in listOf(1.0, -1.0)) for ((from, to) in listOf(560.0 to 1760.0, 1860.0 to 660.0)) for (slip in listOf(4.0, 6.0, 12.0, 19.0, 21.0, 30.0, 39.0)) {
      val desk = Desk(place = 9, mirror = mirror)
      val sign = if (to > from) 1 else -1
      desk.book.down(from, 600.0, desk.now)
      for (i in 1..3) {
        desk.book.move(from - sign * slip * i / 3, 600.0, desk.now + 0.004)
        desk.frame()
      }
      for (i in 1..24) {
        desk.book.move(from + (to - from) * i / 24, 600.0, desk.now + 0.004)
        desk.frame()
      }
      desk.book.up(desk.now + 0.008)
      desk.run(1.0)
      assertEquals("$from to $to after a slip of $slip, mirror $mirror", 9 + sign * mirror.toInt(), desk.place)
    }
  }

  /** Who pulls a page out and flicks it back wants it back, and not the page of the other stack as well. */
  @Test fun aPageFlickedBackTurnsNoOther() {
    for (mirror in listOf(1.0, -1.0)) for (sign in listOf(1, -1)) for (rate in RATES) for (out in listOf(45, 90, 300, 900)) for (past in listOf(4, 15, 30, 80, 150)) {
      val desk = Desk(place = 9, mirror = mirror)
      val end = desk.swipe(rate, 0.42) { t ->
        val x = if (t < 0.3) out * t / 0.3 else out - (out + past) * (t - 0.3) / 0.12
        SPINE + sign * mirror * (x - 500)
      }
      desk.book.up(end + 0.004)
      desk.run(1.0)
      assertEquals("$out out, $past past the start, $rate Hz, way $sign, mirror $mirror", null, desk.place)
    }
  }

  /** The finger decides, not the frame that happened to be drawn last. */
  @Test fun aLateFrameDoesNotChangeWhereThePageFalls() {
    var turned = 0
    for (end in 1100..1320 step 4) {
      val places = listOf(true, false).map { drawn ->
        val desk = Desk(place = 9)
        desk.drag(600.0, 1190.0, 0.5)
        desk.run(0.3)
        desk.book.move(end.toDouble(), 600.0, desk.now + 0.001)
        if (drawn) desk.frame()
        desk.book.up(desk.now + 0.016)
        desk.run(1.0)
        desk.place
      }
      assertEquals("let go at $end, with a frame before and without", places[0], places[1])
      if (places[0] != null) turned++
    }
    assertTrue("the page fell to both sides: $turned", turned in 10..45)
  }

  /** Two open pages are as big as the screen lets them be, to the pixel. */
  @Test fun pagesFillTheScreen() {
    for ((width, height) in listOf(2424 to 1080, 1600 to 1200, 2388 to 1668, 1601 to 1200)) for (tall in listOf(1.29, 1.4, 1.5, 1.5385, 1.5711, 1.65)) {
      val book = Book(DP, SLOP)
      book.room(width, height, tall)
      val what = "${book.pageWide} x ${book.pageTall} for $tall on $width x $height"
      assertTrue(what, book.pageTall == height || book.pageWide == width / 2)
      assertTrue(what, book.pageTall <= height && 2 * book.pageWide <= width)
      assertEquals(what, tall, book.pageTall.toDouble() / book.pageWide, 0.0025)
    }
  }

  /** The pages can go missing again, for example when the app comes back from behind another one. */
  @Test fun anOpenCoverNeverShutsAgain() {
    for (lost in 0..100) {
      val book = Book(DP, SLOP)
      book.room(WIDE, HIGH, 1.5)
      book.open(SLOT, 24, 9)
      var before = 0f
      var now = 0.0
      repeat(200) { frame ->
        now += FRAME
        book.advance(FRAME, now, frame !in lost..lost + 20)
        val cover = book.picture()!!.sheets.last().pose[0]
        assertTrue("pages gone at frame $lost: the cover goes back from $before to $cover at $frame", cover >= before)
        before = cover
      }
      assertEquals("pages gone at frame $lost", News.Opened, book.news.firstOrNull())
    }
  }

  /** An impatient finger comes down while the book still opens, and pulls a page as soon as there is one. */
  @Test fun aDragMayBeginBeforeTheBookIsOpen() {
    for (early in listOf(10, 40, 70, 95)) {
      val desk = Desk(place = 9, open = false)
      desk.run(early * FRAME)
      desk.book.down(560.0, 600.0, desk.now)
      var x = 560.0
      while (News.Opened !in desk.news) {
        x += 2
        desk.book.move(x, 600.0, desk.now + 0.004)
        desk.frame()
      }
      val start = x
      while (x < start + 900) {
        x += 40
        desk.book.move(x, 600.0, desk.now + 0.004)
        desk.frame()
      }
      desk.book.up(desk.now + 0.008)
      desk.run(1.0)
      assertEquals("a finger from frame $early on", 10, desk.place)
      assertTrue(News.Middle !in desk.news)
    }
  }

  /** A tap during the opening means nothing, and one that ends just after it counts. */
  @Test fun aTapWhileTheBookOpens() {
    val desk = Desk(place = 9, open = false)
    desk.run(0.5)
    desk.tap(540.0)
    desk.tap(1212.0)
    desk.run(3.0)
    assertEquals(listOf<News>(News.Opened), desk.news)
    val soon = Desk(place = 9, open = false)
    soon.run((landing() - 3 + 0.5) * FRAME)
    soon.book.down(540.0, 600.0, soon.now)
    soon.run(0.1)
    soon.book.up(soon.now)
    soon.run(1.0)
    assertEquals(10, soon.place)
  }

  /** The finger goes fast, all but stops and lifts. It never went back, so the page may not either. */
  @Test fun aSuddenStopDoesNotThrowThePageBack() {
    for (mirror in listOf(1.0, -1.0)) for (rate in RATES) for (stop in listOf(150, 300, 450)) for (fast in listOf(9, 12, 18)) for (slow in 1..6) {
      val desk = Desk(place = 9, mirror = mirror)
      val end = desk.swipe(rate, (fast + slow) * FRAME) { t ->
        val frames = t / FRAME
        SPINE + mirror * if (frames < fast) -540 + (540 + stop) * frames / fast else stop + 2 * (frames - fast)
      }
      desk.book.up(end + 0.005)
      desk.run(1.0)
      assertEquals("stops at $stop after $fast fast and $slow slow frames, $rate Hz, mirror $mirror", 10, desk.place)
    }
  }

  /** A thumb seldom stays where it landed. On a big screen Android's own limit for a tap is less than two millimetres. */
  @Test fun aThumbMayRollWhileItTaps() {
    val places = mapOf(560.0 to 10, 1880.0 to 8, 1212.0 to null)
    for (mirror in listOf(1.0, -1.0)) for (rate in RATES) for (ms in listOf(40, 130, 390)) for ((x, place) in places) for (by in listOf(8, 40, 62)) for (way in 0..7) {
      val desk = Desk(place = 9, mirror = mirror)
      val start = desk.now
      val steps = ms * rate / 1000
      desk.book.down(SPINE + mirror * (x - SPINE), 600.0, start)
      for (i in 1..steps) {
        val far = by.toDouble() * i / steps
        desk.book.move(SPINE + mirror * (x - SPINE) + far * cos(way * PI / 4), 600 + far * sin(way * PI / 4), start + i.toDouble() / rate)
        if (desk.now + FRAME < start + (i + 1.0) / rate) desk.frame()
      }
      desk.book.up(start + ms / 1000.0)
      desk.run(1.0)
      val what = "a tap at $x that rolls $by pixels in $ms ms, way $way, $rate Hz, mirror $mirror"
      assertEquals(what, place, desk.place)
      assertEquals(what, place == null, News.Middle in desk.news)
    }
  }

  /** However gently somebody swipes, the page turns the way the finger went. As it lifts, a finger often rolls back a little. */
  @Test fun aBriefSwipeTurnsThePage() {
    for (mirror in listOf(1.0, -1.0)) for (rate in RATES) for (from in listOf(300, 660)) for (sign in listOf(1, -1)) for (by in listOf(66, 110, 200, 400)) for (ms in listOf(50, 100, 250, 350)) for ((soft, roll) in listOf(false to 0, true to 0, true to 4)) {
      val desk = Desk(place = 9, mirror = mirror)
      val end = desk.swipe(rate, ms / 1000.0) { t ->
        val p = minOf(1.0, t / (ms / 1000.0))
        SPINE + sign * mirror * (by * (if (soft) p * p * (3 - 2 * p) else p) - from)
      }
      desk.book.move(SPINE + sign * mirror * (by - roll - from), 600.0, maxOf(end, desk.now) + 0.008)
      desk.book.up(maxOf(end, desk.now) + 0.012)
      desk.run(1.0)
      assertEquals("$by pixels from $from in $ms ms, soft $soft, back $roll, way $sign, $rate Hz, mirror $mirror", 9 + sign, desk.place)
    }
  }

  /** A thumb that comes to rest on the glass rolls a little, too. If the other hand is already there, it was no tap. */
  @Test fun aThumbThatSettlesTurnsNothing() {
    for (by in listOf(8, 22, 40, 62)) {
      val desk = Desk(place = 9)
      desk.book.down(560.0, 600.0, desk.now)
      desk.pull(560.0 + by / 2, 560.0 + by)
      desk.tap(1212.0)
      desk.run(1.0)
      assertEquals("a thumb that rolls $by pixels before the other hand comes", listOf<News>(News.Middle), desk.news)
    }
  }

  /** Not every brief touch wants a page: one that went down the page, or that was on its way back. And a slow one may look and let go. */
  @Test fun onlyASwipeTurnsThePage() {
    fun after(what: String, finger: Desk.() -> Unit) {
      val desk = Desk(place = 9)
      desk.finger()
      desk.run(1.0)
      assertEquals(what, emptyList<News>(), desk.news)
    }
    after("down the page, with some drift") {
      book.down(600.0, 200.0, now)
      for (i in 1..9) {
        book.move(600.0 + 12 * i, 200.0 + 60 * i, now + 0.004)
        frame()
      }
      book.up(now)
    }
    after("quickly down the page, with a slip to the side at the end") {
      book.down(600.0, 400.0, now)
      book.move(600.0, 520.0, now + 0.017)
      book.move(640.0, 640.0, now + 0.034)
      book.up(now + 0.038)
    }
    after("out and back") {
      val end = swipe(120, 0.35) { t -> 600 + 300 * sin(PI * 0.8 * t / 0.35) }
      book.up(end + 0.004)
    }
    after("a slow look under the page") {
      drag(600.0, 760.0, 0.5)
      run(0.1)
      book.up(now)
    }
  }

  /** A path that only goes one way has a speed that points that way, and none that the finger never had. */
  @Test fun theSpeedIsOneTheFingerHad() {
    repeat(3000) { seed ->
      val random = Random(seed)
      val rate = RATES[seed % 3]
      val track = Track()
      var x = 0.0
      var fastest = 0.0
      var last = 0.0
      var pace = 0.0
      for (i in 0..random.nextInt(2, 40)) {
        if (random.nextInt(6) == 0) pace = random.nextDouble() * 6000
        val time = (i * 1000.0 / rate).roundToInt() / 1000.0
        val before = x.roundToInt()
        x += pace / rate
        track.add(time, x.roundToInt().toDouble())
        if (i > 0) fastest = maxOf(fastest, (x.roundToInt() - before) / (time - last))
        last = time
      }
      val speed = track.speed(last + 0.004)
      assertTrue("seed $seed at $rate Hz: $speed, never faster than $fastest", speed >= 0 && speed <= fastest + 1e-6)
    }
  }

  /** The finger lay still, then flicked. Only how it left counts. */
  @Test fun aRestBeforeTheFlickDoesNotSlowIt() {
    val track = Track()
    for ((ms, x) in listOf(0 to 0, 17 to 0, 33 to 160, 50 to 240, 67 to 280, 83 to 320, 100 to 360)) track.add(ms / 1000.0, x.toDouble())
    val speed = track.speed(0.104)
    assertTrue("$speed, but it always did 40 pixels in 17 ms at the end", speed > 2350)
  }

  /** The same for a finger that has held its page for a while and then flicks it. There the speed decides. */
  @Test fun aLateFrameDoesNotDecideAFlick() {
    for (mirror in listOf(1.0, -1.0)) for (rate in RATES) for (frames in listOf(4, 8, 12, 18)) {
      var turned = 0
      for (way in 24..700 step 6) {
        val places = listOf(false, true).map { late ->
          val desk = Desk(place = 9, mirror = mirror)
          val end = desk.swipe(rate, 0.4 + frames * FRAME, late) { t -> SPINE + mirror * (-600 + way * maxOf(0.0, t - 0.4) / (frames * FRAME)) }
          desk.book.up(end + 0.004)
          desk.run(1.0)
          desk.place
        }
        assertEquals("$way pixels in $frames frames, $rate Hz, mirror $mirror", places[0], places[1])
        if (places[0] != null) turned++
      }
      assertTrue("$frames frames, $rate Hz: $turned of 113 turned", turned in 15..108)
    }
  }

  /** The book comes to lie open under a finger that is already on its way. The whole swipe counts, wherever it was by then. */
  @Test fun aSwipeAcrossTheLandingTurnsAPage() {
    val whole = landing()
    for (mirror in listOf(1.0, -1.0)) for (rate in RATES) for (sign in listOf(1, -1)) for (early in 1..17) {
      val desk = Desk(place = 9, mirror = mirror, open = false)
      desk.run((whole - early + 0.5) * FRAME)
      val end = desk.swipe(rate, 0.3) { t -> SPINE + sign * mirror * (-600 + 4000 * t) }
      desk.run(4 * FRAME)
      desk.book.up(end + 4 * FRAME)
      desk.run(1.0)
      assertEquals("from $early frames before the landing, $rate Hz, way $sign, mirror $mirror", 9 + sign, desk.place)
    }
  }

  /** The same, but every move of the finger came before the landing, and only its lifting after. */
  @Test fun aSwipeDoneBeforeTheLandingTurnsAPage() {
    val whole = landing()
    for (mirror in listOf(1.0, -1.0)) {
      val desk = Desk(place = 9, mirror = mirror, open = false)
      desk.run((whole - 2 + 0.5) * FRAME)
      desk.book.down(SPINE - mirror * 600, 600.0, desk.now)
      for (way in listOf(140, 260)) {
        desk.book.move(SPINE + mirror * (way - 600), 600.0, desk.now + 0.01)
        assertTrue("it lies open too early for this test", News.Opened !in desk.news)
        desk.frame()
      }
      assertTrue("it doesn't lie open yet", News.Opened in desk.news)
      desk.book.up(desk.now + 0.001)
      desk.run(1.0)
      assertEquals("mirror $mirror", 10, desk.place)
    }
  }

  /** A finger that goes up or down turns nothing, though no finger goes quite straight. */
  @Test fun aFingerThatGoesDownThePageTurnsNothing() {
    val whole = landing()
    for (mirror in listOf(1.0, -1.0)) for (drift in listOf(-SLOP, -8.0, 6.0, 8.0, SLOP)) for (early in listOf(null, 1, 2, 3, 4)) {
      val desk = Desk(place = 9, mirror = mirror, open = early == null)
      if (early != null) desk.run((whole - early + 0.5) * FRAME)
      desk.book.down(600.0, 400.0, desk.now)
      for (i in 1..3) {
        desk.book.move(600.0, 400.0 + 70 * i, desk.now + 0.004)
        desk.frame()
      }
      desk.book.move(600 + drift, 615.0, desk.now + 0.006)
      desk.frame()
      desk.book.up(desk.now + 0.001)
      desk.run(1.0)
      assertEquals("$drift to the side, begun $early frames before the landing, mirror $mirror", null, desk.place)
      assertTrue(News.Middle !in desk.news)
    }
  }

  /** A page held still is a still picture, and costs nothing until the finger goes on. */
  @Test fun aFingerThatRestsNeedsNoFrames() {
    for (rate in RATES) for (to in listOf(606.0, 640.0, 900.0, 1212.0, 1700.0)) {
      val desk = Desk(place = 9)
      desk.swipe(rate, 0.2) { t -> 600 + (to - 600) * t / 0.2 }
      desk.run(1.0)
      assertTrue("still drawing a page held at $to", !desk.book.advance(FRAME, desk.now + FRAME, true))
      desk.now += 5
      desk.book.move(1500.0, 600.0, desk.now)
      desk.now += FRAME
      assertTrue("the page held at $to does not follow", desk.book.advance(1.0 / 60, desk.now, true))
      desk.run(0.3)
      desk.book.up(desk.now)
      desk.run(1.0)
      assertEquals("held at $to, then pulled over", 10, desk.place)
    }
  }

  /** Two pages in the air, and the finger takes back the one in front. The one behind it can't pass through it, so it goes back too. */
  @Test fun thePageInFrontTakesTheOneBehindItBack() {
    val leaves = Leaves(5, 5)
    repeat(2) {
      leaves.turn(1.0)
      repeat(6) { leaves.step(0.0, FRAME) }
    }
    var x = -0.1
    leaves.hold(0, x, 0.0, 1.5)
    while (x < 0.9) {
      x += 0.05
      leaves.step(x, FRAME)
    }
    leaves.letGo(x, 0.0, 0.3)
    repeat(60) { leaves.step(0.0, FRAME) }
    assertEquals(listOf(5, 0, 5), listOf(leaves.start, leaves.air.size, leaves.end))
  }

  /** A flick is a movement of the hand. The one that turns a page on a phone turns it on a tablet too, though that page is twice as wide. */
  @Test fun aFlickNeedsTheSameHandOnEveryScreen() {
    class Screen(val name: String, val wide: Int, val high: Int, val dp: Double)
    val screens = listOf(Screen("Pixel 9", 2424, 1080, 2.625), Screen("DC1", 1600, 1200, 1.0), Screen("DC1", 1600, 1200, 1.33), Screen("DC1", 1600, 1200, 1.5), Screen("iPad", 2388, 1668, 2.0))
    for (screen in screens) for ((seconds, goes) in listOf(0.15 to true, 0.25 to true, 0.8 to false)) {
      val book = Book(screen.dp, SLOP)
      book.room(screen.wide, screen.high, 1.5)
      book.open(SLOT, 24, 9)
      book.advance(3.0, 3.0, true)
      book.news.clear()
      // 95 dp is about 15 mm. The finger is fastest as it leaves.
      val from = screen.wide / 2 - 0.8 * book.pageWide
      val steps = (seconds * 120).roundToInt()
      book.down(from, 500.0, 3.0)
      for (i in 1..steps) {
        val now = 3 + i / 120.0
        book.move(from + 95 * screen.dp * i * i / steps / steps, 500.0, now)
        if (i % 2 == 0) book.advance(FRAME, now, true)
      }
      book.up(3 + seconds + 0.004)
      for (i in 1..60) book.advance(FRAME, 3 + seconds + i * FRAME, true)
      assertEquals("${screen.name} at ${screen.dp}, 15 mm in $seconds s", if (goes) listOf(News.Place(10)) else emptyList<News>(), book.news.toList())
    }
  }

  /** The cover waits for these pictures. One that nobody gets to see would only keep it shut, or the tablet busy while the book moves. */
  @Test fun theOpeningWaitsForWhatItShows() {
    for (leaves in listOf(0, 1, 2, 5, 7, 24, 40)) for (place in 0..leaves) {
      val desk = Desk(leaves, place, open = false)
      val waits = desk.book.urgent().toSet()
      val asks = desk.book.faces().toSet()
      val shown = HashSet<Face>()
      while (News.Opened !in desk.news) {
        desk.frame()
        for (sheet in desk.picture.sheets) shown.addAll(listOfNotNull(sheet.upper, sheet.lower))
      }
      assertEquals("$leaves leaves, opened at $place", shown, waits)
      assertEquals("$leaves leaves, opened at $place, for the opening and for what follows", waits + desk.book.faces(), asks)
    }
  }

  /** Through the eye and the camera too, a page stays where the finger took hold of it, at any height of the screen. */
  @Test fun thePageOnTheScreenStaysUnderTheFinger() {
    for (mirror in listOf(1.0, -1.0)) for (y in listOf(150.0, 540.0, 960.0)) for (from in listOf(250.0, 600.0)) {
      val desk = Desk(place = 9, mirror = mirror)
      desk.book.down(SPINE - mirror * from, y, desk.now)
      for (way in 40..2 * from.toInt() - 40 step 80) {
        val x = SPINE + mirror * (way - from)
        desk.book.move(x, y, desk.now)
        desk.run(0.2)
        val page = desk.picture.sheets[1]
        val (atX, atY, depth) = desk.seen(page, from / PAGE, y / HIGH)
        assertEquals("taken at $from, $y, mirror $mirror", x, atX, 1.0)
        assertEquals("taken at $from, $y, mirror $mirror", y, atY, 1.0)
        assertTrue("a page in the air is drawn behind the ones that lie", depth < desk.seen(page, 0.0, 0.5)[2])
      }
    }
  }

  /** The finger sends its places when it likes. A page goes with the finger, and not from sample to sample. */
  @Test fun thePageGoesAsEvenlyAsTheFinger() {
    val desk = Desk(place = 9)
    val start = desk.now
    fun x(time: Double) = 612 + 1000 * (time - start)
    desk.book.down(612.0, 540.0, start)
    var samples = 0
    for (i in 1..60) {
      while (++samples * 0.0087 < i * FRAME) (start + samples * 0.0087).let { desk.book.move(x(it), 540.0, it) }
      samples--
      desk.frame()
      if (i > 12) assertEquals("frame $i", x(desk.now), desk.seen(desk.picture.sheets[1], 600 / PAGE, 0.5)[0], 6.0)
    }
  }

  /** A book that reads the other way is the mirror image in every frame, from the shelf and back, with a finger on it or not. */
  @Test fun theOtherDirectionLooksTheSameInAMirror() {
    val desks = listOf(1.0, -1.0).map { it to Desk(place = 9, mirror = it, open = false) }
    fun both(frames: Int = 1, change: (Double, Desk) -> Unit = { _, _ -> }) = repeat(frames) {
      val (one, other) = desks.map { (mirror, desk) ->
        change(mirror, desk)
        desk.frame()
        desk.corners()
      }
      for ((a, b) in one.zip(other)) {
        assertEquals("from side to side at ${desks[0].second.now}", a[0], WIDE - b[0], 0.01)
        assertEquals("up and down at ${desks[0].second.now}", a[1], b[1], 0.01)
      }
    }
    both(120)
    both { mirror, desk -> desk.book.down(SPINE - mirror * 500, 300.0, desk.now) }
    for (way in 0..700 step 25) both { mirror, desk -> desk.book.move(SPINE + mirror * (way - 500), 300.0, desk.now) }
    both { _, desk -> desk.book.up(desk.now) }
    both(4)
    both { _, desk -> desk.book.close { desk.slot } }
    both(60)
  }

  /** The book sets out, lands and turns back from exactly where it is. So in a ten thousandth of a second next to nothing changes. */
  @Test fun theBookNeverJumps() {
    /** Where each sheet is in screen heights, how high it lies and how dark it gets as it stands up. And how dark the shelf is. */
    fun Desk.look(): Map<Any, List<Double>> {
      picture = book.picture()!!
      return picture.sheets.associate { sheet ->
        val spots = listOf(0.0, 1.0).flatMap { s -> listOf(0.0, 1.0).flatMap { row -> seen(sheet, s, row).take(2).map { it / HIGH } } }
        (sheet.upper to sheet.lower) to spots + listOf(sheet.lie[2], picture.shade * sin(sheet.pose[0])).map { it.toDouble() }
      } + ("shelf" to listOf(picture.dim.toDouble()))
    }
    fun Desk.jump(change: Book.() -> Unit = {}): Double {
      val before = look()
      now += 1e-4
      book.change()
      book.advance(1e-4, now, true)
      // A leaf that sets out or comes down is not in both, and the others make room for it. The cover and the shelf always are.
      return look().maxOf { (what, after) -> before[what]?.zip(after)?.maxOf { (a, b) -> abs(a - b) } ?: 0.0 }
    }
    val desk = Desk(place = 9, open = false)
    while (desk.now < 101.35) desk.jump().let { assertTrue("it jumps by $it ${desk.now - 100} s after the tap", it < 0.005) }
    assertTrue(News.Opened in desk.book.news)
    for (frames in 0..90 step 2) for (pull in listOf(false, true)) {
      val other = Desk(place = 9, open = false)
      other.run(frames * FRAME)
      if (pull) other.drag(600.0, 1000.0, 0.2)
      other.jump { close { SLOT } }.let { assertTrue("it jumps by $it when it is closed after $frames frames", it < 0.001) }
    }
    // Nor does a page that a finger catches, however far it has come.
    for (frames in 0..40) for (tapped in listOf(400.0, 2000.0)) for (x in listOf(700.0, 1100.0, 1300.0, 1700.0)) {
      val other = Desk(place = 9)
      other.tap(tapped)
      other.run(frames * FRAME)
      other.jump { down(x, 300.0, other.now) }.let { assertTrue("it jumps by $it when it is caught at $x, $frames frames after a tap at $tapped", it < 0.001) }
    }
  }

  /** One Book serves all books, so nothing of the last one may be left in it. */
  @Test fun theNextBookStartsAfresh() {
    val used = Desk(place = 20)
    used.book.close { SLOT }
    used.run(1.0)
    used.book.putAway()
    used.book.open(SLOT, 24, 9)
    val fresh = Desk(place = 9, open = false)
    for (frame in 0..90) {
      val (one, other) = listOf(fresh, used).map { listOf(it.book.small, it.book.faces()) + if (frame > 0) it.corners() + it.picture.dim else emptyList() }
      assertEquals("frame $frame", one, other)
      fresh.frame()
      used.frame()
    }
  }

  /** After a frame that asks for no other, none is drawn before the next touch or page comes. So nothing may be on its way by then. */
  @Test fun itAsksForEveryFrameItNeeds() {
    fun Desk.rest(what: String) {
      var frames = 0
      while (frame()) assertTrue("$what: it never comes to rest", frames++ < 300)
      val rests = corners()
      run(0.5)
      assertEquals("$what: it had not come to rest", rests.size, corners().size)
      for ((a, b) in rests.zip(corners())) for (i in 0..1) assertEquals("$what: it had not come to rest", b[i], a[i], 0.5)
    }
    val desk = Desk(place = 9, open = false)
    repeat(60) { assertTrue("it is in the air and waits for its pages", desk.frame(ready = false)) }
    desk.rest("opened")
    assertEquals(listOf<News>(News.Opened), desk.news)
    desk.tap(540.0)
    desk.rest("tapped")
    desk.tap(540.0)
    desk.book.down(560.0, 600.0, desk.now)
    desk.book.move(600.0, 600.0, desk.now) // it pulls the next page a little and rests, and the first one still flies
    desk.rest("pulled")
    desk.book.cancel(desk.now)
    desk.rest("let go")
    desk.tap(540.0)
    desk.run(0.1)
    desk.book.down(1200.0, 100.0, desk.now)
    desk.rest("caught in the air, far from where the eye was")
    desk.book.up(desk.now)
    desk.book.close { SLOT }
    desk.rest("closed")
    assertEquals(News.Home, desk.news.last())
  }

  /** The cover stays shut until the pages behind it are there, and opens no sooner than it always does. */
  @Test fun theCoverWaitsForThePages() {
    for (there in listOf(0.0, 0.3, 0.49, 0.7, 2.0)) {
      val desk = Desk(place = 9, open = false)
      do desk.frame(ready = desk.now >= 100 + there) while (desk.picture.sheets.last().pose[0] == 0f)
      assertEquals("the pages come after $there s", maxOf(there, Pace.HOLD), desk.now - 100, 0.05)
    }
  }

  /** In the hand the whole book is on the screen, however tall it is, and the shelf behind it is dark. */
  @Test fun theHeldBookIsSeenWhole() {
    for (tall in listOf(1.0, 1.5, 3.0)) {
      val desk = Desk(tall = tall, open = false)
      desk.run(0.5)
      for ((x, y) in desk.corners()) assertTrue("a corner of a book $tall as tall as wide is at $x, $y", x > 0 && x < WIDE && y > 0 && y < HIGH)
      assertEquals(DIM.toFloat(), desk.picture.dim, 1e-3f)
    }
  }

  /** The cover wears the shelf's own picture for as long as it is about as big as there. */
  @Test fun itIsSmallNearItsSlot() {
    val desk = Desk(place = 9, open = false)
    val small = listOf(desk.book.small) + listOf(0.4, 2.0).map { desk.run(it); desk.book.small }
    desk.book.close { SLOT }
    desk.run(1.0)
    assertEquals("as it sets out, in the hand, open and home", listOf(true, false, false, true), small + desk.book.small)
  }

  /**
   * First what lies open, then what comes next, then what lies behind, three leaves each way. The cover stays, because the book can be
   * closed at any moment. All this is known as soon as something changes: the frame after that may be the last.
   */
  @Test fun thePagesAroundTheReaderAreLoaded() {
    fun Desk.numbers() = book.faces().map { if (it is Face.Page) it.index else it }
    val desk = Desk(place = 9)
    assertEquals(listOf(Face.Cover, 17, 18, 19, 20, 21, 22, 15, 16, 23, 24, 13, 14, 25, 26, 11, 12), desk.numbers())
    desk.book.lay(24, 1)
    assertEquals(listOf(Face.Cover, 1, 2, 3, 4, 5, 6, Face.Inside, 7, 8, 9, 10), desk.numbers())
  }

  /** While the book has any thickness, its boards and stacks go along with the sheets on them, and the right stack grows as the book is read. */
  @Test fun theBoardsGoWithTheirSheets() {
    val read = listOf(2, 22).map { place ->
      val desk = Desk(place = place, open = false)
      desk.run(1.04) // the camera comes round, and the first leaf has landed
      val (_, unread, _, front, read) = desk.picture.slabs
      val cover = desk.picture.sheets.last()
      assertEquals(listOf(cover.pose[0], cover.pose[0]), listOf(front.angle, read.angle))
      assertEquals("the page on the left lies on its stack", desk.picture.sheets[0].lie[2], unread.to, 1e-6f)
      assertTrue("the shadow reaches under the open cover", desk.picture.shadow[1] > 0.5)
      val thick = desk.picture.shadow[4] / 0.1f
      assertEquals("the two stacks are one book", PAGES.toFloat() * thick, unread.to - unread.from + read.to - read.from, 1e-5f)
      -read.from / thick
    }
    assertTrue("the stack on the right is ${read[0]} thick at the start and ${read[1]} at the end", read[0] > 0 && read[1] > 5 * read[0])
  }

  /** What a finger wants when it does something that is easily taken for something else. */
  @Test fun aFingerIsTakenAtItsWord() {
    fun after(what: String, vararg news: News, place: Int = 9, finger: Desk.() -> Unit) {
      val desk = Desk(place = place)
      desk.finger()
      desk.run(1.5)
      assertEquals(what, news.toList(), desk.news)
    }
    after("a flick right after a tap turns a page of its own", News.Place(10), News.Place(11)) {
      tap(540.0)
      drag(540.0, 1040.0, 0.09)
      book.up(now)
    }
    after("a page caught and held still falls to the nearer side", News.Place(10), News.Place(9)) {
      tap(540.0)
      book.down(1000.0, 600.0, now)
      run(0.5)
      book.up(now)
    }
    after("a tap in the middle lets the page there fly on", News.Place(10), News.Middle) {
      tap(540.0)
      tap(1100.0)
    }
    after("a finger that only rests means nothing") {
      for (x in listOf(540.0, 1212.0, 1880.0)) {
        book.down(x, 600.0, now)
        run(0.5)
        book.up(now)
      }
    }
    after("a flick that the system takes away turns nothing") {
      drag(600.0, 1100.0, 0.09)
      book.cancel(now)
    }
    after("a page pulled out a little and flicked back turns no other") {
      book.down(700.0, 600.0, now)
      run(0.4)
      pull(705.0, 710.0, 715.0, 720.0, 725.0, 730.0, 710.0, 688.0)
      book.up(now)
    }
    after("a finger that starts where there is no page gets the one behind it", News.Place(1), place = 0) {
      drag(900.0, 830.0, 0.1)
      pull(950.0, 1100.0, 1250.0, 1400.0)
      book.up(now)
    }
  }

  /** Where two pages lie over each other, the finger gets the one that it sees. */
  @Test fun theFingerCatchesTheUpperPage() {
    val leaves = Leaves(5, 5)
    for (steps in listOf(4, 6)) {
      leaves.turn(1.0)
      repeat(steps) { leaves.step(0.0, FRAME) }
    }
    // The first page stands and hides the next one near the spine. Further out only the next one is there.
    assertEquals(listOf(0, 1), listOf(0.3, 0.9).map { leaves.touched(it, 0.0, 1.5) })
  }

  /** The page in the hand keeps to the finger. It takes the one ahead along, which goes on by itself, and holds up the one behind. */
  @Test fun thePageInTheHandLeads() {
    fun Leaves.follow(x: Double) {
      step(x, FRAME)
      val held = held!!
      val at = point(cut(air[held.i].pose, held.grip.row), held.grip.s)
      assertEquals("the page left the finger", x, seen(at.x, at.z, eye.x), 0.05)
    }
    val two = Leaves(5, 5)
    two.turn(1.0)
    repeat(3) { two.step(0.0, FRAME) }
    two.hold(two.meant(1.0)!!, 0.9, 0.0, 1.5)
    for (i in 0..14) two.follow(0.9 - 0.1 * i)
    for (i in 0..11) two.follow(-0.5 + 0.1 * i)
    // On its own it would need two frames more.
    assertEquals("the page ahead has landed, the one in the hand came back alone", listOf(6, 1), listOf(two.end, two.air.size))
    val three = Leaves(5, 5)
    repeat(3) {
      three.turn(1.0)
      repeat(4) { three.step(0.0, FRAME) }
    }
    three.hold(1, 0.35, 0.0, 1.5)
    repeat(60) { three.follow(0.35) }
    assertEquals("the first has landed, the last leans on the one in the hand", listOf(6, 2), listOf(three.end, three.air.size))
  }

  /** Between its samples a finger is on its way, past the newest it runs on for a moment, and at rest it is where it stopped. */
  @Test fun aFingerIsWhereItsSamplesSay() {
    val track = Track()
    for (ms in 0..80 step 8) track.add(ms / 1000.0, 2.0 * ms)
    for (ms in 1..84) assertEquals("after $ms ms", 2.0 * ms, track.at(ms / 1000.0), 1e-6)
    assertEquals("it runs on for half a sample at most", 168.0, track.at(0.095), 1e-6)
    assertTrue(!track.rests(0.095))
    assertEquals("it rests", 160.0, track.at(0.101), 1e-6)
    assertTrue(track.rests(0.101))
    track.add(0.2, 200.0)
    assertEquals("it has just set off again, and nobody knows how fast", 200.0, track.at(0.203), 1e-6)
    track.add(0.2, 210.0)
    assertEquals("the later one of two in the same millisecond", 210.0, track.at(0.2), 1e-6)
  }

  /** After how many frames a book lies open. */
  private fun landing(): Int {
    val desk = Desk(place = 9, open = false)
    var frames = 0
    while (News.Opened !in desk.news) {
      desk.frame()
      frames++
    }
    return frames
  }
}
