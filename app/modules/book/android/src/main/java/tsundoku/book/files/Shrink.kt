package tsundoku.book.files

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Gives row y of a picture as numbers from 0 to 255, in one array for each channel. */
fun interface Rows {
  fun read(y: Int, into: Array<IntArray>)
}

/**
 * Writes a picture at exactly [width] by [height] into [out], one byte a pixel for grey or four for colour. Its first
 * pixel goes to [start], and each row begins [stride] bytes after the one above.
 *
 * Every source pixel counts (Lanczos, three lobes, widened by the scale). Android's own scaling skips pixels, which
 * turns screentone into moire. Works on the stored values rather than on light, so thin black lines stay black.
 */
fun shrink(
  rows: Rows, grey: Boolean, fromWidth: Int, fromHeight: Int, width: Int, height: Int, out: ByteBuffer,
  stride: Int = width * if (grey) 1 else 4, start: Int = 0,
) {
  val planes = if (grey) 1 else 3
  val step = if (grey) 1 else 4
  val line = ByteArray(width * step) { -1 }
  if (fromWidth == width && fromHeight == height) { // the filter would give the same bytes, only later
    val row = Array(planes) { IntArray(width) }
    for (y in 0 until height) {
      rows.read(y, row)
      for (c in 0 until planes) row[c].let { from -> for (x in from.indices) line[x * step + c] = from[x].toByte() }
      out.position(start + y * stride)
      out.put(line)
    }
    return
  }
  val across = Weights(fromWidth, width)
  val down = Weights(fromHeight, height)
  val near = Array(down.taps) { Array(planes) { IntArray(fromWidth) } } // the source rows in reach
  val sum = IntArray(fromWidth)
  var read = 0
  for (y in 0 until height) {
    val top = down.starts[y]
    read = max(read, top)
    while (read < top + down.taps) rows.read(read, near[read++ % down.taps])
    for (c in 0 until planes) {
      sum.fill(1 shl 7)
      for (t in 0 until down.taps) {
        val weight = down.values[y * down.taps + t]
        if (weight != 0) add(near[(top + t) % down.taps][c], weight, sum)
      }
      for (x in sum.indices) sum[x] = sum[x] shr 8
      across(across, sum, line, c, step)
    }
    out.position(start + y * stride)
    out.put(line)
  }
}

/**
 * How much of a cover's width and height shows where its shape isn't the book's. A printed cover runs over the edge too, so losing a
 * little there looks better than strips of paper. One that would lose more than a tenth is shown whole.
 */
fun trimmed(width: Int, height: Int, toWidth: Int, toHeight: Int): Pair<Int, Int> {
  val wide = min(width, (height.toDouble() * toWidth / toHeight).roundToInt())
  val high = min(height, (width.toDouble() * toHeight / toWidth).roundToInt())
  return if (wide * 10L < width * 9L || high * 10L < height * 9L) width to height else wide to high
}

private fun add(row: IntArray, weight: Int, sum: IntArray) {
  for (x in sum.indices) sum[x] += weight * row[x]
}

private fun across(w: Weights, sum: IntArray, line: ByteArray, first: Int, step: Int) {
  val taps = w.taps
  val values = w.values
  var to = first
  for (x in w.starts.indices) {
    val from = w.starts[x]
    val at = x * taps
    var s = 1 shl 19
    for (t in 0 until taps) s += values[at + t] * sum[from + t]
    line[to] = min(255, max(0, s shr 20)).toByte()
    to += step
  }
}

/** For each output pixel, the first source pixel in reach and how much each counts. They add up to 1 shl 14. */
private class Weights(from: Int, to: Int) {
  private val scale = from.toDouble() / to
  private val stretch = max(1.0, scale)
  val taps = min(from, ceil(LOBES * 2 * stretch).toInt() + 1)
  val starts = IntArray(to)
  val values = IntArray(to * taps)

  init {
    val raw = DoubleArray(taps)
    for (i in 0 until to) {
      val centre = (i + 0.5) * scale - 0.5
      starts[i] = floor(centre - LOBES * stretch).toInt().coerceIn(0, from - taps)
      for (t in 0 until taps) raw[t] = lanczos((starts[i] + t - centre) / stretch)
      val total = raw.sum()
      var left = 1 shl 14
      var top = 0
      for (t in 0 until taps) {
        val v = Math.round(raw[t] / total * (1 shl 14)).toInt()
        values[i * taps + t] = v
        left -= v
        if (raw[t] > raw[top]) top = t
      }
      values[i * taps + top] += left // so that flat paper stays exactly as light as it was
    }
  }
}

private const val LOBES = 3

private fun lanczos(x: Double) = if (abs(x) < 1e-9) 1.0 else if (abs(x) >= LOBES) 0.0 else sin(PI * x) * sin(PI * x / LOBES) * LOBES / (PI * PI * x * x)
