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
  val pages = pictures.map(::Place).sortedWith(compareBy({ it.key }, { String(it.entry.raw, Charsets.ISO_8859_1) }))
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
fun startsLikePicture(b: ByteArray): Boolean {
  val head = String(b, 0, minOf(12, b.size), Charsets.ISO_8859_1)
  return listOf("\u00ff\u00d8\u00ff", "\u0089PNG", "GIF8", "BM", "\u00ff\n").any(head::startsWith) ||
    head.startsWith("RIFF") && head.endsWith("WEBP") || head.drop(4).startsWith("ftyp") || head.drop(4).startsWith("JXL ")
}

fun isPicture(name: String): Boolean {
  val parts = name.split('/')
  return extension(parts.last()) in PICTURES && !parts.last().startsWith(".") && "__MACOSX" !in parts
}

private class Place(val entry: Entry) {
  private val parts = partsOf(entry.name)
  val folders = parts.dropLast(1)
  val plain = parts.last().filter { it.isLetterOrDigit() }
  /** Sorts by its characters alone, folder by folder. */
  val key = parts.joinToString("") { keyOf(it) + '\u0000' }
}

private fun extension(file: String) = file.substringAfterLast('.', "").lowercase(Locale.ROOT)

private fun partsOf(name: String): List<String> {
  val parts = name.split('/').filter { it.isNotEmpty() && it != "." }.toMutableList()
  if (parts.isEmpty()) return listOf("")
  if (extension(parts.last()) in PICTURES) parts[parts.size - 1] = parts.last().substringBeforeLast('.')
  // A sigma at the end of a word has a small form of its own, and every system has its own idea of where a word ends.
  return parts.map { Normalizer.normalize(it, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace('ς', 'σ') }
}

private val ITEM = Regex("([0-9]+)(\\.[0-9]+)?|[^0-9]+")

/**
 * A text that sorts the way people count: 2 before 10, 10 before 10.5. Signs come before numbers and those before letters, so all begin with
 * their kind. In a number, how many digits it has comes before the digits, and a dot with more of them after whatever else can follow.
 */
private fun keyOf(name: String) = name.replace(ITEM) {
  val (whole, more) = it.destructured
  if (whole == "") it.value.map { c -> (if (isSign(c)) "\u0001" else "\u0003") + c }.joinToString("")
  else "\u0002" + counted(whole) + if (more == "") "" else "\uffff" + counted(more.drop(1))
}

private fun counted(digits: String) = digits.trimStart('0').let { it.length.toChar() + it }

private fun isSign(c: Char) = c < 'a' || c in '{'..'\u00bf' || c in '\u2000'..'\u303f'
