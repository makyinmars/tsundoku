package tsundoku.book

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.opengl.GLES30
import android.os.SystemClock
import android.util.Log
import tsundoku.book.gl.Painter
import tsundoku.book.gl.Pictures
import tsundoku.book.gl.Smooth
import tsundoku.book.motion.Book
import tsundoku.book.motion.Face
import tsundoku.book.motion.News
import tsundoku.book.motion.Pace
import tsundoku.book.motion.Paper
import tsundoku.book.motion.Picture
import tsundoku.book.motion.Slot
import kotlin.math.min

private val PAPERS = listOf(Paper(lag = 0.06, rest = 0.55, twist = 0.4), Paper(), Paper(lag = 0.025, rest = 0.15, twist = 0.1))
private val PACES = listOf(Pace(), Pace(hold = 0.5), Pace(hold = 0.5, slow = 0.7), Pace(slow = 6.0))

/** PROTOTYPE for gate 3: the book, its pictures and the frame log. Everything here runs on the UI thread. */
class Reader(
  assets: AssetManager,
  private val log: FrameLog,
  /** How often the screen refreshes, in Hz. Some screens slow down at rest, so ask while something moves. */
  private val rate: () -> Double,
  wake: () -> Unit,
  private val say: (String) -> Unit,
  private val home: () -> Unit,
) : Scene {
  private val book = Book()
  private val painter = Painter()
  private val smooth = Smooth()
  private val pictures = Pictures(assets, wake)
  private val picture = Picture()
  private var before = 0L
  private var cover = ""
  private var run = ""
  private val after = ArrayList<() -> Unit>()

  /** A frame with the copy of the cover in it has been handed over. */
  var copied = false
    private set

  /** When the finger last touched the shelf, to see how long a book takes to start moving. */
  var tapped = 0L

  fun tune(value: BookValue) {
    book.paper = PAPERS[value.paper]
    book.pace = PACES[value.pace]
  }

  fun open(value: BookValue, slot: Slot, copy: Bitmap?, slop: Double) {
    if (book.away) return
    cover = "proto/cover-%02d.jpg".format(value.book)
    pictures.lend(copy)
    book.slop = slop
    book.open(slot, LEAVES, value.place)
    begin("opening")
  }

  fun close() {
    begin("closing")
    book.close()
  }

  fun putAway() {
    book.putAway()
    copied = false
  }

  fun touch(change: Book.() -> Unit) {
    book.change()
    begin("turning")
  }

  private fun begin(name: String) {
    if (run == "opening" && name == "turning") return
    if (run != name) finish()
    run = name
    log.begin()
  }

  private fun finish() {
    log.end(run, rate())?.let {
      Log.i("tsundoku", it)
      after.add { say("""{"Frames":{"text":"$it"}}""") }
    }
    run = ""
  }

  override fun created() {
    painter.created()
    pictures.created()
  }

  override fun resized(width: Int, height: Int) {
    GLES30.glViewport(0, 0, width, height)
    smooth.resized(width, height)
    book.room(width, height, 1.5)
    pictures.size(book.pageWide, book.pageTall)
  }

  override fun draw(nanos: Long): Boolean {
    pictures.want(book.faces().mapNotNull(::name))
    val urgent = book.urgent().mapNotNull(::name)
    // A page answers the finger in the very first frame. The opening begins with the cover still in its slot.
    val dt = if (before != 0L) min((nanos - before) / 1e9, 0.05) else if (run == "opening") 0.0 else 1 / rate()
    val moving = book.advance(dt, nanos / 1e9, pictures.ready(urgent))
    book.draw(picture)
    smooth.draw { painter.draw(picture, book.mirror < 0, ::texture) }
    if (book.away && !copied) after.add {
      copied = true
      Log.i("tsundoku", "first frame ${SystemClock.uptimeMillis() - tapped} ms after the touch")
    }
    while (book.news.isNotEmpty()) when (val news = book.news.removeFirst()) {
      News.Opened -> finish()
      News.Middle -> after.add { say("\"Middle\"") }
      is News.Place -> after.add { say("""{"Turned":{"place":${news.leaf}}}""") }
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

  private fun name(face: Face): String? = when (face) {
    Face.Cover -> cover
    Face.Inside -> null
    is Face.Page -> "proto/page-%02d.jpg".format(face.index)
  }

  private fun texture(face: Face) = if (face == Face.Cover) pictures.cover(cover, book.small) else pictures.texture(name(face))

  private companion object {
    const val LEAVES = 24
  }
}
