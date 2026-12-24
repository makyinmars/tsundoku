package tsundoku.book.files

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Size
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A picture ready to upload: rows from the top with no gaps, one byte a pixel for grey or four for colour. */
class Pixels(val width: Int, val height: Int, val grey: Boolean, val bytes: ByteBuffer)

private const val PAPER = 255
private const val MISSING = 208 // the part of a cut-off picture that never came
private const val MOST_PIXELS = 60_000_000L

/** The DC1. Its screen shows only greys, and nobody says how it mixes them. So the app does, which also saves two of three colours. */
private val GREY_SCREEN = Build.DEVICE == "jagar"

private class Enough : RuntimeException(null, null, false, false)

/** A picture's upright size, read from its first bytes without decoding it. Null if this device can't read it. */
fun sizeOf(data: ByteBuffer): Size? {
  var size: Size? = null
  try {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(data)) { _, info, _ ->
      size = info.size
      throw Enough()
    }
  } catch (_: Enough) {
  } catch (_: IOException) {
  }
  return size
}

/**
 * Decodes a page to exactly [width] by [height], with paper around it where its shape differs. A [cover] is trimmed instead.
 *
 * [quick] trades clean screentone for speed, for pages that only fly past.
 */
fun decodePage(page: Content, width: Int, height: Int, quick: Boolean, cover: Boolean): Pixels {
  var cut = !page.whole
  var fit = Size(width, height)
  val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(page.bytes, 0, page.length))) { decoder, info, _ ->
    val from = info.size
    if (from.width.toLong() * from.height > MOST_PIXELS) throw NotAPage("too big")
    fit = fitted(from, width, height)
    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    decoder.isDecodeAsAlphaMaskEnabled = true // keeps a grey file at one byte a pixel
    decoder.setOnPartialImageListener { cut = true; true }
    if (quick) {
      decoder.setTargetSize(fit.width, fit.height)
    } else if (info.mimeType == "image/jpeg") {
      // Only JPEG halves cleanly while decoding, and only with room to spare for the real scaling after it.
      var sample = 1
      while (from.width >= fit.width * sample * 5 / 2) sample *= 2
      decoder.setTargetSampleSize(sample)
    }
  }
  val shown = if (cover) middle(bitmap, width, height) else bitmap
  try {
    return place(shown, if (cover) fitted(Size(shown.width, shown.height), width, height) else fit, width, height, cut)
  } finally {
    shown.recycle()
    bitmap.recycle()
  }
}

private fun middle(of: Bitmap, width: Int, height: Int): Bitmap {
  val (wide, high) = trimmed(of.width, of.height, width, height)
  return Bitmap.createBitmap(of, (of.width - wide) / 2, (of.height - high) / 2, wide, high)
}

/** The largest size of the same shape that fits. A shape that is nearly right fills the page instead of leaving slivers. */
private fun fitted(from: Size, width: Int, height: Int): Size {
  val stretch = from.width.toDouble() * height / (from.height.toDouble() * width)
  return when {
    abs(stretch - 1) < 0.03 -> Size(width, height)
    stretch > 1 -> Size(width, max(1, (height / stretch).roundToInt()))
    else -> Size(max(1, (width * stretch).roundToInt()), height)
  }
}

private fun place(bitmap: Bitmap, fit: Size, width: Int, height: Int, cut: Boolean): Pixels {
  val line = IntArray(bitmap.width)
  fun row(y: Int) = bitmap.getPixels(line, 0, bitmap.width, 0, y, bitmap.width, 1)
  val mask = bitmap.config == Bitmap.Config.ALPHA_8
  val clear = !mask && bitmap.hasAlpha()
  val plain = mask || (0 until bitmap.height step 16).all { y -> row(y); line.all(::isGrey) }
  val grey = plain || GREY_SCREEN
  var end = bitmap.height
  if (cut) while (end > 0) { // rows that never came are all zero
    row(end - 1)
    if (line.any { if (mask) it != 0 else it and 0xffffff != 0 }) break
    end--
  }
  val rows = Rows { y, into ->
    row(y)
    if (y >= end) into.forEach { it.fill(MISSING) }
    else for (c in into.indices) {
      val shift = if (mask) 24 else if (grey) 8 else 16 - 8 * c
      val plane = into[c]
      if (grey && !plain) for (x in line.indices) plane[x] = brightness(line[x])
      else for (x in line.indices) plane[x] = line[x] ushr shift and 255
      if (clear) for (x in line.indices) (line[x] ushr 24).let { a -> plane[x] = (plane[x] * a + PAPER * (255 - a)) / 255 }
    }
  }
  val step = if (grey) 1 else 4
  val out = ByteBuffer.allocateDirect(width * height * step)
  if (fit.width != width || fit.height != height) ByteArray(width * step) { PAPER.toByte() }.let { blank -> repeat(height) { out.put(blank) } }
  shrink(rows, grey, bitmap.width, bitmap.height, fit.width, fit.height, out, width * step, ((height - fit.height) / 2 * width + (width - fit.width) / 2) * step)
  out.clear()
  return Pixels(width, height, grey, out)
}

/** The weights a JPEG itself uses for its brightness. */
private fun brightness(p: Int) = (77 * (p shr 16 and 255) + 150 * (p shr 8 and 255) + 29 * (p and 255) + 128) shr 8

/** Colour noise from a lossy grey picture doesn't count as colour. */
private fun isGrey(p: Int): Boolean {
  val r = p shr 16 and 255
  val g = p shr 8 and 255
  val b = p and 255
  return max(r, max(g, b)) - min(r, min(g, b)) <= 10
}

/** What a page that can't be read looks like: paper with a sentence on it. */
fun brokenPage(width: Int, height: Int, page: Int, why: String): Pixels {
  val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
  val canvas = Canvas(bitmap)
  canvas.drawColor(Color.WHITE)
  val edge = width / 40f
  val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = max(2f, width / 300f); color = Color.GRAY }
  canvas.drawRect(edge, edge, width - edge, height - edge, line)
  val pen = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = width / 20f; color = Color.DKGRAY }
  val text = "Page ${page + 1} can't be shown.\n$why"
  val block = StaticLayout.Builder.obtain(text, 0, text.length, pen, width * 3 / 4).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
  canvas.translate(width / 8f, (height - block.height) / 2f)
  block.draw(canvas)
  return place(bitmap, Size(width, height), width, height, false).also { bitmap.recycle() }
}
