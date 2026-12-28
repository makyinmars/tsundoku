package tsundoku.book

/*
 * What Blood and the book view say to each other, and what the view makes of it. No Android, no clock, no drawing.
 *
 * Blood says which book lies open and how its reader has it. The view says where the reader is. Neither says that a book opens, closes or
 * fails: the view gets from any wish to any other by itself. The desk decides at once, and a motion only shows it. So any motion can be cut
 * short, and nobody ever waits for one. Blood's half is app/src/border.blood.
 */

// ---------- what crosses ----------

/** The book Blood wants to see open. */
data class Wish(
  val book: String,
  /** Where the book opens. Later it only counts with a new [go], because the view's own word is newer. */
  val page: Int,
  /** Another number each time Blood itself moves the page. */
  val go: Int,
  /** It reads from right to left. */
  val rtl: Boolean,
  /** Its pages sit one side further on, for scans whose pairs come out wrong. */
  val shift: Boolean,
  /** Blood's menus lie over the book. */
  val menus: Boolean,
  /** Page flip motion: "system", "bend", or "instant". */
  val flip: String = "system",
  /** Open straight to the page without the lift and riffle. */
  val straight: Boolean = false,
  /** Taps near the edges turn pages. */
  val taps: Boolean = true,
  /** Swap which edge tap turns forward and which turns back. */
  val swap: Boolean = false,
) {
  companion object {
    /** Null is the shelf, and `{}` in Blood's text. Anything odd throws, and then the old wish stays. */
    fun of(value: Map<String, Any?>): Wish? = if (value.isEmpty()) null else Wish(
      book = value["book"] as String,
      page = (value["page"] as Number).toInt(),
      go = (value["go"] as Number).toInt(),
      rtl = value["rtl"] as Boolean,
      shift = value["shift"] as Boolean,
      menus = value["menus"] as Boolean,
      flip = value["flip"] as String,
      straight = value["straight"] as Boolean,
      taps = value["taps"] as Boolean,
      swap = value["swap"] as Boolean,
    )
  }
}

/** All the view ever says. Every word names its book, so it is right whenever it arrives. */
sealed interface Word {
  val text: String

  /** The reader is at this page now: a book opened there, a finger let go, or Blood moved the page. */
  data class At(val book: String, val page: Int) : Word {
    override val text get() = """{"At":{"book":"$book","page":$page}}"""
  }

  /** A tap in the middle. */
  data class Middle(val book: String) : Word {
    override val text get() = """{"Middle":{"book":"$book"}}"""
  }

  /** Android's Back. */
  data class Back(val book: String) : Word {
    override val text get() = """{"Back":{"book":"$book"}}"""
  }
}

// ---------- what the view does ----------

/** What is to be done now, in this order. What an act needs to know stands in [Desk.out]. */
sealed interface Act {
  /** Read the book's list of pages, off this thread, and answer with [Desk.read]. */
  data class Read(val book: String) : Act
  /** Take the book out of its slot and open it at its leaf. */
  data object Lift : Act
  /** The book lies open at its leaf, without a motion. Whatever moved is over, and a finger that is still down holds nothing. */
  data object Lie : Act
  /** Fold it, from however it is, into its slot, wherever that is by now. Then [Desk.home]. */
  data object Fold : Act
  /** No book is out any more. Whatever moved is over, and the shelf shows its own cover again. */
  data object Away : Act
  data class Say(val word: Word) : Act
}

/** The one book that is out of its slot, or about to be. */
sealed interface Out {
  val book: String

  /** Its list of pages is being read. Nothing has moved yet. */
  data class Fetching(override val book: String) : Out

  /** It lies open, or is on its way there. */
  data class Open(
    override val book: String,
    val layout: Layout,
    /** A page on show: the first one of its spread, unless the pairs were changed since. So changing them back and forth never drifts. */
    val page: Int,
    /** It can't be read, and its one page says so. It has no places, so what Blood knows of it stays. */
    val lost: Boolean,
  ) : Out {
    /** How many leaves have turned. */
    val leaf get() = layout.turned(page)

    /** The cover, and any page the book doesn't have, is the start. */
    fun at(page: Int) = copy(page = if (layout.turned(page) > 0) page else layout.page(0))
  }

