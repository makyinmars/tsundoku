package tsundoku.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tsundoku.book.files.BLANK
import tsundoku.book.motion.Face
import java.io.File
import kotlin.random.Random

private val PLAIN = List(200) { false }

private fun wish(
  book: String, page: Int, go: Int = 0, rtl: Boolean = true, shift: Boolean = false, menus: Boolean = false,
  flip: String = "system", straight: Boolean = false, taps: Boolean = true, swap: Boolean = false,
) = Wish(book, page, go, rtl, shift, menus, flip, straight, taps, swap)

private val Desk.open get() = out as Out.Open

/** The pages that lie open, from the start of the book to its end. */
private val Out.Open.spread get() = listOf(if (leaf == 0) Face.Inside else Face.Page(2 * leaf), Face.Page(2 * leaf + 1)).map(layout::page)

/** What the desk does about a step of desk.txt, what is out then, and what it takes, in the words of that file. */
private fun Desk.answer(heard: List<String>): List<String> {
  val acts = when (heard[0]) {
    "show" -> show(if (heard[1] == ".") null else {
      val go = if ("go" in heard) heard[heard.indexOf("go") + 1].toInt() else 0
      wish(heard[1], heard[2].toInt(), go, "ltr" !in heard, "shift" in heard, "menus" in heard)
    })
    "read" -> read(heard[1], heard[2].toIntOrNull()?.let { count -> List(count) { "$it" in heard.drop(4) } })
    "went" -> went(heard[1].toInt())
    "middle" -> middle()
    "back" -> back()
    "home" -> home()
    "still" -> still(heard[1].toBooleanStrict())
    else -> error("the desk never hears ${heard[0]}")
  }
  val takes = listOfNotNull("touches".takeIf { takesTouches }, "back".takeIf { takesBack }, "no bars".takeIf { hidesBars })
  return listOf(acts.joinToString(transform = ::told), out?.let(::told).orEmpty(), takes.joinToString()).map { it.ifEmpty { "." } }
}

private fun told(act: Act) = when (act) {
  is Act.Read -> "read ${act.book}"
  is Act.Say -> "say " + when (val word = act.word) {
    is Word.At -> "at ${word.book} ${word.page}"
    is Word.Middle -> "middle ${word.book}"
    is Word.Back -> "back ${word.book}"
  }
  else -> "$act".lowercase()
}

private fun told(out: Out) = when (out) {
  is Out.Fetching -> "fetching ${out.book}"
  is Out.Folding -> "folding ${out.book}"
  is Out.Open -> "open ${out.book} at ${out.page}: ${out.spread.joinToString(",") { if (it == BLANK) "." else "$it" }} " +
    "${if (out.layout.rightToLeft) "rtl" else "ltr"}, leaf ${out.leaf} of ${out.layout.leaves}" + if (out.lost) ", lost" else ""
}

class DeskTest {
  // ---------- the texts. Blood's border_tests.blood reads the same file ----------

  private val texts = File("../shared/border.txt").readLines().filter { !it.startsWith("#") }

  /** Enough of JSON for one flat object, with numbers as React Native brings them. */
  private fun parsed(text: String) = Regex(""""(\w+)":(?:"([^"]*)"|([^,}]+))""").findAll(text).associate {
    val (key, string, other) = it.destructured
    key to (if (string != "") string else other.toBooleanStrictOrNull() ?: other.toDouble())
  }

  @Test fun whatBloodSays() {
    val wishes = listOf(null, wish("b2", 56), wish("b2", 0, 1, rtl = false, shift = true, menus = true))
    assertEquals(wishes, texts.take(3).map { Wish.of(parsed(it)) })
  }

  @Test fun whatTheViewSays() {
    assertEquals(texts.subList(3, 6), listOf(Word.At("b2", 58), Word.Middle("b2"), Word.Back("b2")).map { it.text })
  }

  @Test fun aWishThatIsNotWholeIsRefused() {
    for (text in texts.drop(6)) parsed(text).let { assertThrows(text, Exception::class.java) { Wish.of(it) } }
  }

  @Test fun openingStraightSkipsLiftButStillFoldsOnClose() {
    val desk = Desk()
    desk.still(false)
    assertEquals(listOf(Act.Read("b2")), desk.show(wish("b2", 10, straight = true)))
    assertEquals(listOf(Act.Lie, Act.Say(Word.At("b2", 10))), desk.read("b2", PLAIN))
    assertEquals(listOf(Act.Fold), desk.show(null))
  }

  // ---------- whole conversations. DeskTest.swift runs the same file ----------

