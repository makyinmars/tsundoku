package tsundoku.book

import tsundoku.book.files.BLANK
import tsundoku.book.files.pageAt
import tsundoku.book.files.sides
import tsundoku.book.files.spreadOf
import tsundoku.book.motion.Face

/** Which page and which part of it each face of the paper shows. */
data class Layout(private val wide: List<Boolean>, val rightToLeft: Boolean, private val shift: Boolean) {
  private val sides = sides(wide, shift)

  /** Leaves after the cover. The last one has a front and nothing behind it, so it must not turn. */
  val leaves = sides.size / 2 - 1

  private fun side(face: Face) = when (face) {
    Face.Cover -> 1
    Face.Inside -> 2
    is Face.Page -> face.index + 2
  }

  /** BLANK for plain paper. */
  fun page(face: Face): Int = sides.getOrElse(side(face)) { BLANK }

  /** Where the face starts in its picture, and how much of the width it shows. Odd sides lie on the left in a right-to-left book. */
  fun part(face: Face): Pair<Float, Float> = when {
    page(face).let { it == BLANK || !wide[it] } -> 0f to 1f
    (side(face) % 2 == 1) == rightToLeft -> 0f to 0.5f
    else -> 0.5f to 0.5f
  }

  /** How many leaves have turned when a page is on show, and the page to remember for that. A book with nothing but a cover has just that. */
  fun turned(page: Int) = maxOf(0, spreadOf(sides, page) - 1)
  fun page(turned: Int) = if (leaves == 0) 0 else pageAt(sides, turned + 1)
}
