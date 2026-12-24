package tsundoku.book

import android.graphics.Bitmap
import android.opengl.GLES30
import android.os.SystemClock
import android.util.Log
import tsundoku.book.files.BLANK
import tsundoku.book.files.Volume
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
  private val say: (String) -> Unit,
  private val home: () -> Unit,
) : Scene {
  private val book = Book(dp, slop)
  private val painter = Painter(::part)
  private val smooth = Smooth()
  private val pictures = Pictures(wake)
  private var volume: Volume? = null
  /** Until a book comes, that of a book with one page. */
  private var layout = Layout(listOf(false), rightToLeft = true, shift = false)
  private var asked = BookValue()
  /** The page to remember for what is on show. */
  var page = 0
    private set
  private val picture = Picture()
  private var wide = 0
  private var high = 0
  private var before = 0L
  /** Where the book last came to rest. */
  private var place = 0
  private var run = ""
  /** A book is out whose first pages have not come yet. */
  private var missing = false
  private val after = ArrayList<() -> Unit>()

  /** A frame with the copy of the cover in it has been handed over. */
  var copied = false
    private set

  /** When the finger last touched the shelf, to see how long a book takes to start moving. */
  var tapped = 0L

  fun tune(value: BookValue) {
    val again = volume != null && value.book != "" && (value.rtl != asked.rtl || value.shift != asked.shift || value.go != asked.go)
    asked = value
    book.calm = value.calm
    if (again) {
      page = value.page
      lay()
      book.lay(layout.leaves, layout.turned(page))
    }
  }

  /** The [volume] is this reader's from here on, and is closed when the book is back on the shelf. */
  fun open(volume: Volume, page: Int, slot: Slot, copy: Bitmap?) {
    if (book.away) return volume.close()
    this.volume = volume
    this.page = page
    lay()
    fit()
    pictures.lend(copy)
    book.open(slot, layout.leaves, layout.turned(page))
    place = layout.turned(page)
    missing = true
    begin("opening")
  }

  /** Says which page lies on which side of the paper. */
  private fun lay() {
    val volume = volume ?: return
    layout = Layout(volume.pages.map { it.wide }, asked.rtl, asked.shift)
    book.mirror = if (asked.rtl) 1.0 else -1.0
    book.printed = layout.page(Face.Inside) != BLANK
  }

  /** The size of a page depends on the screen and on the book. */
  private fun fit() {
    val volume = volume ?: return
    if (wide == 0) return // no surface yet
    book.room(wide, high, 1 / volume.shape)
    pictures.show(volume, book.pageWide, book.pageTall)
  }

  fun close() {
    begin("closing")
    book.close()
  }

  fun putAway() {
    book.putAway()
    copied = false
    pictures.show(null, 0, 0) // before the volume, which it reads from
    volume?.close()
    volume = null
  }

  fun quit() {
    putAway()
    pictures.quit()
  }

  fun touch(change: Book.() -> Unit) {
    book.change()
    if (run == "") begin("turning") // a touch while the book opens or closes belongs to that
  }

  private fun begin(name: String) {
    run = name
    log.begin(name)
  }

  private fun finish() {
    run = ""
    log.end()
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
    pictures.want(pages(book.faces()).map { Want(it) })
    val urgent = pages(book.urgent())
    // A page answers the finger in the very first frame. The opening begins with the cover still in its slot.
    val dt = if (before != 0L) min((nanos - before) / 1e9, 0.05) else if (run == "opening") 0.0 else 1 / rate()
    val ready = pictures.ready(urgent)
    if (ready && missing) {
      missing = false
      Log.i("tsundoku", "pages there ${SystemClock.uptimeMillis() - tapped} ms after the touch")
    }
    val moving = book.advance(dt, nanos / 1e9, ready)
    book.draw(picture)
    smooth.draw { painter.draw(picture, book.mirror < 0, ::texture) }
    if (book.away && !copied) after.add {
      copied = true
      Log.i("tsundoku", "first frame ${SystemClock.uptimeMillis() - tapped} ms after the touch")
    }
    while (book.news.isNotEmpty()) when (val news = book.news.removeFirst()) {
      News.Opened -> finish()
      News.Middle -> after.add { say("\"Middle\"") }
      is News.Place -> {
        log.turned(abs(news.leaf - place))
        place = news.leaf
        page = layout.page(news.leaf)
        after.add { say("""{"Turned":{"page":$page}}""") }
      }
      News.Home -> {
        finish()
        after.add(home)
      }
    }
    if (!moving && run == "turning") finish()
    before = if (moving) nanos else 0L
    return moving
  }

  /** The frame is on its way to the screen, so what it shows may now be said. */
  override fun shown() {
    after.forEach { it() }
    after.clear()
  }

  private fun pages(faces: List<Face>) = faces.map(layout::page).filter { it != BLANK }.distinct()

  private fun texture(face: Face) = if (borrowed(face)) pictures.lent else pictures.texture(layout.page(face))

  /** Where a face starts in its picture, and how much of the width it shows. */
  private fun part(face: Face) = if (borrowed(face)) 0f to 1f else layout.part(face)

  /** The cover wears the shelf's own picture of it, which shows the front alone, also when the scan is the whole jacket. */
  private fun borrowed(face: Face) = face == Face.Cover && pictures.lends(book.small)
}
