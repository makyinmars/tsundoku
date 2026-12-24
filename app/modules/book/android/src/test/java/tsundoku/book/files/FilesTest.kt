package tsundoku.book.files

import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.Random
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.zip.CRC32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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

  @Test fun `ComicInfo names the cover, unless it only says the first page`() {
    val names = listOf("001", "002", "003", "cover").map { entry("$it.jpg") }
    fun first(front: Int?) = inOrder(names, front)[0].name
    assertEquals(listOf("cover.jpg", "cover.jpg", "003.jpg", "cover.jpg"), listOf(null, 0, 2, 9).map(::first))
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
      val label = "$wide $shift $sides"
      assertTrue(label, sides.size % 2 == 0 && sides.chunked(2).none { it == listOf(BLANK, BLANK) })
      assertTrue(label, sides.filter { it != BLANK }.zipWithNext().all { (a, b) -> b == a || b == a + 1 })
      for (page in 0 until count) {
        val at = sides.indices.filter { sides[it] == page }
        assertEquals(label, if (page == 0) (if (wide[0]) 3 else 1) else if (wide[page]) 2 else 1, at.size)
        if (wide[page]) assertTrue(label, at.takeLast(2).let { it[0] % 2 == 0 && it[1] == it[0] + 1 })
        val spread = spreadOf(sides, page)
        assertTrue(label, pageAt(sides, spread) in page - 1..page && spreadOf(sides, pageAt(sides, spread)) == spread)
      }
      if (wide.drop(1).any { !it }) assertTrue("shift does nothing: $label", sides(wide, !shift) != sides)
    }
  }

  @Test fun titles() = rows("titles.tsv").forEach { assertEquals(it[1], titleOf(it[0])) }

  @Test fun `ComicInfo is read`() = rows("comicinfo.tsv").forEach { row ->
    assertEquals(row[0], row[1], comicInfo(row[0].toByteArray())?.let { "${it.title} ${it.rightToLeft} ${it.front}" } ?: "nothing")
  }

  @Test fun `pictures are known by their first bytes`() = rows("heads.tsv").forEach { (hex, picture) ->
    val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    assertEquals(hex, picture == "yes", startsLikePicture(bytes, bytes.size))
  }

  @Test fun `an id depends on the pages alone`() {
    val pages = listOf(entry("a", 0x1234abcd, 10), entry("b", 0xff, 20))
    assertEquals("3078f15da23ebf1de7fb665e72c397d2", idOf(pages))
    assertEquals(idOf(pages), idOf(listOf(entry("z", 0xff, 20), entry("y", 0x1234abcd, 10))))
  }

  private fun fixtures() = Files.createTempDirectory("zips").toFile().also {
    assertEquals(0, ProcessBuilder("python3", File(cases, "mkzips.py").path, it.path).start().waitFor())
  }

  private fun told(file: File) = buildString {
    appendLine(file.name)
    try {
      Cbz(file).use { cbz ->
        for (e in cbz.entries()) {
          val what = try {
            val c = cbz.read(e)
            "%d bytes %08x%s".format(c.length, CRC32().apply { update(c.bytes, 0, c.length) }.value, if (c.whole) "" else " damaged")
          } catch (why: NotAPage) { "can't: ${why.message}" }
          appendLine("  ${e.name.replace("\u0000", "\\0")} | $what")
        }
      }
    } catch (why: NotABook) { appendLine("  refused: ${why.message}") }
  }

  @Test fun `awkward archives give what they hold`() {
    assertEquals(File(cases, "zips.txt").readText(), fixtures().listFiles()!!.sortedBy { it.name }.joinToString("", transform = ::told))
  }

  @Test fun `random damage never gives an unexpected error`() {
    val random = Random(7)
    val seeds = fixtures().listFiles()!!.filter { it.length() in 1..5000 }.sortedBy { it.name }.map { it.readBytes() }
    val file = File.createTempFile("damaged", ".cbz")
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
      told(file) // anything but NotABook and NotAPage comes through and fails the test
    }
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

  @Test fun `a cover loses its edges, unless they are too much of it`() {
    assertEquals(939 to 1476, trimmed(984, 1476, 687, 1080)) // volume 100, whose pages are narrower than its cover
    assertEquals(780 to 1170, trimmed(780, 1200, 720, 1080))
    assertEquals(780 to 1200, trimmed(780, 1200, 702, 1080))
    assertEquals(1000 to 1000, trimmed(1000, 1000, 687, 1080))
  }

  @Test(timeout = 5000) fun `the newest list goes first`() {
    val gate = Semaphore(0)
    val started = LinkedBlockingQueue<Want>()
    val got = LinkedBlockingQueue<Want>()
    PageLoader(1, { started += it; gate.acquire() }, { want, _ -> got += want }).use { loader ->
      loader.want(listOf(Want(1), Want(2), Want(3)))
      assertEquals(Want(1), started.take())
      loader.want(listOf(Want(7), Want(8, quick = true), Want(8))) // page 1 is on its way, but nobody waits for it now
      gate.release(4)
      assertEquals(listOf(Want(7), Want(8, quick = true), Want(8)), List(3) { got.take() })
      loader.want(listOf(Want(8, quick = true), Want(8), Want(9))) // only page 9 is new
      gate.release()
      assertEquals(Want(9), got.take())
      loader.forget()
      gate.release(3)
      assertEquals(listOf(Want(8, quick = true), Want(8), Want(9)), List(3) { got.take() })
    }
  }

  @Test(timeout = 5000) fun `a rough picture never comes after the sharp one`() {
    val rough = Semaphore(0)
    val got = LinkedBlockingQueue<Want>()
    PageLoader(2, { if (it.quick) rough.acquire() }, { want, _ -> got += want }).use { loader ->
      loader.want(listOf(Want(1, quick = true), Want(1), Want(2)))
      assertEquals(setOf(Want(1), Want(2)), List(2) { got.take() }.toSet())
      rough.release() // the rough one is done only now
      loader.want(listOf(Want(1, quick = true), Want(1), Want(2), Want(3)))
      assertEquals(Want(3), got.take())
      Thread.sleep(50)
      assertEquals(null, got.poll())
    }
  }
}
