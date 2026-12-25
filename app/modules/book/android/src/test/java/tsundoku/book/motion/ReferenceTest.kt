package tsundoku.book.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

private const val WIDE = 1022
private const val HIGH = 720
/** The first book on the shelf in the video, and the shape of its cover. */
private val SLOT = Slot(16.4, 171.3, 138.9, 206.6)
private val TALL = SLOT.tall / SLOT.wide
/** The video holds the closed book for 0.887 s, so what comes after the lift is this much sooner here. */
private const val SOONER = 0.887 - Pace.HOLD

/** Draws the book in a window as big as the one in the reference video, and compares where things are. */
class ReferenceTest {
  private class Row(val kind: String, val time: Double, val at: List<Double>)

  private val rows = checkNotNull(javaClass.getResourceAsStream("/reference.tsv")).reader().readLines()
    .filter { !it.startsWith("#") }.map { it.split("\t") }
    .map { row -> Row(row[0], row[1].toDouble().let { if (it > Pace.HOLD) it - SOONER else it }, row.drop(2).map(String::toDouble)) }

  private val book = Book(DP, SLOP).also {
    it.room(WIDE, HIGH, TALL)
    it.open(SLOT, 24, 9)
  }
  private val picture = Picture()

  private fun drawn(dt: Double): Picture {
    book.advance(dt, 0.0, true)
    book.draw(picture)
    return picture
  }

  private fun Picture.sheet(face: (Sheet) -> Boolean) = (0 until sheets).map { sheet(it) }.firstOrNull(face)

  /** A corner of a sheet on the screen, y down. [free] is the free edge and [top] the upper end. */
  private fun Picture.corner(s: Sheet, free: Boolean, top: Boolean): Pair<Double, Double> {
    val edge = s.pose[if (top) 1 else 2]
    val turn = (s.pose[0] - edge) / 2
    val r = if (free) s.lie[0] * sinc(turn.toDouble()).toFloat() else 0f
    val p = floatArrayOf(s.lie[1] - r * cos(s.pose[0] - turn), if (top) s.lie[3] else -s.lie[3], s.lie[2] + r * sin(s.pose[0] - turn), 1f)
    fun row(i: Int) = (0 until 4).sumOf { camera[it * 4 + i].toDouble() * p[it] }
    return (row(0) / row(3) + 1) * WIDE / 2 to (1 - row(1) / row(3)) * HIGH / 2
  }

  /** The distances in pixels between the video and the drawing, for the rows of these kinds. */
  private fun distances(kinds: List<String>, find: Picture.(Row) -> List<Pair<Double, Double>>): List<Double> {
    var now = 0.0
    return rows.filter { it.kind in kinds }.groupBy { it.time }.toSortedMap().flatMap { (time, same) ->
      val drawn = drawn(time - now)
      now = time
      same.flatMap { row ->
        val seen = row.at.chunked(2) { it[0] to it[1] }
        drawn.find(row).zip(seen) { a, b -> hypot(a.first - b.first, a.second - b.second) }
      }
    }
  }

  private fun check(what: String, most: Double, distances: List<Double>) {
    val rms = sqrt(distances.sumOf { it * it } / distances.size)
    println("%s: %d points, %.1f px off on average (rms), %.1f at most".format(what, distances.size, rms, distances.max()))
    assertTrue("$what is $rms px off", distances.isNotEmpty() && rms < most)
  }

  @Test fun theCoverFliesAsInTheVideo() = check("lift", 5.0, distances(listOf("cover")) {
    val s = sheet { it.upper == Face.Cover }!!
    listOf(corner(s, true, true), corner(s, false, true), corner(s, false, false), corner(s, true, false))
  })

  @Test fun theCoverOpensAsInTheVideo() = check("cover", 5.0, distances(listOf("front", "inside")) { row ->
    val s = sheet { if (row.kind == "front") it.upper == Face.Cover else it.lower == Face.Inside }!!
    listOf(corner(s, true, true), corner(s, true, false), corner(s, false, true), corner(s, false, false))
  })

  @Test fun theBookLandsAsInTheVideo() = check("spine", 5.0, distances(listOf("spine")) { listOf(corner(sheet(0), false, true)) })

  /** At its fastest a corner moves 147 pixels from one frame to the next, and the recording is up to half a frame off. */
  @Test fun theLeavesFlyAsInTheVideo() = check("leaves", 21.0, distances((1..5).map { "leaf$it" }) { row ->
    assertEquals(5, Pace.LEAVES)
    val page = 2 * (9 - Pace.LEAVES + row.kind.last().digitToInt()) - 1
    listOf(corner(sheet { it.upper == Face.Page(page) } ?: return@distances emptyList(), true, true))
  })

  /** The video shows the page first and the cover once it has folded over. */
  @Test fun theBookClosesAsInTheVideo() {
    repeat(180) { drawn(1.0 / 60) }
    book.close { SLOT }
    check("closing", 3.0, distances(listOf("close")) { row ->
      val page = row.time < 0.1
      val s = sheet { if (page) it.lower == Face.Page(18) else it.upper == Face.Cover }!!
      val (spine, top) = corner(s, false, true)
      assertEquals("it folds like a flat drawing", listOf(0.0, top), listOf(shade.toDouble(), corner(s, true, true).second))
      // The pages in the video are stretched to fill its window, so only their height can be compared.
      listOf(spine to top, corner(s, false, false).second to if (page) row.at[3] else corner(s, true, true).first)
    })
  }
}