  @Test fun theDeskAnswersAsWritten() {
    var scene = ""
    var desk = Desk()
    for (line in File("../shared/desk.txt").readLines().filter { it.isNotBlank() && !it.trim().startsWith("#") }) {
      if (line[0] != ' ') {
        scene = line
        desk = Desk()
        continue
      }
      val step = line.trim().split(Regex(" {2,}"))
      assertEquals("$scene: ${step[0]}", step.drop(1), desk.answer(step[0].split(" ")))
    }
  }

  // ---------- pages and leaves ----------

  @Test fun everySpreadOfEverySmallBookFindsItsWayBack() {
    for (count in 1..8) for (mask in 0 until (1 shl count)) for (shift in listOf(false, true)) {
      val wide = List(count) { mask shr it and 1 == 1 }
      val book = Out.Open("b", Layout(wide, true, shift), 0, false).at(0)
      val what = "$wide $shift"
      assertEquals(what, 0, book.leaf)
      for (leaf in 0 until maxOf(1, book.layout.leaves)) {
        val there = book.copy(page = book.layout.page(leaf))
        assertEquals(what, leaf, there.leaf)
        // The page that is said is the first one that lies there.
        assertEquals(what, there.spread.firstOrNull { it != BLANK } ?: 0, there.page)
        // And it is still on show when the pairs change.
        val moved = there.copy(layout = there.layout.copy(shift = !shift))
        if (moved.page > 0) assertTrue(what, moved.page in moved.spread)
        assertEquals(what, there, moved.copy(layout = moved.layout.copy(shift = shift)))
      }
    }
  }

  // ---------- any order ----------

  /** Whatever comes in whatever order, both sides end up with the same book at the same page. */
  @Test fun bothSidesAlwaysAgreeInTheEnd() = (0 until 20_000).toList().parallelStream().forEach { seed ->
    try {
      val world = World(Random(seed))
      repeat(60) { world.step() }
      world.settle()
    } catch (e: Throwable) {
      throw AssertionError("seed $seed: ${e.message}", e)
    }
  }
}

/** The part of Blood that the view can feel. */
private class Blood {
  class Kept(var page: Int, var rtl: Boolean = true, var shift: Boolean = false)

  val books = mapOf("a1" to Kept(0), "b2" to Kept(56), "wide" to Kept(4, shift = true), "one" to Kept(0), "gone" to Kept(12))
  var open: String? = null
  var menus = false
  var go = 0

  fun shown() = open?.let { id -> books.getValue(id).run { Wish(id, page, go, rtl, shift, menus) } }

  fun open(book: String?) {
    open = book
    menus = false
  }

  fun direction() = change { rtl = !rtl }
  fun pairs() = change { shift = !shift }

  fun start() {
    go++
    change { page = 0 }
  }

  fun hear(word: Word) = when (word) {
    is Word.At -> books.getValue(word.book).page = word.page
    is Word.Middle -> if (word.book == open) menus = !menus else Unit
    is Word.Back -> if (word.book == open) open(null) else Unit
  }

  /** Everything but the library's file is new. */
  fun restart() {
    open(null)
    go = 0
  }

  private fun change(what: Kept.() -> Unit) = open?.let { books.getValue(it).what() } ?: Unit
}

/**
 * Both sides, a reader who does anything at all, and an Android that does what it likes. Values and words stay on their way
 * as long as they like. They don't overtake each other, but a value that has not left yet is replaced by the next one.
 */
private class World(private val random: Random) {
  private enum class Paper { Home, Lies, Folds }

  private val files = mapOf("a1" to PLAIN, "b2" to PLAIN, "wide" to List(15) { it == 0 || it == 6 || it == 10 }, "one" to listOf(false), "gone" to null)
  private val blood = Blood()
  private val values = ArrayDeque<Wish?>()
  private val words = ArrayDeque<Word>()
  private var sent: Wish? = null

  // What the view around the desk has: the paper on the screen, the books it reads, and a surface.
  private var desk = Desk()
  private var paper = Paper.Home
  private val reads = ArrayList<String>()
  private var surface = false
  private var calm = false
  /** The last page the view has said for each book. */
  private val said = HashMap<String, Int>()

  private fun go(acts: List<Act>) {
    for (act in acts) when (act) {
      is Act.Read -> reads += act.book
      Act.Lift -> paper = Paper.Lies.also { check(paper == Paper.Home && surface && !calm) { "$act from $paper" } }
      Act.Lie -> paper = Paper.Lies.also { check(paper != Paper.Folds) { "$act from $paper" } }
      Act.Fold -> paper = Paper.Folds.also { check(paper == Paper.Lies && surface && !calm) { "$act from $paper" } }
      Act.Away -> paper = Paper.Home.also { check(paper != Paper.Home) { "$act from $paper" } }
      is Act.Say -> {
        words += act.word
        (act.word as? Word.At)?.let { said[it.book] = it.page }
      }
    }
    when (val out = desk.out) {
      null, is Out.Fetching -> check(paper == Paper.Home) { "$out and $paper" }
      is Out.Folding -> check(paper == Paper.Folds) { "$out and $paper" }
      is Out.Open -> {
        check(paper == Paper.Lies) { "$out and $paper" }
        check(out.lost || said[out.book] == out.page) { "page ${out.page} is on show and ${said[out.book]} was said" }
      }
    }
  }

