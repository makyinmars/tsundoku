package tsundoku.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tsundoku.book.files.BLANK
import tsundoku.book.motion.Face
import java.io.File
import kotlin.random.Random

private val PLAIN = List(200) { false }

private fun wish(book: String, page: Int, go: Int = 0, rtl: Boolean = true, shift: Boolean = false, menus: Boolean = false) =
  Wish(book, page, go, rtl, shift, menus)

private fun at(book: String, page: Int) = Act.Say(Word.At(book, page))

/** A desk with a surface, and the book open at this page. */
private fun reading(book: String = "b2", page: Int = 56, wide: List<Boolean>? = PLAIN) = Desk().apply {
  still(false)
  show(wish(book, page))
  read(book, wide)
}

private val Desk.open get() = out as Out.Open

/** The pages that lie open, from the start of the book to its end. */
private val Out.Open.spread get() = listOf(if (leaf == 0) Face.Inside else Face.Page(2 * leaf), Face.Page(2 * leaf + 1)).map(layout::page)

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
    assertEquals(texts.drop(3), listOf(Word.At("b2", 58), Word.Middle("b2"), Word.Back("b2")).map { it.text })
  }

  /** It is taken neither for the shelf nor for the start of a book. */
  @Test fun aWishThatIsNotWholeIsRefused() {
    for (text in listOf(
      """{"book":"b2"}""",
      """{"page":56,"go":0,"rtl":true,"shift":false,"menus":false}""",
      """{"book":"b2","page":56,"go":0,"rtl":1,"shift":false,"menus":false}""",
    )) assertThrows(text, Exception::class.java) { Wish.of(parsed(text)) }
  }

  // ---------- opening ----------

  @Test fun aBookOpensAtItsSavedPlace() {
    val desk = Desk().apply { still(false) }
    assertFalse(desk.takesTouches)
    assertEquals(listOf(Act.Read("b2")), desk.show(wish("b2", 56)))
    assertTrue(desk.takesTouches)
    assertEquals(listOf(Act.Lift, at("b2", 56)), desk.read("b2", PLAIN))
    assertEquals(28, desk.open.leaf)
  }

  @Test fun aBookWithoutAPlaceOpensAtItsFirstPageAndSaysWhichOneThatIs() {
    assertEquals(1, reading(page = 0).open.page)
    assertEquals(0, reading(page = 0, wide = listOf(true, false, false)).open.page) // the cover takes the first spread
    assertEquals(0, reading(page = 0, wide = listOf(false)).open.page)
    assertEquals(1, reading(page = 999).open.page)
  }

  @Test fun closedWhileItsPagesAreReadItNeverMoves() {
    val desk = Desk().apply { still(false) }
    desk.show(wish("b2", 56))
    assertEquals(emptyList<Act>(), desk.show(null))
    assertFalse(desk.takesTouches)
    assertEquals(emptyList<Act>(), desk.read("b2", PLAIN))
    assertNull(desk.out)
  }

  @Test fun anotherCoverWhilePagesAreRead() {
    val desk = Desk().apply { still(false) }
    desk.show(wish("b2", 56))
    assertEquals(listOf(Act.Read("c3")), desk.show(wish("c3", 198)))
    assertEquals(emptyList<Act>(), desk.read("b2", PLAIN))
    assertEquals(listOf(Act.Lift, at("c3", 198)), desk.read("c3", PLAIN))
  }

  @Test fun aBookThatCannotBeReadIsABookToo() {
    val desk = Desk().apply { still(false) }
    desk.show(wish("b2", 56))
    assertEquals(listOf(Act.Lift), desk.read("b2", null)) // it says no place, so the one Blood has stays
    assertEquals(listOf(BLANK, 1), desk.open.spread) // the page that says why
    assertEquals(1, desk.open.layout.leaves) // and it lies on the back cover
    assertEquals(listOf(Act.Say(Word.Middle("b2"))), desk.middle())
    assertEquals(emptyList<Act>(), desk.show(wish("b2", 56, menus = true)))
    assertEquals(emptyList<Act>(), desk.show(wish("b2", 0, 1, menus = true))) // it is at its start already
    assertEquals(listOf(Act.Fold), desk.show(null))
    desk.show(wish("c3", 198))
    assertEquals(listOf(Act.Away, Act.Read("c3")), desk.home())
  }

  // ---------- reading ----------

  @Test fun echoesOfOlderTurnsMoveNothing() {
    val desk = reading()
    for (n in 1..5) {
      assertEquals(listOf(at("b2", 56 + 2 * n)), desk.went(28 + n))
      if (n > 2) assertEquals(emptyList<Act>(), desk.show(wish("b2", 56 + 2 * (n - 2))))
    }
    assertEquals(66, desk.open.page)
  }

  @Test fun turnedCaughtAndTurnedBack() {
    val desk = reading()
    assertEquals(listOf(at("b2", 58)), desk.went(29))
    assertEquals(listOf(at("b2", 56)), desk.went(28))
    assertEquals(emptyList<Act>(), desk.went(28))
  }

  @Test fun directionAndPairsChangeAroundThePageOnShow() {
    val desk = reading()
    desk.went(29)
    assertEquals(listOf(Act.Lie), desk.show(wish("b2", 56, rtl = false, menus = true))) // Blood has not heard of 58 yet
    assertEquals(58, desk.open.page)
    assertFalse(desk.open.layout.rightToLeft)
    // However often the pairs are switched, it is the same page.
    for (shift in listOf(true, false, true, false)) {
      assertEquals(listOf(Act.Lie), desk.show(wish("b2", 58, rtl = false, shift = shift, menus = true)))
      assertEquals(58, desk.open.page)
      assertEquals(if (shift) listOf(57, 58) else listOf(58, 59), desk.open.spread)
    }
  }

  @Test fun bloodMovesThePageEachTimeItWantsTo() {
    val desk = reading("c3", 198)
    for (go in 1..2) {
      assertEquals(listOf(Act.Lie, at("c3", 1)), desk.show(wish("c3", 0, go, menus = true)))
      assertEquals(emptyList<Act>(), desk.show(wish("c3", 0, go))) // the menus went, before Blood heard of page 1
      desk.went(3)
      assertEquals(emptyList<Act>(), desk.show(wish("c3", 1, go)) + desk.show(wish("c3", 6, go)))
      assertEquals(6, desk.open.page)
    }
    assertEquals(listOf(Act.Lie, at("c3", 40)), desk.show(wish("c3", 40, 3)))
    assertEquals(listOf(at("c3", 40)), desk.show(wish("c3", 40, 4))) // it lies there already, but Blood has to hear it again
  }

  @Test fun theBarsAreAwayOnlyWhileSomebodyReads() {
    val desk = Desk()
    assertFalse(desk.hidesBars)
    desk.show(wish("b2", 56))
    assertTrue(desk.hidesBars)
    desk.show(wish("b2", 56, menus = true))
    assertFalse(desk.hidesBars)
    desk.show(null)
    assertFalse(desk.hidesBars)
  }

  // ---------- closing ----------

  @Test fun aFingerComesTooLateForABookThatGoesHome() {
    val desk = reading()
    desk.went(29) // its page is still in the air, and its place is said already
    assertEquals(listOf(Act.Fold), desk.show(null))
    assertEquals(emptyList<Act>(), desk.went(30) + desk.middle())
    assertFalse(desk.takesTouches) // they are the shelf's again already
    assertEquals(listOf(Act.Away), desk.home())
    assertFalse(desk.takesTouches)
  }

  @Test fun backIsForTheBookThatBloodHasOpen() {
    val desk = Desk().apply { still(false) }
    assertFalse(desk.takesBack) // on the shelf it leaves the app
    desk.show(wish("b2", 56))
    val back = listOf(Act.Say(Word.Back("b2")))
    assertEquals(back, desk.back())
    desk.read("b2", PLAIN)
    assertEquals(back + back, desk.back() + desk.back()) // the second one comes before Blood has heard of the first
    desk.show(null)
    assertEquals(emptyList<Act>(), desk.back())
    assertTrue(desk.takesBack)
    desk.show(wish("c3", 198)) // it waits for its turn
    assertEquals(listOf(Act.Say(Word.Back("c3"))), desk.back())
    desk.show(null)
    desk.home()
    assertFalse(desk.takesBack)
  }

  @Test fun anotherCoverWaitsUntilTheBookIsHome() {
    val desk = reading()
    desk.show(null)
    assertEquals(emptyList<Act>(), desk.show(wish("c3", 198)) + desk.show(wish("a1", 0)))
    assertEquals(listOf(Act.Away, Act.Read("a1")), desk.home())
    assertEquals(listOf(Act.Fold), reading().show(wish("c3", 198))) // a screen reader reaches covers under an open book
    val same = reading().apply { show(null) }
    same.show(wish("b2", 56))
    assertEquals(listOf(Act.Away, Act.Read("b2")), same.home())
  }

  // ---------- without a motion ----------

  @Test fun aNewViewLaysTheOpenBookDown() {
    val desk = Desk()
    assertEquals(emptyList<Act>(), desk.show(null))
    assertEquals(listOf(Act.Read("b2")), desk.show(wish("b2", 58)))
    assertEquals(listOf(Act.Lie, at("b2", 58)), desk.read("b2", PLAIN))
    assertEquals(emptyList<Act>(), desk.still(false))
  }

  @Test fun whenNobodySeesItEveryMotionIsOverAtOnce() {
    assertEquals(listOf(Act.Lie), reading().still(true))
    val turning = reading().apply { went(29) }
    assertEquals(listOf(Act.Lie), turning.still(true))
    assertEquals(58, turning.open.page)
    val closing = reading().apply { show(null) }
    assertEquals(listOf(Act.Away), closing.still(true))
    val changing = reading().apply { show(wish("c3", 198)) }
    assertEquals(listOf(Act.Away, Act.Read("c3")), changing.still(true))
    changing.read("c3", PLAIN)
    assertEquals(emptyList<Act>(), changing.home()) // the fold that was cut short, if it still says so
    // And as long as it stays so.
    assertEquals(listOf(at("b2", 60)), turning.went(30))
    assertEquals(listOf(Act.Away), turning.show(null))
    assertEquals(emptyList<Act>(), turning.still(false))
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