  /** It is on its way home. */
  data class Folding(override val book: String) : Out
}

/**
 * Holds one book at a time and gets from any wish to any other. Every call says what to do now. It lives on the thread of the touches and
 * the motion, so nobody ever acts on an older decision.
 */
class Desk {
  /** Blood's newest. The ones before it are history. */
  private var wish: Wish? = null
  var out: Out? = null
    private set
  /** Nobody is to see a motion: there is no surface, or Reduce motion is on. A new view has no surface yet. */
  private var still = true

  /** The touches are for the book. Once it goes home, the shelf has them again, so nobody waits for that. */
  val takesTouches get() = out is Out.Open || out is Out.Fetching

  /** Back is the view's as long as any book is out. Blood hears late: a second Back would leave the app. */
  val takesBack get() = out != null

  /** Android's bars are away while somebody reads. */
  val hidesBars get() = wish?.menus == false

  /** Blood has a new wish. */
  fun show(new: Wish?): List<Act> = acts {
    val old = wish
    wish = new
    when (val now = out) {
      null -> fetch()
      is Out.Fetching -> if (new?.book != now.book) fetch()
      is Out.Folding -> {} // one after the other
      is Out.Open -> if (new?.book != now.book) putBack() else {
        val moved = new.go != old?.go
        val laid = now.copy(layout = now.layout.copy(rightToLeft = new.rtl, shift = new.shift))
        val next = if (moved) laid.at(new.page) else laid
        if (next != now) lay(next)
        if (moved) say(next)
      }
    }
  }

  /**
   * The list of pages is there: which ones are [wide], or null if the book can't be read. If there is nothing to do after that, nobody
   * waits for this book any more, and it can be closed.
   */
  fun read(book: String, wide: List<Boolean>?): List<Act> = acts {
    val wish = wish?.takeIf { out == Out.Fetching(book) } ?: return@acts
    val new = Out.Open(book, Layout(wide ?: NOTICE, wish.rtl, wish.shift), 0, lost = wide == null).at(wish.page)
    out = new
    add(if (still || wish.straight) Act.Lie else Act.Lift)
    say(new)
  }

  /** A finger let go, or tapped a side: once every page in the air is down, this many leaves will have turned. */
  fun went(leaf: Int): List<Act> = acts {
    val now = out as? Out.Open ?: return@acts
    if (leaf == now.leaf) return@acts
    val next = now.copy(page = now.layout.page(leaf))
    out = next
    say(next)
  }

  /** A tap in the middle of the open book. */
  fun middle(): List<Act> = acts { (out as? Out.Open)?.let { add(Act.Say(Word.Middle(it.book))) } }

  /** Back is meant for the book Blood has open. Over one that only goes home it means nothing. */
  fun back(): List<Act> = acts { wish?.let { add(Act.Say(Word.Back(it.book))) } }

  /** The folded book lies over its slot. */
  fun home(): List<Act> = acts { if (out is Out.Folding) away() }

  /** True when the surface has gone or Reduce motion is on, false when neither is so any more. */
  fun still(new: Boolean): List<Act> = acts {
    if (new == still) return@acts
    still = new
    if (new) when (out) {
      is Out.Open -> add(Act.Lie)
      is Out.Folding -> away()
      else -> {}
    }
  }

  private inline fun acts(what: MutableList<Act>.() -> Unit): List<Act> = ArrayList<Act>().apply(what)

  private fun MutableList<Act>.fetch() {
    val book = wish?.book
    out = book?.let(Out::Fetching)
    if (book != null) add(Act.Read(book))
  }

  private fun MutableList<Act>.putBack() {
    if (still) return away()
    out = Out.Folding(out!!.book)
    add(Act.Fold)
  }

  private fun MutableList<Act>.away() {
    add(Act.Away)
    fetch()
  }

  private fun MutableList<Act>.lay(next: Out.Open) {
    out = next
    add(Act.Lie)
  }

  private fun MutableList<Act>.say(now: Out.Open) {
    if (!now.lost) add(Act.Say(Word.At(now.book, now.page)))
  }

  private companion object {
    /** A cover, and the page that says why there are no others. */
    val NOTICE = listOf(false, false)
  }
}
