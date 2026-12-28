package tsundoku.book.files

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** The message is a sentence for the reader. */
class NotABook(message: String) : IOException(message)

/** One page can't be read. The rest of the book can. */
class NotAPage(message: String) : IOException(message)

/** One file in the archive. [crc], [packed] and [size] are the archive's claims, not facts. */
class Entry(val name: String, val raw: ByteArray, val method: Int, val locked: Boolean, val crc: Long, val packed: Long, val size: Long, val header: Long)

/** [whole] is false when the data was cut short or its checksum is wrong. What there is may still show. */
class Content(val bytes: ByteArray, val whole: Boolean)

private const val LOCAL = 0x04034b50
private const val CENTRAL = 0x02014b50
private const val END = 0x06054b50
private const val END64 = 0x06064b50
private const val LOCATOR64 = 0x07064b50
private const val DESCRIPTOR = 0x08074b50
private const val FULL = 0xffffffffL
private const val MOST = 96L shl 20 // bytes in one page: far above any real one

/**
 * Reads files out of a ZIP archive, keeping whatever is readable.
 *
 * java.util.zip.ZipFile refuses the whole archive over one bad entry, and what it does with names that are not
 * UTF-8 changes between Android versions. Safe to read from several threads at once.
 */
class Cbz(path: File) : Closeable {
  private val file = RandomAccessFile(path, "r")
  private val length = file.length()

  override fun close() = file.close()

  /** Every file in the archive. A name that comes twice counts once, and the later one wins. */
  fun entries(): List<Entry> {
    refuse()
    val (listed, complete) = directory() ?: Pair(emptyList(), false)
    val found = if (complete) listed else scan().let { if (it.size > listed.size) it else listed }
    val files = found.filter { !it.name.endsWith("/") }.associateBy { it.name }.values
    if (files.isEmpty()) throw NotABook("This file is empty or damaged beyond reading.")
    return files.toList()
  }

  /** The contents of a file, or only about the first [atMost] bytes of them. */
  fun read(entry: Entry, atMost: Long = MOST): Content {
    if (entry.locked) throw NotAPage("locked with a password")
    if (entry.method != 0 && entry.method != 8) throw NotAPage("packed with method ${entry.method}")
    if (entry.header !in 0..length - 30) throw NotAPage("missing from the file")
    val local = at(entry.header, 30)
    if (local.getInt(0) != LOCAL) throw NotAPage("not where the file says it is")
    val from = entry.header + 30 + local.u16(26) + local.u16(28)
    val count = minOf(entry.packed, length - from, atMost)
    if (count < 0) throw NotAPage("missing from the file")
    if (count == MOST) throw NotAPage("too big")
    val packed = bytes(from, count.toInt())
    val out = if (entry.method == 0) packed else inflate(packed, entry.size, atMost)
    return Content(out, checksum(out) == entry.crc)
  }

  private fun refuse() {
    if (length == 0L) throw NotABook("This file is empty.")
    val head = String(bytes(0, minOf(6, length).toInt()), Charsets.ISO_8859_1)
    when {
      head.startsWith("Rar!") -> throw NotABook("This is a RAR archive. Only CBZ and ZIP files open.")
      head.startsWith("7z\u00bc\u00af") -> throw NotABook("This is a 7-Zip archive. Only CBZ and ZIP files open.")
      head.startsWith("%PDF") -> throw NotABook("This is a PDF. Only CBZ and ZIP files open.")
    }
  }

  /** The archive's own list of its files, and whether all of it is there. */
  private fun directory(): Pair<List<Entry>, Boolean>? {
    val from = maxOf(0L, length - 66_600) // the longest comment, and some junk after it
    val tail = at(from, (length - from).toInt())
    for (i in tail.capacity() - 22 downTo 0) {
      if (tail.getInt(i) != END) continue
      var count = tail.u16(i + 10).toLong()
      var size = tail.u32(i + 12)
      var offset = tail.u32(i + 16)
      var stop = from + i
      val locator = if (stop >= 76) at(stop - 20, 20) else null
      if (locator?.getInt(0) == LOCATOR64) {
        val end = listOf(locator.getLong(8), stop - 76).firstOrNull { it in 0..length - 56 && at(it, 4).getInt(0) == END64 }
        if (end != null) {
          val big = at(end, 56)
          count = big.getLong(32)
          size = big.getLong(40)
          offset = big.getLong(48)
          stop = end
        }
      }
      if (size !in 46..MOST) continue
      // Normally it ends right where the end record starts, even if something was glued on in front of the archive.
      val start = listOf(stop - size, offset).firstOrNull { it in 0..length - size && at(it, 4).getInt(0) == CENTRAL } ?: continue
      val list = at(start, size.toInt())
      val found = ArrayList<Entry>()
      var p = 0
      while (p + 46 <= size && list.getInt(p) == CENTRAL && p + 46 + list.u16(p + 28) + list.u16(p + 30) <= size) {
        found += entry(list, p + 8, p + 46, list.u32(p + 42), start - offset)
        p += 46 + list.u16(p + 28) + list.u16(p + 30) + list.u16(p + 32)
      }
      return Pair(found, found.size and 0xffff == (count and 0xffff).toInt())
    }
    return null
  }

