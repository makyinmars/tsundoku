package tsundoku.book.files

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** What a ComicInfo.xml says that matters here. [front] is the place of the front cover among the pictures. */
class ComicInfo(val title: String?, val rightToLeft: Boolean?, val front: Int?)

/** Null if it can't be read. A book opens without it. */
fun comicInfo(xml: ByteArray): ComicInfo? {
  if (xml.size > 1 shl 20 || "<!DOCTYPE" in String(xml, Charsets.ISO_8859_1)) return null // no entity tricks
  val said = HashMap<String, String>()
  var front: Int? = null
  val handler = object : DefaultHandler() {
    val text = StringBuilder()
    var depth = 0

    override fun startElement(uri: String?, local: String?, name: String, attributes: Attributes) {
      depth++
      text.setLength(0)
      if (name == "Page" && front == null && "FrontCover" in attributes.getValue("Type").orEmpty().split(' ')) front = attributes.getValue("Image")?.toIntOrNull()
    }

    override fun characters(c: CharArray, start: Int, length: Int) {
      text.append(c, start, length)
    }

    override fun endElement(uri: String?, local: String?, name: String) {
      if (depth-- == 2) said[name] = text.trim().toString()
      text.setLength(0)
    }

    override fun resolveEntity(id: String?, system: String?) = InputSource(StringReader(""))
  }
  try {
    SAXParserFactory.newInstance().newSAXParser().parse(ByteArrayInputStream(xml), handler)
  } catch (_: SAXException) {
    return null
  } catch (_: IOException) {
    return null
  }
  fun say(key: String) = said[key]?.ifEmpty { null }
  val series = say("Series")
  val number = say("Number") ?: say("Volume")?.toIntOrNull()?.takeIf { it >= 0 }?.let { "v$it" }
  // A series name alone would give every volume the same title, so the file name wins then.
  val title = if (series == null) say("Title") else number?.let { "$series $it" }
  val manga = said["Manga"]
  return ComicInfo(title, if (manga == "YesAndRightToLeft") true else if (manga == "No") false else null, front)
}
