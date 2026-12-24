package tsundoku.book

import android.graphics.Bitmap
import android.opengl.GLES30
import android.os.SystemClock
import android.util.Log
import tsundoku.book.files.BLANK
import tsundoku.book.files.Pages
import tsundoku.book.files.Want
import tsundoku.book.gl.Painter
import tsundoku.book.gl.Pictures
import tsundoku.book.gl.Smooth
import tsundoku.book.motion.Book
import tsundoku.book.motion.Face
import tsundoku.book.motion.News
import tsundoku.book.motion.Picture
import tsundoku.book.motion.Slot
import kotlin.math.abs
import kotlin.math.min

/** Puts the book, its pictures and the frame log together. Everything here runs on the UI thread. */
class Reader(
  /** Pixels per dp, and how far a finger may wander and still tap, in pixels. */
  dp: Double,
  slop: Double,
  private val log: FrameLog,
  /** How often the screen refreshes, in Hz. */
  private val rate: () -> Double,
  wake: () -> Unit,
  private val tell: (News) -> Unit,
) : Scene {
  private val book = Book(dp, slop)
  private val painter = Painter(::part)
  private val smooth = Smooth()
  private val pictures = Pictures(wake)
  private val picture = Picture()
  private var pages: Pages? = null
  /** Until a book comes, that of a book with one page. */
  private var layout = Layout(listOf(false), rightToLeft = true, shift = false)
  private var wide = 0
  private var high = 0
  private var before = 0L
  /** Where the book last came to rest. */
  private var place = 0
  private var run = ""
  /** A book is out whose first pages have not come yet. */
  private var missing = false

  /** A frame with the book in it has been handed over, so the shelf's own cover may go. */
  var seen = false
    private set

  /** When the finger last touched the shelf, to see how long a book takes to start moving. */
  var tapped = 0L

  var calm by book::calm

  /** The [pages] are this reader's from here on, and are closed when the book is back on the shelf. */
  fun take(pages: Pages) {
    this.pages = pages
    fit()
  }

  /** [copy] is the shelf's own picture of the cover. */
  fun lift(open: Out.Open, slot: Slot, copy: Bitmap?) {
    lay(open.layout)
    pictures.lend(copy)
    book.open(slot, layout.leaves, open.leaf)
    place = open.leaf
    missing = true
    begin("opening")
  }

  fun lie(open: Out.Open) {
    finish(whole = false)
    lay(open.layout)
    book.lay(layout.leaves, open.leaf)
    place = open.leaf
  }

  fun fold(slot: Slot) {
    begin("closing")
    book.close(slot)
  }

  fun away() {
    finish(whole = false)
    book.putAway()
    seen = false
    pictures.show(null, 0, 0) // before the pages, which it reads from
    pages?.close()
    pages = null
  }

  fun quit() {
    away()
    pictures.quit()
  }

  fun touch(change: Book.() -> Unit) {
    if (run == "") begin("turning") // a touch while the book opens or closes belongs to that
    book.change()
    tellAll()
  }

  private fun lay(new: Layout) {
    layout = new
    book.mirror = if (new.rightToLeft) 1.0 else -1.0
    book.printed = new.page(Face.Inside) != BLANK
  }

  /** The size of a page depends on the screen and on the book. */
  private fun fit() {
    val pages = pages ?: return
    if (wide == 0) return // no surface yet
    book.room(wide, high, 1 / pages.shape)
    pictures.show(pages, book.pageWide, book.pageTall)
  }

  private fun begin(name: String) {
    run = name
    log.begin(name)
  }

  private fun finish(whole: Boolean) {
    if (run == "") return
    run = ""
    log.end(whole)
  }

  override fun created() {
    painter.created()
    pictures.created()
  }

  override fun resized(width: Int, height: Int) {
    GLES30.glViewport(0, 0, width, height)
    smooth.resized(width, height)
    wide = width
    high = height
    fit()
  }

  override fun draw(nanos: Long): Boolean {
    pictures.want(numbers(book.faces()).map { Want(it) })
    // A page answers the finger in the very first frame. The opening begins with the cover still in its slot.
    val dt = if (before != 0L) min((nanos - before) / 1e9, 0.05) else if (run == "opening") 0.0 else 1 / rate()
    val ready = pictures.ready(numbers(book.urgent()))
    if (ready && missing) {
      missing = false
      Log.i("tsundoku", "pages there ${SystemClock.uptimeMillis() - tapped} ms after the touch")
    }
    val moving = book.advance(dt, nanos / 1e9, ready)
    book.draw(picture)
    smooth.draw { painter.draw(picture, book.mirror < 0, ::texture) }
    if (!moving && run == "turning") finish(whole = true)
    before = if (moving) nanos else 0L
    return moving
  }

  /** The frame is on its way to the screen, so what it shows may now be told. */
  override fun shown() {
    if (book.out && !seen) Log.i("tsundoku", "first frame ${SystemClock.uptimeMillis() - tapped} ms after the touch")
    seen = book.out
    tellAll()
  }

  private fun tellAll() {
    while (true) {
      val news = book.news.removeFirstOrNull() ?: return
      when (news) {
        News.Opened, News.Home -> finish(whole = true)
        is News.Place -> {
          log.turned(abs(news.leaf - place))
          place = news.leaf
        }
        News.Middle -> {}
      }
      tell(news)
    }
  }

  private fun numbers(faces: List<Face>) = faces.map(layout::page).filter { it != BLANK }.distinct()

  private fun texture(face: Face) = if (borrowed(face)) pictures.lent else pictures.texture(layout.page(face))

  /** Where a face starts in its picture, and how much of the width it shows. */
  private fun part(face: Face) = if (borrowed(face)) 0f to 1f else layout.part(face)

  /** The cover wears the shelf's own picture of it, which shows the front alone, also when the scan is the whole jacket. */
  private fun borrowed(face: Face) = face == Face.Cover && pictures.lends(book.small)
}