  /** Finds files by their own headers, for an archive whose list is missing. */
  private fun scan(): List<Entry> {
    val found = ArrayList<Entry>()
    var p = find(0, LOCAL)
    while (p in 0..length - 30) {
      val fixed = at(p, 30)
      val named = 30 + fixed.u16(26) + fixed.u16(28)
      if (p + named > length) break
      val e = entry(at(p, named), 6, 30, p, 0)
      val data = p + named
      val later = fixed.u16(6) and 8 != 0 && (e.packed == 0L || e.crc == 0L) // what is missing here follows the data
      val packed = if (later && e.packed == 0L) measure(data, e.method) else minOf(e.packed, length - data)
      val sizes = if (later && data + packed + 16 <= length) at(data + packed, 16) else null
      found += if (sizes?.getInt(0) == DESCRIPTOR) {
        Entry(e.name, e.raw, e.method, e.locked, sizes.u32(4), packed, sizes.u32(12), p)
      } else {
        Entry(e.name, e.raw, e.method, e.locked, e.crc, packed, e.size, p)
      }
      p = find(data + packed, LOCAL)
    }
    return found
  }

  /** How long packed data is when only what follows it says so. */
  private fun measure(data: Long, method: Int): Long {
    if (method == 8) {
      val z = Inflater(true)
      try {
        val sink = ByteArray(1 shl 16)
        var p = data
        while (p < length && !z.finished()) {
          val some = bytes(p, minOf(1L shl 16, length - p).toInt())
          p += some.size
          z.setInput(some)
          while (!z.finished() && !z.needsInput()) if (z.inflate(sink) == 0 && z.needsDictionary()) return z.bytesRead
        }
        return z.bytesRead
      } catch (_: DataFormatException) {
        // damaged: take everything up to the next file
      } finally {
        z.end()
      }
    }
    var p = find(data, DESCRIPTOR, LOCAL, CENTRAL)
    while (p in 0..length - 16 && !ends(at(p, 16), p - data)) p = find(p + 4, DESCRIPTOR, LOCAL, CENTRAL)
    return (if (p < 0) length else p) - data
  }

  /** Whether a mark ends the data before it. Its four bytes also turn up in a picture by chance. */
  private fun ends(mark: ByteBuffer, count: Long) = when (mark.getInt(0)) {
    DESCRIPTOR -> mark.u32(8) == count
    LOCAL -> mark.u16(8) < 100 // how the next file is packed: no such number is higher
    else -> mark.u16(10) < 100
  }

  /** Reads the part of a header that both kinds share: flags, method, time, checksum, sizes, name, extras. */
  private fun entry(b: ByteBuffer, fields: Int, name: Int, header: Long, shift: Long): Entry {
    val flags = b.u16(fields)
    var packed = b.u32(fields + 12)
    var size = b.u32(fields + 16)
    var place = header
    val raw = b.cut(name, b.u16(fields + 20))
    var unicode: String? = null
    var p = name + raw.size
    val stop = p + b.u16(fields + 22)
    while (p + 4 <= stop) {
      var v = p + 4
      val end = v + b.u16(p + 2)
      if (end > stop) break
      if (b.u16(p) == 1) {
        if (size == FULL && v + 8 <= end) size = b.u64(v).also { v += 8 }
        if (packed == FULL && v + 8 <= end) packed = b.u64(v).also { v += 8 }
        if (place == FULL && v + 8 <= end) place = b.u64(v)
      }
      if (b.u16(p) == 0x7075 && v + 5 <= end && b.u32(v + 1) == checksum(raw)) unicode = text(b.cut(v + 5, end - v - 5), "UTF-8")
      p = end
    }
    // If a piece is missing or doubled further on, the list has moved, and this file still lies where the list says.
    if (shift != 0L && isLocal(place + shift)) place += shift
    return Entry(nameOf(raw, unicode), raw, b.u16(fields + 2), flags and 0x2041 != 0, b.u32(fields + 8), packed, size, place)
  }

