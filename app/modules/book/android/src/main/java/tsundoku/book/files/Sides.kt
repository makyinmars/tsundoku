package tsundoku.book.files

/** A side with nothing printed on it. */
const val BLANK = -1

/**
 * Which page each side of each leaf shows, in reading order.
 *
 * Sides 2k and 2k+1 face each other in spread k. Leaf k turns spread k into spread k+1: its front is side 2k+1 and
 * its back is side 2k+2. Leaf 0 is the cover. Side 0 is the table beside the closed book.
 * A wide page takes both sides of a spread, and each side draws the half that lies on it.
 *
 * [shift] moves the pages up to the next wide one by a side, for a book whose pairs come out wrong.
 */
fun sides(wide: List<Boolean>, shift: Boolean): List<Int> {
  val pages = wide.indices
  val out = mutableListOf(BLANK, 0)
  if (wide[0]) out += listOf(0, 0) // the closed book shows only its front half
  val start = pages.drop(1).firstOrNull { !wide[it] }
  val next = pages.firstOrNull { start != null && it > start && wide[it] }
  // The inside of a cover is blank. A wide page further on knows better: it has to start a spread.
  val blank = if (next != null) (next - start!!) % 2 == 1 else start == 1 && !wide[0]
  for (page in pages.drop(1)) {
    if (page == start && blank != shift || wide[page] && out.size % 2 == 1) out += BLANK
    out += page
    if (wide[page]) out += page
  }
  if (out.size % 2 == 1) out += BLANK
  return out
}

/** The spread that shows a page. */
fun spreadOf(sides: List<Int>, page: Int) = sides.lastIndexOf(page) / 2

/** The page to remember for a spread: the first one on it. */
fun pageAt(sides: List<Int>, spread: Int) = sides.subList(spread * 2, spread * 2 + 2).first { it != BLANK }