  private fun blood(change: Blood.() -> Unit) {
    blood.change()
    if (random.nextInt(3) > 0) leave()
  }

  /** React sends the newest value, and only when it is another one. */
  private fun leave() {
    if (blood.shown() == sent) return
    sent = blood.shown()
    values += sent
  }

  fun step() {
    if (random.nextInt(3) > 0) arrive() else if (random.nextInt(5) > 0) reader() else android()
  }

  /** Something that is on its way gets there. False when nothing is. */
  private fun arrive(): Boolean {
    val ways = buildList<() -> Unit> {
      if (blood.shown() != sent) add(::leave)
      if (values.isNotEmpty()) add { go(desk.show(values.removeFirst())) }
      if (words.isNotEmpty()) add { words.removeFirst().let { blood { hear(it) } } }
      if (reads.isNotEmpty()) add { reads.removeAt(random.nextInt(reads.size)).let { go(desk.read(it, files.getValue(it))) } }
      if (paper == Paper.Folds && surface) add { go(desk.home()) } // without a surface no motion ever ends by itself
    }
    ways.randomOrNull(random)?.invoke()
    return ways.isNotEmpty()
  }

  private fun reader() {
    when (random.nextInt(9)) {
      // A finger can't reach the shelf while a book is open, a keyboard can.
      0, 1 -> if (!desk.takesTouches || random.nextInt(3) == 0) blood { open(books.keys.random(random)) }
      2 -> if (desk.takesBack) go(desk.back()) // and on the shelf it leaves the app
      3 -> go(desk.middle())
      4, 5, 6 -> (desk.out as? Out.Open)?.let { go(desk.went((it.leaf + random.nextInt(-1, 2)).coerceIn(0, maxOf(0, it.layout.leaves - 1)))) }
      7 -> if (blood.menus) blood { if (random.nextBoolean()) direction() else pairs() }
      8 -> if (blood.menus) blood { start() }
    }
  }

  private fun android() {
    when (random.nextInt(7)) {
      0, 1, 2 -> surface = !surface
      3 -> calm = !calm
      4 -> view()
      5 -> view().also { blood.restart() } // a new activity
      6 -> if (paper != Paper.Folds) go(desk.home()) // from a fold that was cut short
    }
    go(desk.still(!surface || calm))
  }

  /** A hot reload. The old view's words arrive or are lost, its files and motions are gone, and the new one gets today's value. */
  private fun view() {
    desk = Desk()
    paper = Paper.Home
    reads.clear()
    values.clear()
    if (random.nextBoolean()) words.clear()
    surface = false
    sent = null
  }

  /** The hands go down, and everything arrives. Then everything has to work as ever. */
  fun settle() {
    agree()
    if (desk.out == null) blood.open("b2").also { agree() }
    val open = desk.out as Out.Open
    val kept = blood.books.getValue(open.book)
    // One more page, and Android kills the app as soon as the word is there.
    if (open.layout.leaves > 1) go(desk.went(open.leaf + if (open.leaf == 0) 1 else -1))
    while (words.isNotEmpty()) blood.hear(words.removeFirst())
    if (!open.lost) check(desk.open.page == kept.page) { "the last page is lost" }
    blood.start().also { agree() }
    check(desk.open.leaf == 0) { "the start is somewhere else" }
    for (book in listOf("a1", null, "gone", "wide")) blood.open(book).also { agree() }
  }

  private fun agree() {
    var steps = 0
    while (arrive()) check(steps++ < 200) { "it never comes to rest" }
    val open = desk.out as Out.Open?
    check(open?.book == blood.open) { "Blood has ${blood.open} open, the view ${open?.book}" }
    check(desk.hidesBars == (blood.open != null && !blood.menus)) { "the bars are not where the menus want them" }
    if (open == null) return
    val kept = blood.books.getValue(open.book)
    check(open.layout == Layout(files[open.book] ?: listOf(false, false), kept.rtl, kept.shift)) { "$open is not laid as Blood has it" }
    if (!open.lost) check(open.page == kept.page) { "the view shows ${open.page}, Blood has ${kept.page}" }
  }
}
