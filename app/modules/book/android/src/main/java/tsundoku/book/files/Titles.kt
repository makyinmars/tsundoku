package tsundoku.book.files

import java.text.Normalizer

private val BOOK = Regex("\\.(cbz|zip)\\z", RegexOption.IGNORE_CASE)
// Every brace is escaped because Android's regular expressions are stricter than Java's, and \d and \s are written out because they mean more there.
// Anything in brackets, except a bare one to three digit number: "Akira (2)" is the second book, "(2019)" is a year.
private val NOTES = Regex("\\[[^\\[\\]]*\\]|\\((?![0-9０-９]{1,3}\\))[^()]*\\)|\\{[^\\{\\}]*\\}|【[^【】]*】|（[^（）]*）")

/** A title for the shelf from a file name: "[Group] Title v01 (Digital).cbz" is "Title v01". */
fun titleOf(file: String): String {
  var name = Normalizer.normalize(file, Normalizer.Form.NFC)
  while (BOOK.containsMatchIn(name)) name = name.replace(BOOK, "")
  if (' ' !in name) name = name.replace('_', ' ')
  var title = name
  while (NOTES.containsMatchIn(title)) title = title.replace(NOTES, " ")
  title = title.replace(Regex("[\\p{Z}\\t-\\r]+"), " ").trim(' ', '-', '_', ',')
  return title.ifEmpty { name.trim() }
}
