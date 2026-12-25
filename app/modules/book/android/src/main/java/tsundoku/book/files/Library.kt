package tsundoku.book.files

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.util.Size
import androidx.core.util.AtomicFile
import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.util.UUID
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val SPARE = 50L shl 20
private const val HEAD = 1L shl 16

/** A page of an imported book. A size of nothing means it couldn't be read at import. */
class Page(val entry: Entry, val size: Size?) {
  val wide get() = size != null && size.width > size.height
}

/** The pages of an open book, the cover first. Safe to read from several threads. */
interface Pages : Closeable {
  /** Which ones are twice as wide as a leaf, or null if the book can't be read. Then it has a cover and one page that says so. */
  val wide: List<Boolean>?

  /** Width over height of an ordinary page. Every leaf and the cover on the shelf get this shape. */
  val shape: Double

  /** Always gives a picture: a page that can't be read becomes one that says so. A wide page is two leaves wide. */
  fun page(index: Int, leafWidth: Int, leafHeight: Int): Pixels
}

private class Volume(val pages: List<Page>, private val cbz: Cbz) : Pages {
  override val wide = pages.map { it.wide }

  override val shape: Double = run {
    val some = pages.filter { !it.wide }.ifEmpty { pages }
    val shapes = some.mapNotNull { p -> p.size?.let { it.width.toDouble() / it.height / if (p.wide) 2 else 1 } }.sorted()
    (if (shapes.isEmpty()) 2.0 / 3 else shapes[shapes.size / 2]).coerceIn(0.5, 1.0)
  }

  override fun page(index: Int, leafWidth: Int, leafHeight: Int): Pixels {
    val page = pages[index]
    val width = if (page.wide) leafWidth * 2 else leafWidth
    val why = try {
      return decodePage(cbz.read(page.entry), width, leafHeight, cover = index == 0)
    } catch (e: NotAPage) {
      "It is ${e.message}."
    } catch (_: OutOfMemoryError) {
      "The picture is too big."
    } catch (e: Exception) { // whatever a tablet's own decoders come up with, the book goes on
      Log.w("tsundoku", "page ${index + 1}", e)
      "The picture is damaged, or of a kind that Android can't read."
    }
    return notice(width, leafHeight, "Page ${index + 1} can't be shown.\n$why")
  }

  /** Whether every page is there to its last byte. This reads all of the file. */
  fun whole() = pages.all { try { cbz.read(it.entry).whole } catch (_: IOException) { false } }

  override fun close() = cbz.close()
}

/** A book whose files are gone or damaged. The cover from the shelf may still be there. */
private class Lost(cover: File) : Pages {
  private val cover = try { cover.readBytes() } catch (_: IOException) { ByteArray(0) }
  override val wide = null
  override val shape = sizeOf(this.cover)?.let { it.width.toDouble() / it.height } ?: (2.0 / 3)

  override fun page(index: Int, leafWidth: Int, leafHeight: Int): Pixels {
    if (index == 0) try {
      return decodePage(Content(cover, true), leafWidth, leafHeight, cover = true)
    } catch (e: Exception) {
      Log.w("tsundoku", "The cover can't be read either", e)
    }
    return notice(leafWidth, leafHeight, "This book can't be opened. Its file is missing or damaged.\nAdd the file again to read on where you stopped.")
  }

  override fun close() {}
}

/**
 * The imported books, one folder for each:
 *
 *     books/<id>/book.cbz    our copy
 *     books/<id>/book.json   its pages in reading order, so a later change to the sorting can't move a saved place
 *     books/<id>/cover.png   the cover at shelf size
 *
 * Beside them lies library.json, which is Blood's: what is on the shelf, and the place in each book.
 * Kept out of Android's backup, which gives up on the whole app above 25 MB.
 */
class Library private constructor(private val context: Context) {
  private val shelf = AtomicFile(File(context.noBackupFilesDir, "library.json"))
  private val home = File(context.noBackupFilesDir, "books").apply {
    mkdirs()
    tidy(this)
  }

  /** What the cover paths start from: "file:///…/books/". */
  val root = "${Uri.fromFile(home)}/"

  /** What Blood saved last, or "" if it never did. Any other trouble is thrown, so that nobody saves over a file that is only unreadable now. */
  @Synchronized fun load(): String = try {
    shelf.readFully().decodeToString()
  } catch (missing: FileNotFoundException) {
    if (shelf.baseFile.exists()) throw missing
    ""
  }

  /** Replaces the file in one step, so a kill at any moment leaves the old one or the new one. */
  @Synchronized fun save(text: String) {
    val file = shelf.startWrite()
    try {
      file.write(text.toByteArray())
    } catch (e: IOException) {
      shelf.failWrite(file)
      throw e
    }
    shelf.finishWrite(file)
    settle(shelf.baseFile.parentFile!!)
  }

