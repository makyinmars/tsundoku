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
private class Desk(leaves: Int = 24, place: Int = 9, mirror: Double = 1.0) {
  val book = Book().also {
    it.mirror = mirror
    it.room(WIDE, HIGH, 1.5)
    it.open(Slot(100.0, 100.0, 200.0, 300.0), leaves, place)
  }
  val picture = Picture()
  val news = ArrayList<News>()
  var now = 100.0
  private val x = FloatArray(POINTS)
  private val z = FloatArray(POINTS)

  init {
    run(3.0)
    assertTrue(News.Opened in news)
    news.clear()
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
      s.curve(s.pose[corner], x, z)
      for (p in 0 until POINTS) {
        assertTrue("sheet $i is not a number at $now", x[p].isFinite() && z[p].isFinite() && s.light[p * 4 + corner].isFinite())
        assertTrue("sheet $i dips to ${z[p]} at $now", z[p] > -0.02f)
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
}