  private fun isLocal(place: Long) = place in 0..length - 30 && at(place, 4).getInt(0) == LOCAL

  /** Unpacks as far as the data is good. Over [ones] instead of zeros it is only the second look at a damaged file. */
  private fun inflate(packed: ByteArray, claimed: Long, atMost: Long, ones: Boolean = false): ByteArray {
    val z = Inflater(true)
    try {
      z.setInput(packed)
      var out = ByteArray(claimed.coerceIn(1024, minOf(MOST, maxOf(atMost, 1024L), packed.size * 1040L + 1024)).toInt())
      var n = 0
      while (true) {
        if (n == out.size) {
          if (n >= MOST) throw NotAPage("too big")
          if (n >= atMost) return out
          out = out.copyOf(minOf(MOST, n * 2L).toInt())
        }
        val end = minOf(n + (1 shl 15), out.size)
        if (ones) out.fill(1, n, end)
        val got = try { z.inflate(out, n, end - n) } catch (_: DataFormatException) {
          // Before Android 15 a step that fails doesn't say how much it wrote. Only what it wrote is the same over zeros and over ones.
          if (ones) return out
          val again = inflate(packed, claimed, atMost, true)
          while (n < end && out[n] == again[n]) n++
          return out.copyOf(n)
        }
        n += got
        if (got == 0 || z.finished()) return if (n == out.size) out else out.copyOf(n)
      }
    } finally {
      z.end()
    }
  }

  private fun find(from: Long, vararg signatures: Int): Long {
    var base = from
    while (base + 4 <= length) {
      val n = minOf(1L shl 16, length - base).toInt()
      val b = at(base, n)
      for (i in 0..n - 4) if (b.get(i) == 0x50.toByte() && b.getInt(i) in signatures) return base + i
      base += n - 3
    }
    return -1
  }

  private fun bytes(from: Long, count: Int): ByteArray {
    val out = ByteArray(count)
    synchronized(file) {
      file.seek(from)
      file.readFully(out)
    }
    return out
  }

  private fun at(from: Long, count: Int) = ByteBuffer.wrap(bytes(from, count)).order(ByteOrder.LITTLE_ENDIAN)
}

private fun ByteBuffer.u16(at: Int) = getShort(at).toInt() and 0xffff
private fun ByteBuffer.u32(at: Int) = getInt(at).toLong() and FULL
private fun ByteBuffer.u64(at: Int) = getLong(at).let { if (it < 0) Long.MAX_VALUE else it }
private fun ByteBuffer.cut(from: Int, count: Int) = array().copyOfRange(from, from + count)
private fun checksum(b: ByteArray) = CRC32().apply { update(b) }.value

/** Null if the bytes don't fit the character set, or if nobody knows it. */
fun text(raw: ByteArray, charset: String): String? = try {
  Charset.forName(charset).newDecoder().decode(ByteBuffer.wrap(raw)).toString()
} catch (_: CharacterCodingException) {
  null
} catch (_: IllegalArgumentException) {
  null
}

/** Old archives don't say how names are written. Japanese Windows used Shift-JIS, everybody else code page 437. */
private fun nameOf(raw: ByteArray, unicode: String?): String {
  val name = unicode ?: text(raw, "UTF-8") ?: text(raw, "windows-31j")
    ?: raw.joinToString("") { b -> (if (b < 0) CP437[b + 128] else b.toInt().toChar()).toString() }
  return name.replace('\\', '/') // only now: a backslash is also the second byte of some Shift-JIS characters
}

private const val CP437 =
  "ÇüéâäàåçêëèïîìÄÅÉæÆôöòûùÿÖÜ¢£¥₧ƒáíóúñÑªº¿⌐¬½¼¡«»░▒▓│┤╡╢╖╕╣║╗╝╜╛┐└┴┬├─┼╞╟╚╔╩╦╠═╬╧╨╤╥╙╘╒╓╫╪┘┌█▄▌▐▀αßΓπΣσµτΦΘΩδ∞φε∩≡±≥≤⌠⌡÷≈°∙·√ⁿ²■\u00a0"