  /** Copies a book in and says what the shelf needs to know about it. One that is already here stays as it was, unless only the new copy is whole. */
  fun add(from: Uri, coverWidth: Int): JSONObject {
    val (name, size) = about(from)
    val work = File(home, ".${UUID.randomUUID()}").apply { mkdirs() }
    try {
      val file = File(work, "book.cbz")
      copy(from, size, file)
      val id = Cbz(file).use { describe(it, name, work, coverWidth) }
      synchronized(this) {
        val place = folder(id)
        return summary(place)?.takeIf { whole(place) || !whole(work) } ?: run {
          replace(place, work) // what is there can't be read, or not all of it
          settle(home)
          summary(place)!!
        }
      }
    } catch (e: NotABook) {
      throw NotABook("$name: ${e.message}")
    } finally {
      work.deleteRecursively()
    }
  }

  /** The books on the disk that aren't in Blood's [text], or not with the cover they have now: the app ended before it was saved with them. */
  fun found(text: String): JSONArray {
    val said = text.split("\"id\":\"").associateBy { it.substringBefore('"') } // what it says about each book, the id first
    return JSONArray(home.listFiles { f -> !f.name.startsWith(".") && cover(f) !in said[f.name].orEmpty() }.orEmpty().mapNotNull(::summary))
  }

  /** The folder goes out of sight in one step first, so a kill halfway can't bring half a book back. */
  fun remove(id: String) {
    val gone = File(home, ".${UUID.randomUUID()}")
    synchronized(this) { folder(id).renameTo(gone) }
    gone.deleteRecursively()
  }

  /** Always gives a book, so nobody waits for one in vain. */
  fun open(id: String): Pages {
    val folder = File(home, id)
    return try {
      volume(folder)
    } catch (e: Exception) {
      Log.w("tsundoku", "The book can't be opened", e)
      Lost(File(folder, "cover.png"))
    }
  }

  private fun volume(folder: File, json: JSONObject = json(folder)): Volume {
    val rows = json.getJSONArray("pages")
    if (rows.length() == 0) throw JSONException("no pages") // damaged: an import never leaves such a book
    val pages = List(rows.length()) {
      val r = rows.getJSONArray(it)
      val entry = Entry("", ByteArray(0), r.getInt(1), r.getInt(2) == 1, r.getLong(3), r.getLong(4), r.getLong(5), r.getLong(0))
      Page(entry, Size(r.getInt(6), r.getInt(7)).takeIf { size -> size.width > 0 })
    }
    return Volume(pages, Cbz(File(folder, "book.cbz")))
  }

  private fun json(folder: File) = JSONObject(File(folder, "book.json").readText())

  private fun whole(folder: File) = volume(folder).use { it.whole() }

  private fun folder(id: String): File {
    require(id.length == 32 && id.all { it in "0123456789abcdef" }) { "Not a book id: $id" }
    return File(home, id)
  }

  /** What the shelf needs to know. Null if there is no readable book in the folder. No value of a wrong kind may get out: Blood would read none of the found books. */
  private fun summary(folder: File): JSONObject? = try {
    json(folder).run {
      volume(folder, this).close()
      JSONObject()
        .put("id", folder.name)
        .put("title", getString("title"))
        .put("rtl", getBoolean("rtl"))
        .put("cover_width", getInt("cover_width"))
        .put("cover_height", getInt("cover_height"))
        .put("pages", getJSONArray("pages").length())
        .put("cover", cover(folder))
    }
  } catch (_: IOException) {
    null
  } catch (_: JSONException) {
    null
  }

  /** The cover's address in the books folder. It is another one once a good copy has brought a new cover. */
  private fun cover(folder: File) = "${folder.name}/cover.png?${File(folder, "cover.png").lastModified()}"

