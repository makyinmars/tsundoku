package tsundoku.book.files

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

private val PICTURES = setOf("jpg", "jpeg", "jpe", "jfif", "png", "webp", "gif", "bmp", "avif", "heic", "heif", "jxl")
private val COVER = Regex("(front)?cover(0*1|a)?|front|folder|表紙")

/**
 * Pictures in reading order, cover first. [front] is where ComicInfo says the cover is, counted before it moves.
 * A front of 0 says nothing, because tools write it by default.
 */
fun inOrder(pictures: List<Entry>, front: Int? = null): List<Entry> {
  val pages = pictures.map(::Place).sorted()
  if (pages.isEmpty()) return emptyList()
  // A file called "cover" sorts after the numbers, but only the one beside or above the first page is the book's.
  val home = pages[0].folders
  val cover = front?.takeIf { it > 0 }?.let(pages::getOrNull) ?: pages.firstOrNull { COVER.matches(it.plain) && home.take(it.folders.size) == it.folders } ?: pages[0]
  return (listOf(cover) + (pages - cover)).map { it.entry }
}

/** The same pages give the same id, whatever the file is called and however it was packed. */
fun idOf(pages: List<Entry>): String {
  val sha = MessageDigest.getInstance("SHA-256")
  pages.map { "%08x %d\n".format(Locale.ROOT, it.crc, it.size) }.sorted().forEach { sha.update(it.toByteArray()) }
  return sha.digest().take(16).joinToString("") { "%02x".format(Locale.ROOT, it) }
}

/** Whether bytes start like a picture, for archives whose files have no extension. */
fun startsLikePicture(b: ByteArray, length: Int): Boolean {
  val head = String(b, 0, minOf(12, length), Charsets.ISO_8859_1)
  return listOf("\u00ff\u00d8\u00ff", "\u0089PNG", "GIF8", "BM", "\u00ff\n").any(head::startsWith) ||
    head.startsWith("RIFF") && head.endsWith("WEBP") || head.drop(4).startsWith("ftyp") || head.drop(4).startsWith("JXL ")
}

fun isPicture(name: String): Boolean {
  val parts = name.split('/')
  return extension(parts.last()) in PICTURES && !parts.last().startsWith(".") && "__MACOSX" !in parts
}

/** Whether [a] comes before [b] (below zero) the way people count: 2 before 10, 10 before 10.5, folders one at a time. */
fun compareNames(a: String, b: String): Int = compare(partsOf(a), partsOf(b))

private class Place(val entry: Entry) : Comparable<Place> {
  val parts = partsOf(entry.name)
  val folders get() = parts.dropLast(1)
  val plain = parts.last().filter { it.isLetterOrDigit() }

  override fun compareTo(other: Place): Int {
    val order = compare(parts, other.parts)
    return if (order != 0) order else compareBytes(entry.raw, other.entry.raw)
  }
}

private fun extension(file: String) = file.substringAfterLast('.', "").lowercase(Locale.ROOT)

private fun partsOf(name: String): List<String> {
  val parts = name.split('/').filter { it.isNotEmpty() && it != "." }.toMutableList()
  if (parts.isEmpty()) return listOf("")
  if (extension(parts.last()) in PICTURES) parts[parts.size - 1] = parts.last().substringBeforeLast('.')
  return parts.map { Normalizer.normalize(it, Normalizer.Form.NFKC).lowercase(Locale.ROOT) }
}

private fun compare(a: List<String>, b: List<String>): Int {
  for (i in 0 until minOf(a.size, b.size)) compareParts(a[i], b[i]).let { if (it != 0) return it }
  return a.size.compareTo(b.size)
}

private fun compareParts(a: String, b: String): Int {
  var i = 0
  var j = 0
  while (i < a.length && j < b.length) {
    if (kind(a[i]) == 1 && kind(b[j]) == 1) {
      // A whole number, then maybe a dot and more digits: 10 < 10.5 < 11. No dot comes first.
      for (part in 0..1) {
        val m = digits(a, i)
        val n = digits(b, j)
        val x = a.substring(i, m).trimStart('0')
        val y = b.substring(j, n).trimStart('0')
        val order = if (x.length != y.length) x.length.compareTo(y.length) else x.compareTo(y)
        if (order != 0) return order
        i = m
        j = n
        if (part == 1) break
        val more = isPoint(a, i)
        if (more != isPoint(b, j)) return if (more) 1 else -1
        if (!more) break
        i++
        j++
      }
    } else {
      val order = if (kind(a[i]) != kind(b[j])) kind(a[i]).compareTo(kind(b[j])) else a[i].compareTo(b[j])
      if (order != 0) return order
      i++
      j++
    }
  }
  return (a.length - i).compareTo(b.length - j)
}

/** 0 for punctuation, 1 for a digit, 2 for a letter: the order they sort in. */
private fun kind(c: Char) = when {
  c in '0'..'9' -> 1
  c < 'a' || c in '{'..'\u00bf' || c in '\u2000'..'\u303f' -> 0
  else -> 2
}

private fun digits(s: String, from: Int): Int {
  var i = from
  while (i < s.length && kind(s[i]) == 1) i++
  return i
}

private fun isPoint(s: String, at: Int) = at + 1 < s.length && s[at] == '.' && kind(s[at + 1]) == 1

private fun compareBytes(a: ByteArray, b: ByteArray): Int {
  for (i in 0 until minOf(a.size, b.size)) (a[i].toInt() and 255).compareTo(b[i].toInt() and 255).let { if (it != 0) return it }
  return a.size.compareTo(b.size)
}
