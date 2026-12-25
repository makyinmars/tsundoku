package tsundoku.book.motion

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import kotlin.math.abs

/**
 * Every port of the motion has to give the answers in sessions.txt, so that whole books look and act alike on Android and iOS. The head of
 * that file says how to read it. The answers come from this code, and the command that VectorsTest names writes them anew.
 */
class SessionsTest {
  private val path = File("../shared/sessions.txt")
  private val write = System.getenv("WRITE_VECTORS") != null

  private var book = Book(1.0, 1.0)
  private var slot = Slot(0.0, 0.0, 1.0, 1.5)
  private var ready = true
  private var now = 0.0
  private var moves = false
  /** How far a number may be off. */
  private var within = 0.0

  /** Does what a line says, and tells what comes of it. */
  private fun step(line: String): List<String> = buildList {
    val v = line.split(' ').drop(1).map(String::toDouble)
    when (line.substringBefore(' ')) {
      "within" -> within = v[0]
      "book" -> {
        book = Book(v[0], v[1])
        now = 0.0
        ready = true
        moves = false
      }
      "mirror" -> book.mirror = v[0]
      "printed" -> book.printed = v[0] == 1.0
      "calm" -> book.calm = v[0] == 1.0
      "room" -> book.room(v[0].toInt(), v[1].toInt(), v[2])
      "slot" -> slot = Slot(v[0], v[1], v[2], v[3])
      "ready" -> ready = v[0] == 1.0
      "open" -> book.open(slot, v[0].toInt(), v[1].toInt())
      "lay" -> book.lay(v[0].toInt(), v[1].toInt())
      "close" -> book.close { slot }
      "away" -> book.putAway()
      "down" -> book.down(v[0], v[1], now + v[2])
      "move" -> book.move(v[0], v[1], now + v[2])
      "up" -> book.up(now + v[0])
      "cancel" -> book.cancel(now + v[0])
      "wait" -> now += v[0]
      "frames" -> for (i in 1..v[0].toInt()) {
        now += v[1]
        val more = book.advance(v[1], now, ready)
        for (one in news()) add("$i $one")
        if (more != moves) add(if (more) "$i moves" else "$i rests")
        moves = more
      }
      "look" -> look()
      else -> error("No such step: $line")
    }
    addAll(news())
  }

  private fun news() = generateSequence { book.news.removeFirstOrNull() }.map { if (it is News.Place) "place ${it.leaf}" else "$it".lowercase() }

  private fun MutableList<String>.look() {
    add("out ${book.out} small ${book.small} place ${book.place} page ${book.pageWide} ${book.pageTall}")
    add(book.urgent().joinToString("", "urgent") { " ${text(it)}" })
    add(book.faces().joinToString("", "faces") { " ${text(it)}" })
    val picture = book.picture() ?: return
    add("camera ${text(*picture.camera)}")
    add("dim ${text(picture.dim)} shade ${text(picture.shade)} shadow ${text(*picture.shadow)}")
    for (s in picture.slabs) add("slab ${if (s.paper) "paper" else "board"} ${text(s.angle, s.x, s.z, s.from, s.to, s.reach, s.tall)}")
    for (s in picture.sheets) add("sheet ${text(s.upper)} ${text(s.lower)} ${if (s.page) "page" else "cover"} ${text(*s.pose)} ${text(*s.lie)}")
  }

  private fun text(face: Face?) = if (face is Face.Page) "${face.index}" else if (face == null) "-" else "$face".lowercase()
  private fun text(vararg numbers: Float) = numbers.joinToString(" ") { BigDecimal("$it").stripTrailingZeros().toPlainString() }

  private fun same(want: String?, got: String?): Boolean {
    val (a, b) = listOf(want ?: return false, got ?: return false).map { it.trim().split(' ') }
    return a.size == b.size && a.zip(b).all { (x, y) -> x == y || abs((x.toDoubleOrNull() ?: return false) - (y.toDoubleOrNull() ?: return false)) <= within }
  }

  @Test fun everyBookGivesTheSharedAnswers() {
    val lines = path.readLines()
    val told = ArrayList<String>()
    var i = 0
    while (i < lines.size) {
      val line = lines[i++]
      told += line
      val want = lines.subList(i, lines.size).takeWhile { it.startsWith("  ") }
      val got = if (line.isEmpty() || line.startsWith("#")) emptyList() else step(line).map { "  $it" }
      val wrong = (0 until maxOf(want.size, got.size)).filter { !same(want.getOrNull(it), got.getOrNull(it)) }
      assertTrue(wrong.joinToString("\n", "line $i, $line\n") { "${got.getOrNull(it)}\ninstead of\n${want.getOrNull(it)}" }, wrong.isEmpty() || write)
      told += got.mapIndexed { k, new -> if (k in wrong) new else want[k] }
      i += want.size
    }
    if (write) path.writeText(told.joinToString("\n", postfix = "\n"))
  }
}
