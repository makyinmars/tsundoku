package tsundoku.book.files

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LibraryTest {
  private val home = Files.createTempDirectory("books").toFile()
  private val place = File(home, "0123456789abcdef".repeat(2))
  private val hidden = File(home, ".${place.name}")

  private fun book(folder: File, text: String) = folder.apply { mkdirs() }.also { File(it, "book.cbz").writeText(text) }

  /** What a start makes of the folder: the name of each book, and what is in its file. */
  private fun start(): Map<String, String> {
    tidy(home)
    return home.listFiles()!!.associate { it.name to File(it, "book.cbz").readText() }
  }

  /** The app is killed right before this one moves. */
  private class Killed(file: File) : File(file.path) {
    override fun renameTo(to: File) = throw Error("killed")
  }

  @Test fun `a kill while a whole copy replaces a damaged one leaves one of them`() {
    for ((what, with) in listOf<Pair<(File) -> File, (File) -> File>>(Pair({ Killed(it) }, { it }), Pair({ it }, { Killed(it) }))) {
      book(place, "damaged")
      val work = book(File(home, ".${UUID.randomUUID()}"), "whole")
      assertThrows(Error::class.java) { replace(what(place), with(work)) }
      assertEquals(mapOf(place.name to "damaged"), start())
    }
    replace(place, book(File(home, ".${UUID.randomUUID()}"), "whole"))
    assertEquals(listOf(place.name), home.list()!!.toList())
    book(hidden, "damaged") // killed before all of it was deleted
    assertEquals(mapOf(place.name to "whole"), start())
  }

  @Test fun `a copy that can't be moved leaves the damaged one where it is`() {
    book(place, "damaged")
    assertThrows(IOException::class.java) { replace(place, File(home, ".gone")) }
    assertEquals(mapOf(place.name to "damaged"), start())
    replace(File(home, "f".repeat(32)), book(File(home, ".new"), "new"))
    assertEquals(mapOf(place.name to "damaged", "f".repeat(32) to "new"), start())
  }

  @Test fun `what never got finished is cleared away at the start`() {
    book(place, "whole")
    repeat(3) { book(File(home, ".${UUID.randomUUID()}"), "half") }
    assertEquals(mapOf(place.name to "whole"), start())
  }
}
