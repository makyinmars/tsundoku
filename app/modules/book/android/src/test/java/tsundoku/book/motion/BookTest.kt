package tsundoku.book.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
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
private class Desk(leaves: Int = 24, place: Int = 9, mirror: Double = 1.0, open: Boolean = true) {
  val book = Book(DP, SLOP).also {
    it.mirror = mirror
    it.room(WIDE, HIGH, 1.5)
    it.open(SLOT, leaves, place)
  }
  val picture = Picture()
  val news = ArrayList<News>()
  var now = 100.0

  init {
    if (open) {
      run(3.0)
      assertTrue(News.Opened in news)
      news.clear()
    }
  }

  fun frame() {
    now += FRAME
    book.advance(FRAME, now, true)
    book.draw(picture)
    while (book.news.isNotEmpty()) news.add(book.news.removeFirst())
    check()
  }

  fun run(seconds: Double) = repeat((seconds / FRAME).toInt()) { frame() }

  /** What must hold in every frame: real numbers, no paper under the page. */
  private fun check() {
    for (i in 0 until picture.sheets) for (corner in 1..2) {
      val s = picture.sheet(i)
      val arc = Arc(s.pose[0].toDouble(), s.pose[corner].toDouble())
      for (p in 0..32) {
        val at = point(arc, p / 32.0)
        if (!at.x.isFinite() || !at.z.isFinite()) fail("sheet $i is not a number at $now")
        if (s.lie[2] + s.lie[0] * at.z <= -0.02) fail("sheet $i dips to ${at.z} at $now")
      }
    }
    for (c in picture.camera) if (!c.isFinite()) fail("the camera is not a number at $now")
  }

  /** The last place that was told, and the one that can be seen: the page on the left says which one it is. */
  val place get() = (news.lastOrNull { it is News.Place } as News.Place?)?.leaf
  val open get() = (picture.sheet(0).upper as Face.Page).index / 2

  fun tap(x: Double, y: Double = 600.0) {
    book.down(x, y, now)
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

  /** The finger does anything at all. Nothing may break, and the book must come to rest on a page that exists. */
  @Test fun wildFingers() {
    (1..1000).toList().parallelStream().forEach { seed ->
      val random = Random(seed)
      val leaves = random.nextInt(0, 12)
      val start = random.nextInt(0, maxOf(1, leaves))
      val desk = Desk(leaves, start, if (random.nextBoolean()) 1.0 else -1.0)
      desk.book.paper = Paper(lag = random.nextDouble(0.02, 0.09), rest = random.nextDouble(0.0, 0.6), twist = random.nextDouble(0.0, 0.39))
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
      var now = 0.0
      repeat(step) {
        now += FRAME
        book.advance(FRAME, now, true)
      }
      book.news.clear()
      book.close { SLOT }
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
      assertEquals(what, listOf(28, 29), desk.picture.run { listOf(sheet(1).lower, sheet(0).upper).map { (it as Face.Page).index } })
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
    assertTrue(!book.out && !book.advance(FRAME, 2.0, true))
  }

  /** The point that was grabbed stays under the finger, wherever it was grabbed and however the page is pulled. */
  @Test fun thePageStaysUnderTheFinger() {
    for (start in listOf(0.35, 0.6, 0.93)) for (y in listOf(-0.7, 0.0, 0.5)) {
      val leaves = Leaves(5, 5, Paper())
      leaves.hold(leaves.meant(1.0)!!, start, y, 1.5)
      var x = start
      var worst = 0.0
      while (x > -start) {
        x -= 0.02
        leaves.step(x, FRAME)
        val held = leaves.held!!
        val at = point(cut(leaves.air[0].pose, held.grip.row), held.grip.s)
        worst = maxOf(worst, abs(seen(at.x, at.z, leaves.eye.x, leaves.eye.h) - x))
      }
      assertTrue("grabbed at $start, $y: off by up to $worst page widths", worst < 0.015)
    }
  }

  /** In every frame of the riffle the leaves lie in order, and none comes through another. */
  @Test fun theRiffleKeepsItsOrder() {
    val pace = Pace()
    for (step in 0..600) {
      val poses = (0 until Pace.LEAVES).map { (step / 1000.0 - pace.start(it)) / pace.leaf }.filter { it > 0 && it < 1 }.map(::riffled)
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
      val picture = Picture()
      var before = 0f
      var now = 0.0
      repeat(200) { frame ->
        now += FRAME
        book.advance(FRAME, now, frame !in lost..lost + 20)
        book.draw(picture)
        val cover = picture.sheet(picture.sheets - 1).pose[0]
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
    val late = Desk(place = 9, open = false)
    while (late.book.news.isEmpty() && News.Opened !in late.news) late.frame()
    val whole = ((late.now - 100) / FRAME).toInt()
    val soon = Desk(place = 9, open = false)
    soon.run((whole - 3) * FRAME)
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

  /** The same for flicks, where the speed decides. */
  @Test fun aLateFrameDoesNotDecideAFlick() {
    for (mirror in listOf(1.0, -1.0)) for (rate in RATES) for (frames in listOf(4, 8, 12, 18)) {
      var turned = 0
      for (way in 24..700 step 6) {
        val places = listOf(false, true).map { late ->
          val desk = Desk(place = 9, mirror = mirror)
          val end = desk.swipe(rate, frames * FRAME, late) { t -> SPINE + mirror * (-600 + way * t / (frames * FRAME)) }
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
    val leaves = Leaves(5, 5, Paper())
    repeat(2) {
      leaves.turn(1.0, 0.36)
      repeat(6) { leaves.step(0.0, FRAME) }
    }
    var x = -0.1
    leaves.hold(0, x, 0.0, 1.5)
    while (x < 0.9) {
      x += 0.05
      leaves.step(x, FRAME)
    }
    leaves.letGo(x, 0.0)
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

  /** The cover waits for these pictures. One that nobody gets to see would only keep it shut. */
  @Test fun theOpeningWaitsForWhatItShows() {
    for (leaves in listOf(0, 1, 2, 5, 7, 24, 40)) for (place in 0..leaves) {
      val desk = Desk(leaves, place, open = false)
      val waits = desk.book.urgent().toSet()
      val shown = HashSet<Face>()
      while (News.Opened !in desk.news) {
        desk.frame()
        for (i in 0 until desk.picture.sheets) desk.picture.sheet(i).run { shown.addAll(listOfNotNull(upper, lower)) }
      }
      assertEquals("$leaves leaves, opened at $place", shown, waits)
    }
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
