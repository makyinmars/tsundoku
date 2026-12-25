package tsundoku.book.gl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import android.os.Looper
import tsundoku.book.Egl
import tsundoku.book.Layout
import tsundoku.book.files.BLANK
import tsundoku.book.files.Content
import tsundoku.book.files.decodePage
import tsundoku.book.files.sizeOf
import tsundoku.book.motion.Book
import tsundoku.book.motion.Face
import tsundoku.book.motion.Picture
import tsundoku.book.motion.Slot
import java.io.File
import java.nio.ByteBuffer
import kotlin.system.exitProcess

private const val WIDE = 397
private const val HIGH = 223
private const val TALL = 1.5
private const val FRAME = 1 / 120.0

/** The number of the shelf's own picture of the cover, among those of the pages. */
private const val LENT = -2

/** What a side of a sheet wears: a page, where the side starts in its picture, and how much of the width it shows. */
private class Wear(val page: Int, val start: Float, val width: Float) {
  override fun toString() = "[$page,$start,$width]"
}

private class Moment(val name: String, val picture: Picture, val wear: Map<Face, Wear>) {
  override fun toString() = picture.run {
    val boxes = slabs.map { listOf(it.angle, it.x, it.z, it.from, it.to, it.reach, it.tall, if (it.paper) 1 else 0) }
    val leaves = sheets.map { """{"pose":${it.pose.toList()},"lie":${it.lie.toList()},"page":${it.page},"upper":${wear[it.upper]},"lower":${wear[it.lower]}}""" }
    """{"name":"$name","camera":${camera.toList().chunked(4)},"dim":$dim,"shade":$shade,"shadow":${shadow.toList()},"slabs":$boxes,"sheets":$leaves}"""
  }
}

/** A small book on a small screen, with a clock of its own. Its page 8 is a wide one. */
private class Desk(rightToLeft: Boolean, private val place: Int) {
  private val layout = Layout(List(16) { it == 8 }, rightToLeft, shift = !rightToLeft)
  private val mirror = if (rightToLeft) 1.0 else -1.0
  private val slot = Slot(WIDE * if (rightToLeft) 0.11 else 0.71, HIGH * 0.3, WIDE * 0.13, WIDE * 0.13 * TALL)
  private val book = Book(1.0, 8.0).also {
    it.mirror = mirror
    it.printed = layout.page(Face.Inside) != BLANK
    it.room(WIDE, HIGH, TALL)
  }
  private var now = 100.0

  fun open() = book.open(slot, layout.leaves, place)
  fun close() = book.close { slot }
  fun lay() {
    book.lay(layout.leaves, place)
    go(1)
  }

  fun go(frames: Int) = repeat(frames) {
    now += FRAME
    book.advance(FRAME, now, true)
  }

  /** Spots count in page widths from the spine, towards the pages still to come. */
  private fun x(at: Double) = WIDE / 2 - mirror * at * book.pageWide

  fun tap(at: Double) {
    book.down(x(at), HIGH / 2.0, now)
    book.up(now)
    go(5)
  }

  fun pull(from: Double, to: Double, y: Double) {
    book.down(x(from), y * HIGH, now)
    for (i in 1..24) {
      book.move(x(from + (to - from) * i / 24), y * HIGH, now + FRAME / 2)
      go(1)
    }
  }

  fun shows(name: String): Moment {
    val picture = book.picture()!!
    val faces = picture.sheets.flatMap { listOfNotNull(it.upper, it.lower) }
    return Moment(name, picture, faces.associateWith {
      val (start, width) = layout.part(it)
      if (it == Face.Cover && book.small) Wear(LENT, 0f, 1f) else Wear(layout.page(it), start, width)
    })
  }
}

private fun moments() = buildList {
  Desk(rightToLeft = true, place = 6).run {
    open()
    add(shows("the cover in its slot"))
    go(80)
    add(shows("the cover opens"))
    go(48)
    add(shows("pages fall"))
  }
  Desk(rightToLeft = false, place = 4).run {
    open()
    go(17)
    add(shows("the cover is lifted"))
    go(62)
    add(shows("the cover opens, with a page printed inside"))
  }
  Desk(rightToLeft = false, place = 7).run {
    lay()
    repeat(5) { tap(-0.9) }
    add(shows("five pages on their way back"))
    close()
    go(5)
    add(shows("closing over pages that touch"))
  }
  Desk(rightToLeft = true, place = 3).run {
    lay()
    pull(0.95, 0.1, 0.03)
    close()
    go(3)
    add(shows("closing over a slanted page"))
    go(11)
    add(shows("the cover returns"))
  }
}

/**
 * Draws a few moments of a book with the real [Painter], for the test that keeps the painter on the iPad like it. The argument is a copy of
 * shared/drawn, whose text says how to run this: on an emulator, without the app and without a window.
 */
fun main(args: Array<String>) {
  val folder = File(args[0])
  val moments = moments()
  File(folder, "moments.json").writeText(moments.joinToString(",\n", "[", "]\n"))

  @Suppress("DEPRECATION") Looper.prepareMainLooper() // there is no app to do it
  Egl().attach(SurfaceTexture(false).apply { setDefaultBufferSize(WIDE, HIGH) })
  val painter = Painter()
  val smooth = Smooth()
  smooth.resized(WIDE, HIGH)
  glViewport(0, 0, WIDE, HIGH)
  // Upside down, because OpenGL counts its rows from the bottom. Then the samples of a pixel and the noise are where Metal has them.
  glFrontFace(GL_CW)

  lateinit var pictures: Pictures
  fun draw(m: Moment) {
    val p = m.picture
    val upside = Picture(FloatArray(16) { if (it % 4 == 1) -p.camera[it] else p.camera[it] }, p.dim, p.shade, p.shadow, p.slabs, p.sheets)
    smooth.draw {
      painter.draw(upside) { face ->
        val wear = m.wear.getValue(face)
        val texture = if (wear.page == LENT) pictures.lent else pictures.texture(wear.page)
        glBindTexture(GL_TEXTURE_2D, texture)
        glTexParameterf(GL_TEXTURE_2D, GLES11Ext.GL_TEXTURE_MAX_ANISOTROPY_EXT, 4f) // the emulator can do it, but doesn't say so
        Skin(texture, wear.start, wear.width)
      }
    }
    val rows = ByteBuffer.allocateDirect(WIDE * HIGH * 4)
    glReadPixels(0, 0, WIDE, HIGH, GL_RGBA, GL_UNSIGNED_BYTE, rows)
    check(glGetError() == GL_NO_ERROR)
    val frame = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888)
    frame.isPremultiplied = false // the bytes go into the file as they are
    frame.copyPixelsFromBuffer(rows)
    File(folder, "${m.name}.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }

  val worn = moments.flatMap { m -> m.wear.values.map { it.page } }.filter { it >= 0 }.distinct()
  pictures = Pictures {
    if (pictures.ready(worn)) {
      moments.forEach(::draw)
      exitProcess(0)
    }
  }
  pictures.created()
  pictures.lend(BitmapFactory.decodeFile("$folder/pages/shelf.png"))
  pictures.show {
    val bytes = File(folder, "pages/$it.png").readBytes()
    val size = sizeOf(bytes)!!
    decodePage(Content(bytes, true), size.width, size.height, false)
  }
  pictures.want(worn)
  Looper.loop()
}
