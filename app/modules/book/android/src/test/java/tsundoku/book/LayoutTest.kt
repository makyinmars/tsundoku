package tsundoku.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tsundoku.book.files.BLANK
import tsundoku.book.motion.Book
import tsundoku.book.motion.DP
import tsundoku.book.motion.SLOP
import tsundoku.book.motion.Face
import tsundoku.book.motion.News
import tsundoku.book.motion.Picture
import tsundoku.book.motion.Slot
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

private const val FRAME = 1 / 60.0

/** Runs the real book with the pages of sides.tsv. What lies open is read from the drawing list. */
class LayoutTest {
  /** A line of sides.tsv. The first of its spreads is the closed book, so it is left out. */
  private class Case(line: String) {
    private val parts = line.split('\t')
    val wide = List(parts[0].toInt()) { "$it" in parts[1].split(',') }
    val shift = parts[2] == "shift"
    val spreads = parts[3].split(' ').drop(1)
    val name = "$parts"
  }

  private val cases = File("../shared/files/sides.tsv").readLines().filter { it.isNotEmpty() && !it.startsWith("#") }.map(::Case)

  /** A book that lies open. */
  private class Table(private var case: Case, private val rightToLeft: Boolean, at: Int) {
    var layout = Layout(case.wide, rightToLeft, case.shift)
    val book = Book(DP, SLOP).also {
      it.mirror = if (rightToLeft) 1.0 else -1.0
      it.printed = layout.page(Face.Inside) != BLANK
      it.room(1600, 1200, 1.5)
      it.open(Slot(0.0, 0.0, 100.0, 150.0), layout.leaves, at)
    }
    private var now = 0.0

    init {
      run(3.0)
    }

    private fun run(seconds: Double) = repeat((seconds / FRAME).toInt()) {
      now += FRAME
      book.advance(FRAME, now, true)
    }

    fun next() {
      book.down(if (rightToLeft) 40.0 else 1560.0, 600.0, now)
      run(0.05)
      book.up(now)
      run(2.0)
    }

    fun switch(to: Case, page: Int) {
      case = to
      layout = Layout(to.wide, rightToLeft, to.shift)
      book.printed = layout.page(Face.Inside) != BLANK
      book.lay(layout.leaves, layout.turned(page))
      run(0.1)
    }

    /** The two pages on show, as sides.tsv writes them. */
    fun spread(): String {
      val picture = Picture().also(book::draw)
      val sheets = (0 until picture.sheets).map(picture::sheet)
      val loaded = book.faces().map(layout::page)
      val first = sheets.last { it.lower != null }
      return listOf(first to first.lower!!, sheets[0] to sheets[0].upper!!).joinToString(",") { (sheet, face) ->
        val page = layout.page(face)
        val part = layout.part(face) // the drawing asks for blank paper too
        if (page == BLANK) return@joinToString "."
        val what = "${case.name}: page $page"
        assertTrue("$what is not loaded", page in loaded)
        assertEquals("$what is not as wide as a page", 1f, sheet.lie[0], 1e-5f)
        assertEquals("$what is not as tall as a page", 0.75f, sheet.lie[3], 1e-5f)
        assertTrue("$what is not shaded like one", sheet.page)
        val left = (face == sheet.upper) == rightToLeft
        assertEquals("$what shows the wrong half", if (!case.wide[page]) 0f to 1f else if (left) 0f to 0.5f else 0.5f to 0.5f, part)
        "$page"
      }
    }
  }

  @Test fun everySpreadLiesRight() {
    for (case in cases) for (rightToLeft in listOf(true, false)) {
      for ((i, spread) in case.spreads.withIndex()) assertEquals("${case.name} opened at $i", spread, Table(case, rightToLeft, i).spread())
      val table = Table(case, rightToLeft, 0)
      val front = if (!case.wide[0]) 0f to 1f else if (rightToLeft) 0f to 0.5f else 0.5f to 0.5f
      assertEquals("${case.name} closed", 0 to front, table.layout.run { page(Face.Cover) to part(Face.Cover) })
      // One tap more than there are leaves: the last one stays.
      for (i in 1..case.spreads.size) {
        table.next()
        assertEquals("${case.name} after $i taps", case.spreads[minOf(i, case.spreads.size - 1)], table.spread())
      }
    }
  }

  /** The switch for the pairs, used in an open book. */
  @Test fun thePageOnShowStaysOnShow() {
    for (one in cases) for (other in cases) if (one.wide == other.wide && one.shift != other.shift) for (i in one.spreads.indices) {
      val table = Table(one, true, i)
      table.book.news.clear()
      val page = table.layout.page(i)
      table.switch(other, page)
      val at = table.layout.turned(page)
      assertEquals("${one.name} at $i", other.spreads[at], table.spread())
      assertTrue("${one.name} at $i lost page $page", "$page" in table.spread().split(','))
      assertFalse("${one.name} at $i reported a place", table.book.news.any { it is News.Place })
      table.next()
      assertEquals("${one.name} at $i, one tap on", other.spreads[minOf(at + 1, other.spreads.size - 1)], table.spread())
    }
  }

  /** Otherwise the screen blends each row of a page with the next one, and the care taken in shrinking it is lost. */
  @Test fun aPageAtRestIsDrawnOneToOne() {
    for ((width, height) in listOf(1600 to 1200, 2424 to 1080, 2360 to 1640)) for (shape in listOf(2 / 3.0, 0.6428, 0.6923, 0.7, 0.71, 0.75)) {
      val book = Book(DP, SLOP).also {
        it.room(width, height, 1 / shape)
        it.open(Slot(0.0, 0.0, 100.0, 150.0), 24, 9)
      }
      repeat(180) { book.advance(FRAME, it * FRAME, true) }
      val picture = Picture().also(book::draw)
      val pages = (0 until picture.sheets).map(picture::sheet).filter { it.upper is Face.Page || it.lower is Face.Page }
      assertEquals(2, pages.size)
      for ((page, side) in pages.zip(listOf(-1, 1))) {
        fun corner(along: Float, up: Float): List<Double> {
          val angle = page.pose[0].toDouble()
          val at = doubleArrayOf(page.lie[1] - along * cos(angle), up.toDouble(), page.lie[2] + along * sin(angle), 1.0)
          fun row(i: Int) = (0 until 4).sumOf { picture.camera[it * 4 + i] * at[it] }
          return listOf((row(0) / row(3) + 1) * width / 2, (1 - row(1) / row(3)) * height / 2)
        }
        val margin = (height - book.pageTall) / 2
        val what = "$width x $height, shape $shape, side $side"
        val want = listOf(width / 2, margin, width / 2 + side * book.pageWide, height - margin)
        for ((a, b) in want.zip(corner(0f, page.lie[3]) + corner(page.lie[0], -page.lie[3]))) assertEquals(what, a.toDouble(), b, 0.01)
      }
    }
  }
}
