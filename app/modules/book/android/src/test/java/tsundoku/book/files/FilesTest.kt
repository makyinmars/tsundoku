package tsundoku.book.files

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import javax.xml.parsers.SAXParser
import javax.xml.parsers.SAXParserFactory
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tsundoku.book.Layout

/** Stops at a prefix that nobody declared unless it is told not to, like Android's parser. Java's is the other way round. */
class Strict : SAXParserFactory() {
  private val java = SAXParserFactory.newInstance("com.sun.org.apache.xerces.internal.jaxp.SAXParserFactoryImpl", null).apply { isNamespaceAware = true }
  override fun setNamespaceAware(on: Boolean) = java.setNamespaceAware(on)
  override fun newSAXParser(): SAXParser = java.newSAXParser()
  override fun setFeature(name: String, on: Boolean) = java.setFeature(name, on)
  override fun getFeature(name: String) = java.getFeature(name)
}

/** The cases are shared with the Swift side, so the two can't drift apart. */
class FilesTest {
  private val cases = File("../shared/files")

  private fun rows(name: String) = File(cases, name).readLines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }

  private fun entry(name: String, crc: Long = 0, size: Long = 0) = Entry(name, name.toByteArray(), 0, false, crc, 0, size, 0)

  @Test fun `pages come in reading order`() {
    for (row in rows("order.tsv")) {
      val want = row.drop(1)
      repeat(20) { assertEquals(row[0], want, inOrder(want.map(::entry).shuffled(Random(it.toLong()))).map { e -> e.name }) }
    }
  }

  @Test fun `ComicInfo names the cover, unless it only says the first page`() = rows("front.tsv").forEach { row ->
    val want = row.drop(1)
    assertEquals(row[0], want, inOrder(want.map(::entry), row[0].toIntOrNull()).map { it.name })
  }

  @Test fun `sides face each other as in the paper book`() {
    for (row in rows("sides.tsv")) {
      val wide = row[1].split(',').filter { it != "-" }.map { it.toInt() }
      val sides = sides(List(row[0].toInt()) { it in wide }, row[2] == "shift")
      assertEquals("$row", row[3], sides.chunked(2).joinToString(" ") { pair -> pair.joinToString(",") { if (it == BLANK) "." else "$it" } })
    }
  }

  @Test fun `every small book pairs up`() {
    for (count in 1..11) for (bits in 0 until (1 shl count)) for (shift in listOf(false, true)) {
      val wide = List(count) { bits shr it and 1 == 1 }
      val sides = sides(wide, shift)
      val layout = Layout(wide, true, shift)
      val label = "$wide $shift $sides"
      assertTrue(label, sides.size % 2 == 0 && sides.chunked(2).none { it == listOf(BLANK, BLANK) })
      assertTrue(label, sides.filter { it != BLANK }.zipWithNext().all { (a, b) -> b == a || b == a + 1 })
      for (page in 0 until count) {
        val at = sides.indices.filter { sides[it] == page }
        assertEquals(label, if (page == 0) (if (wide[0]) 3 else 1) else if (wide[page]) 2 else 1, at.size)
        if (wide[page]) assertTrue(label, at.takeLast(2).let { it[0] % 2 == 0 && it[1] == it[0] + 1 })
        val turned = layout.turned(page)
        assertTrue(label, layout.page(turned).let { it in page - 1..maxOf(page, 1) && layout.turned(it) == turned })
      }
      assertEquals("a page it doesn't have: $label", 0, layout.turned(count))
      if (wide.drop(1).any { !it }) assertTrue("shift does nothing: $label", sides(wide, !shift) != sides)
    }
  }

  @Test fun titles() = rows("titles.tsv").forEach { assertEquals(it[1], titleOf(it[0])) }

  @Test fun `ComicInfo is read`() {
    System.setProperty("javax.xml.parsers.SAXParserFactory", Strict::class.java.name)
    for (row in rows("comicinfo.tsv")) {
      val xml = row[0].toByteArray(Charset.forName(row.getOrElse(2) { "UTF-8" }))
      assertEquals("$row", row[1], comicInfo(xml)?.let { "${it.title} ${it.rightToLeft} ${it.front}" } ?: "nothing")
    }
    assertEquals("one that is too long", null, comicInfo(("<ComicInfo/>" + " ".repeat(1 shl 20)).toByteArray()))
  }

  @Test fun `pictures are known by their first bytes`() = rows("heads.tsv").forEach { (hex, picture) ->
    val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    assertEquals(hex, picture == "yes", startsLikePicture(bytes))
  }

  @Test fun `hidden files and what a Mac adds are no pictures`() = rows("names.tsv").forEach { row ->
    for (name in row.drop(1)) assertEquals(name, row[0] == "yes", isPicture(name))
  }

  @Test fun `an id depends on the pages alone`() = rows("ids.tsv").forEach { row ->
    fun pages(name: String) = row.drop(1).map { it.split(' ').let { (crc, size) -> entry(name, crc.toLong(16), size.toLong()) } }
    assertEquals(row[0], idOf(pages("a")))
    assertEquals(row[0], idOf(pages("b").reversed()))
  }

  private fun fixtures() = Files.createTempDirectory("zips").toFile().also {
    assertEquals(0, ProcessBuilder("python3", File(cases, "mkzips.py").path, it.path).start().waitFor())
  }

  private fun told(file: File) = buildString {
    try {
      Cbz(file).use { cbz ->
        for (e in cbz.entries()) {
          val what = try {
            val c = cbz.read(e)
            "%d bytes %08x%s".format(c.bytes.size, CRC32().apply { update(c.bytes) }.value, if (c.whole) "" else " damaged")
          } catch (why: NotAPage) { "can't: ${why.message}" }
          appendLine("  ${e.name.replace("\u0000", "\\0")} | $what")
        }
      }
    } catch (why: NotABook) { appendLine("  refused: ${why.message}") }
  }

  @Test fun `awkward archives give what they hold`() {
    assertEquals(File(cases, "zips.txt").readText(), fixtures().listFiles()!!.sortedBy { it.name }.joinToString("") { it.name + "\n" + told(it) })
  }

  @Test fun `the first bytes can be read alone`() = Cbz(File(fixtures(), "plain.cbz")).use { cbz ->
    for (e in cbz.entries()) {
      val c = cbz.read(e, 32)
      assertTrue("${c.bytes.size} of the ${e.size} bytes of ${e.name}", c.bytes.size < e.size && !c.whole && startsLikePicture(c.bytes))
    }
  }

  @Test fun `a partial read of a large packed entry stops at what was asked`() {
    val dir = fixtures()
    for (name in listOf("bomb_40mb.cbz", "bomb_97mb.cbz", "bomb_lying_size.cbz")) {
      Cbz(File(dir, name)).use { cbz ->
        val big = cbz.entries().first { it.name == "2.png" }
        for (limit in listOf(32L, 1L shl 16)) {
          val c = cbz.read(big, limit)
          assertTrue("$name ($limit): ${c.bytes.size}", c.bytes.size == maxOf(limit, 1024L).toInt() && !c.whole)
        }
      }
    }
  }

  @Test fun `several threads read at once`() = Cbz(File(fixtures(), "plain.cbz")).use { cbz ->
    val entries = cbz.entries()
    val wrong = AtomicInteger()
    List(4) { thread { repeat(3000) { if (runCatching { cbz.read(entries[it % 3]).whole }.getOrNull() != true) wrong.incrementAndGet() } } }.forEach { it.join() }
    assertEquals(0, wrong.get())
  }

  @Test fun `random damage never gives an unexpected error`() {
    val random = Random(7)
    val seeds = fixtures().listFiles()!!.filter { it.length() in 1..5000 }.sortedBy { it.name }.map { it.readBytes() }
    val file = File.createTempFile("damaged", ".cbz")
    val all = CRC32()
    repeat(5000) {
      var b = seeds[random.nextInt(seeds.size)].copyOf()
      repeat(1 + random.nextInt(6)) {
        val at = random.nextInt(b.size)
        when (random.nextInt(4)) {
          0 -> b[at] = random.nextInt(256).toByte()
          1 -> b = b.copyOf(at + 1)
          2 -> for (k in 0 until minOf(4, b.size - at)) b[at + k] = -1
          3 -> b = b.copyOf(at + 1) + seeds[random.nextInt(seeds.size)]
        }
      }
      file.writeBytes(b)
      all.update(told(file).toByteArray()) // anything but NotABook and NotAPage comes through and fails the test
    }
    assertEquals(rows("damaged.txt")[0][0], "%08x".format(all.value))
  }

  private fun size(text: String) = text.split('x').map { it.toInt() }

  @Test fun `a page is the same on every device`() = rows("shrink.tsv").forEach { row ->
    val (fromWidth, fromHeight, width, height) = size(row[0]) + size(row[1])
    val grey = row[2] == "grey"
    val out = ByteBuffer.allocate(width * height * if (grey) 1 else 4)
    val picture = Rows { y, into -> for ((c, line) in into.withIndex()) for (x in line.indices) line[x] = (x * x + x * y + 2 * y * y + 90 * c) % 256 }
    shrink(picture, grey, fromWidth, fromHeight, width, height, out)
    assertEquals("$row", row[3], "%08x".format(CRC32().apply { update(out.array()) }.value))
  }

  @Test fun `paper stays white and a dot pattern keeps its tone`() {
    fun shrunk(at: (Int, Int) -> Int): List<Int> {
      val out = ByteBuffer.allocate(80 * 120)
      shrink({ y, into -> for (x in into[0].indices) into[0][x] = at(x, y) }, true, 210, 311, 80, 120, out)
      return out.array().map { it.toInt() and 255 }
    }
    assertEquals(setOf(255), shrunk { _, _ -> 255 }.toSet())
    assertEquals(127.5, shrunk { x, y -> if ((x + y) % 2 == 0) 255 else 0 }.average(), 1.0)
  }

  /** The same filter written down as plainly as possible, and the picture somewhere inside a larger one, as in the book. */
  @Test fun `every pixel counts for what it is worth`() {
    fun weights(from: Int, to: Int) = List(to) { i ->
      val scale = from.toDouble() / to
      val far = List(from) { (it + 0.5 - (i + 0.5) * scale) / maxOf(1.0, scale) }
      val raw = far.map { if (abs(it) >= 3) 0.0 else if (abs(it) < 1e-9) 1.0 else 3 * sin(PI * it) * sin(PI * it / 3) / (PI * it * PI * it) }
      raw.map { it / raw.sum() }
    }
    val random = Random(5)
    for ((fromWidth, fromHeight) in listOf(70 to 100, 24 to 36, 24 to 100, 9 to 14, 2 to 3)) for (step in listOf(1, 4)) {
      val from = List(minOf(step, 3)) { List(fromHeight) { IntArray(fromWidth) { if (random.nextBoolean()) 255 else random.nextInt(256) } } }
      val stride = 30 * step
      val out = ByteBuffer.wrap(ByteArray(40 * stride) { 77 })
      shrink({ y, into -> from.forEachIndexed { c, plane -> plane[y].copyInto(into[c]) } }, step == 1, fromWidth, fromHeight, 24, 36, out, stride, 2 * stride + 3 * step)
      val across = weights(fromWidth, 24)
      val down = weights(fromHeight, 36)
      for (y in 0 until 40) for (x in 0 until 30) for (c in 0 until step) {
        val inside = y in 2..37 && x in 3..26
        val want = if (!inside) 77.0 else if (c == 3) 255.0 else
          down[y - 2].withIndex().sumOf { (v, share) -> share * across[x - 3].withIndex().sumOf { (u, part) -> part * from[c][v][u] } }.coerceIn(0.0, 255.0)
        assertEquals("$fromWidth x $fromHeight, byte $c at $x, $y", want, (out.get(y * stride + x * step + c).toInt() and 255).toDouble(), 1.0)
      }
    }
  }

  @Test fun `a cover loses its edges, unless they are too much of it`() = rows("trimmed.tsv").forEach { row ->
    val (width, height, toWidth, toHeight) = size(row[0]) + size(row[1])
    assertEquals("$row", size(row[2]), trimmed(width, height, toWidth, toHeight).toList())
  }

  @Test(timeout = 5000) fun `the newest list goes first`() {
    val gate = Semaphore(0)
    val started = LinkedBlockingQueue<Int>()
    val got = LinkedBlockingQueue<Int>()
    PageLoader(1, { started += it; gate.acquire() }, { page, _ -> got += page }).use { loader ->
      loader.want(listOf(1, 2, 3))
      assertEquals(1, started.take())
      loader.want(listOf(7, 8)) // page 1 is on its way, but nobody waits for it now
      gate.release(3)
      assertEquals(listOf(7, 8), List(2) { got.take() })
      loader.want(listOf(8, 9)) // only page 9 is new
      gate.release()
      assertEquals(9, got.take())
    }
  }

  @Test(timeout = 5000) fun `two pages at once, and none twice`() {
    val both = CountDownLatch(2)
    val got = LinkedBlockingQueue<Int>()
    PageLoader(2, { both.countDown(); both.await() }, { page, _ -> got += page }).use { loader ->
      loader.want(listOf(1, 1, 2, 3, 3, 4, 5)) // both halves of a wide page ask for it
      assertEquals(listOf(1, 2, 3, 4, 5), List(5) { got.take() }.sorted())
      Thread.sleep(50)
      assertEquals(null, got.poll())
    }
  }

  @Test(timeout = 5000) fun `a page that comes back is loaded again`() {
    val got = LinkedBlockingQueue<Int>()
    PageLoader(2, {}, { page, _ -> got += page }).use { loader ->
      for (page in listOf(1, 2, 1)) {
        loader.want(listOf(page))
        assertEquals(page, got.take())
      }
    }
  }

  @Test(timeout = 5000) fun `every worker wakes up for a new list, and one that finds nothing in it waits on`() {
    val gate = Semaphore(0)
    val started = LinkedBlockingQueue<Int>()
    PageLoader(2, { started += it; gate.acquire() }, { _, _ -> }).use { loader ->
      repeat(20) { round ->
        val pages = if (round % 2 == 0) setOf(round) else setOf(round, round + 100)
        Thread.sleep(5) // both wait now
        loader.want(pages.toList())
        assertEquals(pages, List(pages.size) { started.take() }.toSet())
        gate.release(pages.size)
      }
    }
  }

  @Test(timeout = 5000) fun `after it is closed no page comes and its threads end`() {
    val gate = Semaphore(0)
    val threads = LinkedBlockingQueue<Thread>()
    val got = LinkedBlockingQueue<Int>()
    val loader = PageLoader(2, { threads += Thread.currentThread(); gate.acquire() }, { page, _ -> got += page })
    loader.want(listOf(1, 2))
    val both = List(2) { threads.take() }
    gate.release()
    got.take() // this worker waits for work now, and the other one is still at it
    Thread.sleep(5)
    loader.close()
    gate.release()
    both.forEach { it.join() }
    assertEquals(null, got.poll())
  }
}
