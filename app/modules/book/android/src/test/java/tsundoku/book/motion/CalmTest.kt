package tsundoku.book.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/** Reduce motion: every frame shows a book that lies still, and none is ever followed by another. */
class CalmTest {
  private var picture: Picture? = null
  private var now = 0.0
  private lateinit var book: Book

  private fun start(place: Int, mirror: Double = 1.0, ready: Boolean = true) {
    book = Book(DP, 10.0)
    book.calm = true
    book.mirror = mirror
    book.room(1600, 1200, 1.5)
    book.lay(24, place)
    frame(ready)
  }

  private fun frame(ready: Boolean = true) {
    now += 1 / 60.0
    assertFalse("it asks for another frame", book.advance(1 / 60.0, now, ready))
    picture = book.picture()
    for (sheet in picture?.sheets.orEmpty()) for (a in sheet.pose) assertTrue("a sheet stands at $a", a == 0f || a == PI.toFloat())
  }

  private fun swipe(from: Double, to: Double, lost: Boolean = false, down: Double = 0.0) {
    book.down(from, 600.0, now)
    for (i in 1..6) {
      book.move(from + (to - from) * i / 6, 600.0 + down * i / 6, now + 0.004)
      frame()
    }
    if (lost) book.cancel(now + 0.004) else book.up(now + 0.004)
    frame()
  }

  private fun tap(x: Double) {
    book.down(x, 600.0, now)
    frame()
    book.up(now)
    val asked = book.faces()
    frame()
    assertEquals("the pages are asked for before the only frame that shows them", book.faces(), asked)
  }

  private fun news() = generateSequence { book.news.removeFirstOrNull() }.toList()

  @Test fun everythingChangesAtOnce() {
    for (mirror in listOf(1.0, -1.0)) {
      fun x(at: Double) = 800 + (at - 800) * mirror
      start(9, mirror)
      assertEquals(listOf<News>(News.Opened), news())
      tap(x(60.0))
      tap(x(1540.0))
      tap(800.0)
      swipe(x(300.0), x(500.0))
      swipe(x(300.0), x(500.0), lost = true)
      swipe(x(300.0), x(340.0), down = 240.0)
      swipe(x(1300.0), x(1200.0))
      swipe(x(700.0), x(705.0))
      assertEquals(listOf(News.Place(10), News.Place(9), News.Middle, News.Place(10), News.Place(9), News.Middle), news())
      book.putAway()
      frame()
      assertNull(picture)
      assertEquals(emptyList<News>(), news())
    }
  }

  /** Any sooner, the book would show blank paper. */
  @Test fun theShelfStaysUntilThePagesAreThere() {
    start(9, ready = false)
    repeat(20) { frame(ready = false) }
    assertEquals(emptyList<News>(), news())
    assertFalse(book.out)
    assertNull(picture)
    assertEquals(listOf(Face.Cover, Face.Inside, Face.Page(17), Face.Page(18), Face.Page(19)), book.urgent())
    val asks = book.faces().toSet()
    frame()
    assertEquals("for what it waits and for the pages around the reader", setOf<Face>(Face.Inside) + book.faces(), asks)
    assertEquals(listOf<News>(News.Opened), news())
    assertTrue(book.out)
    assertTrue(picture!!.dim > 0.9f)
  }

  @Test fun theEndsHold() {
    start(0)
    tap(1540.0)
    assertEquals(listOf<News>(News.Opened), news())
    start(23)
    news()
    tap(60.0)
    assertEquals(emptyList<News>(), news())
  }
}
