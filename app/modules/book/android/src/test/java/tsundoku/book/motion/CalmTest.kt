package tsundoku.book.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/** Reduce motion: every frame shows a book that lies still, on the shelf or open. */
class CalmTest {
  private val picture = Picture()
  private var now = 0.0
  private lateinit var book: Book

  private fun start(place: Int, mirror: Double = 1.0, ready: Boolean = true) {
    book = Book(DP, 10.0)
    book.calm = true
    book.mirror = mirror
    book.room(1600, 1200, 1.5)
    book.open(Slot(160.0, 360.0, 204.0, 306.0), 24, place)
    frame(ready)
  }

  private fun frame(ready: Boolean = true) {
    now += 1 / 60.0
    val waits = book.advance(1 / 60.0, now, ready)
    assertEquals("it asks for more frames only while it waits for pages", !ready, waits)
    book.draw(picture)
    for (i in 0 until picture.sheets) for (a in picture.sheet(i).pose) assertTrue("a sheet stands at $a", a == 0f || a == PI.toFloat())
  }

  private fun swipe(from: Double, to: Double) {
    book.down(from, 600.0, now)
    for (i in 1..6) {
      book.move(from + (to - from) * i / 6, 600.0, now + 0.004)
      frame()
    }
    book.up(now + 0.004)
    frame()
  }

  private fun tap(x: Double) {
    book.down(x, 600.0, now)
    frame()
    book.up(now)
    frame()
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
      swipe(x(1300.0), x(1200.0))
      swipe(x(700.0), x(705.0))
      assertEquals(listOf(News.Place(10), News.Place(9), News.Middle, News.Place(10), News.Place(9), News.Middle), news())
      book.close()
      frame()
      assertEquals(listOf<News>(News.Home), news())
      book.putAway()
      assertTrue(!book.away)
    }
  }

  /** Opened any sooner, the book would show blank paper. */
  @Test fun theShelfStaysUntilThePagesAreThere() {
    start(9, ready = false)
    repeat(20) { frame(ready = false) }
    assertEquals(emptyList<News>(), news())
    assertEquals(0f, picture.dim, 1e-6f)
    assertTrue(book.urgent().containsAll(listOf(Face.Page(18), Face.Page(19))))
    frame()
    assertEquals(listOf<News>(News.Opened), news())
    assertTrue(picture.dim > 0.9f)
  }

  @Test fun theEndsHold() {
    start(0)
    tap(1540.0)
    assertEquals(listOf<News>(News.Opened), news())
    start(24)
    news()
    tap(60.0)
    assertEquals(emptyList<News>(), news())
  }

  @Test fun theBookIsHomeOnItsSlot() {
    start(9)
    book.close()
    frame()
    val m = picture.camera
    // The hinge of a closed right-to-left book is the right edge of its slot.
    assertEquals(364.0, (m[12] / m[15] + 1) * 1600 / 2.0, 0.01)
    assertEquals(513.0, (1 - m[13] / m[15]) * 1200 / 2.0, 0.01)
    assertEquals(0f, picture.dim, 1e-6f)
  }
}