  /** A file's own name and its size, as far as the app that has it will say. */
  private fun about(from: Uri): Pair<String, Long> {
    val told = try {
      context.contentResolver.query(from, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst()) Pair(it.getString(0), it.getLong(1)) else null
      }
    } catch (_: SecurityException) {
      null
    }
    return Pair(told?.first ?: from.lastPathSegment.orEmpty().substringAfterLast('/'), told?.second ?: 0)
  }

  private fun copy(from: Uri, size: Long, to: File) {
    if (size + SPARE > home.usableSpace) throw NotABook("There isn't enough free space for this book. It needs ${(size shr 20) + 1} MB.")
    try {
      val source = context.contentResolver.openInputStream(from) ?: throw NotABook("This file can't be opened.")
      source.use { input -> write(to) { input.copyTo(it, 1 shl 18) } }
    } catch (e: SecurityException) {
      throw NotABook("Android no longer lets this app read that file. Pick it again.")
    } catch (e: NotABook) {
      throw e
    } catch (e: IOException) {
      throw NotABook(if (home.usableSpace < SPARE) "There isn't enough free space for this book." else "This file can't be copied. It may have moved.")
    }
  }

  /** Writes book.json and cover.png next to the copy. Returns the book's id. */
  private fun describe(cbz: Cbz, name: String, folder: File, coverWidth: Int): String {
    val entries = cbz.entries()
    val info = entries.firstOrNull { it.name.substringAfterLast('/').equals("ComicInfo.xml", true) }?.let {
      try { comicInfo(cbz.read(it).bytes) } catch (_: NotAPage) { null }
    }
    val pictures = entries.filter { isPicture(it.name) }.ifEmpty { entries.filter { looksLikePicture(cbz, it) } }
    val pages = inOrder(pictures, info?.front).map { Page(it, measure(cbz, it)) }
    if (pages.isEmpty()) throw NotABook(if (entries.any { it.name.endsWith(".cbz", true) }) "This file holds other books. Unpack it first." else "There are no pictures in this file.")
    val rtl = info?.rightToLeft ?: true
    val coverHeight = save(Volume(pages, cbz), rtl, coverWidth, File(folder, "cover.png"))
    val id = idOf(pages.map { it.entry })
    val about = JSONObject()
      .put("id", id)
      .put("title", info?.title ?: titleOf(name))
      .put("rtl", rtl)
      .put("cover_width", coverWidth)
      .put("cover_height", coverHeight)
      .put("pages", JSONArray(pages.map { p ->
        val e = p.entry
        JSONArray(listOf(e.header, e.method, if (e.locked) 1 else 0, e.crc, e.packed, e.size, p.size?.width ?: 0, p.size?.height ?: 0))
      }))
    write(File(folder, "book.json")) { it.write(about.toString().toByteArray()) }
    return id
  }

  private fun looksLikePicture(cbz: Cbz, entry: Entry) =
    try { startsLikePicture(cbz.read(entry, 32).bytes) } catch (_: NotAPage) { false }

  /** The start of a file is nearly always enough to know a picture's size. */
  private fun measure(cbz: Cbz, entry: Entry): Size? = try {
    sizeOf(cbz.read(entry, HEAD).bytes) ?: if (entry.size > HEAD) sizeOf(cbz.read(entry).bytes) else null
  } catch (_: NotAPage) {
    null
  }

  /** Returns the cover's height. The front of a wide cover is the half that lies on the left in a right-to-left book. */
  private fun save(book: Volume, rtl: Boolean, width: Int, to: File): Int {
    val height = (width / book.shape).roundToInt()
    val pixels = book.page(0, width, height)
    val left = if (book.pages[0].wide && !rtl) width else 0
    val colors = IntArray(width * height) { i ->
      val at = i / width * pixels.width + left + i % width
      if (pixels.grey) (pixels.bytes.get(at).toInt() and 255) * 0x10101 or (255 shl 24)
      else pixels.bytes.getInt(at * 4).let { rgba -> (rgba ushr 8) or (255 shl 24) } // big-endian buffer: R G B A
    }
    val bitmap = Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
    write(to) { if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("The cover can't be written") }
    bitmap.recycle()
    return height
  }

  /** Doesn't return before the bytes are really on the disk, so a finished import can't lose them to a flat battery. */
  private fun write(to: File, fill: (FileOutputStream) -> Unit) = FileOutputStream(to).use {
    fill(it)
    it.fd.sync()
  }

  /** New names in a folder last once the folder is on the disk too. By itself that takes up to a minute. */
  private fun settle(folder: File) = FileChannel.open(folder.toPath()).use { it.force(true) }

  companion object {
    @SuppressLint("StaticFieldLeak") // it holds the application, which lives as long
    private var only: Library? = null

    /** There is one, because making it clears away unfinished imports. */
    @Synchronized
    fun of(context: Context): Library = only ?: Library(context.applicationContext).also { only = it }
  }
}

/** Clears away imports and removals that never finished. A copy that [replace] had put aside goes back, unless the new one has its place already. */
fun tidy(home: File) {
  for (left in home.listFiles { f -> f.name.startsWith(".") }.orEmpty()) {
    val aside = left.name.length == 33 // a dot and an id: every other name here is longer
    if (!aside || !left.renameTo(File(home, left.name.drop(1)))) left.deleteRecursively()
  }
}

/** Puts [work] in the place of a copy that is worse. A kill halfway leaves one of the two. */
fun replace(place: File, work: File) {
  val old = File(place.parentFile, ".${place.name}")
  place.renameTo(old)
  if (!work.renameTo(place)) {
    old.renameTo(place)
    throw IOException("Can't move ${work.name} to ${place.name}")
  }
  old.deleteRecursively()
}
