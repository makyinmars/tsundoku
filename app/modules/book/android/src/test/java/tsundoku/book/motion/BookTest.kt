package tsundoku.book.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

private const val FRAME = 1.0 / 60
private const val WIDE = 2424
private const val HIGH = 1080
private const val SPINE = 1212.0
private const val PAGE = 720.0

/** A book on a Pixel 9 in landscape, driven by a clock of its own. */
private class Desk(leaves: Int = 24, place: Int = 9, mirror: Double = 1.0, open: Boolean = true) {
  val book = Book().also {
    it.mirror = mirror
    it.room(WIDE, HIGH, 1.5)
    it.open(Slot(100.0, 100.0, 200.0, 300.0), leaves, place)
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
        assertTrue("sheet $i is not a number at $now", at.x.isFinite() && at.z.isFinite())
        assertTrue("sheet $i dips to ${at.z} at $now", s.lie[2] + s.lie[0] * at.z > -0.02)
      }
    }
    for (c in picture.camera) assertTrue("the camera is not a number at $now", c.isFinite())
  }

  val place get() = (news.lastOrNull { it is News.Place } as News.Place?)?.leaf

  fun tap(x: Double, y: Double = 600.0) {
    book.down(x, y, now)
    run(0.05)
    book.up(now)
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
    for (goal in listOf(700.0 to null, 1800.0 to 10)) {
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
    (1..300).toList().parallelStream().forEach { seed ->
      val random = Random(seed)
      val leaves = random.nextInt(1, 12)
      val desk = Desk(leaves, random.nextInt(0, leaves + 1), if (random.nextBoolean()) 1.0 else -1.0)
      desk.book.paper = Paper(lag = random.nextDouble(0.02, 0.09), rest = random.nextDouble(0.0, 0.6), twist = random.nextDouble(0.0, 0.39))
      var down = false
      var x = 0.0
      repeat(150) {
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
      val place = desk.place ?: return@forEach
      assertTrue("seed $seed ends at $place of $leaves", place in 0..leaves)
    }
  }

  @Test fun closingWorksFromAnywhere() {
    for (step in 0..120) {
      val book = Book()
      book.room(WIDE, HIGH, 1.5)
      book.open(Slot(100.0, 100.0, 200.0, 300.0), 24, 9)
      var now = 0.0
      repeat(step) {
        now += FRAME
        book.advance(FRAME, now, true)
      }
      book.news.clear()
      book.close()
      repeat(40) {
        now += FRAME
        book.advance(FRAME, now, true)
      }
      assertEquals("closed after $step frames", listOf<News>(News.Home), book.news.toList())
      book.putAway()
      assertTrue(!book.away)
    }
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

  /** The place is told before the book is home, also when a page was still flying. */
  @Test fun aPageInTheAirCountsWhenTheBookCloses() {
    for ((x, place) in listOf(540.0 to 10, 1880.0 to 8)) for (pause in listOf(0.0, 0.1, 0.3)) {
      val desk = Desk(place = 9)
      desk.tap(x)
      desk.run(pause)
      desk.book.close()
      desk.run(1.0)
      assertEquals("closed $pause s after a tap at $x", listOf(News.Place(place), News.Home), desk.news)
    }
  }

  /** A finger that lands often slides a little the wrong way before it sets off. */
  @Test fun aFingerThatSlipsFirstStillTurnsThePage() {
    for (mirror in listOf(1.0, -1.0)) for ((from, to) in listOf(560.0 to 1760.0, 1860.0 to 660.0)) for (slip in listOf(4.0, 6.0, 12.0, 19.0)) {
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
      val book = Book()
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
      val book = Book()
      book.room(WIDE, HIGH, 1.5)
      book.open(Slot(100.0, 100.0, 200.0, 300.0), 24, 9)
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
}
