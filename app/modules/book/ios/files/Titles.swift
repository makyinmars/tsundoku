import Foundation

// Capitals, digits and spaces are written out, because (?i), \d and \s mean something else to the regular expressions of Kotlin's tests.
private let BOOK = "\\.([cC][bB][zZ]|[zZ][iI][pP])\\z"
// Anything in brackets, except a bare one to three digit number: "Akira (2)" is the second book, "(2019)" is a year.
private let NOTES = "\\[[^\\[\\]]*\\]|\\((?![0-9０-９]{1,3}\\))[^()]*\\)|\\{[^\\{\\}]*\\}|【[^【】]*】|（[^（）]*）"
private let SPACE = "[\\p{Z}\\t-\\r]+"

/// A title for the shelf from a file name: "[Group] Title v01 (Digital).cbz" is "Title v01".
func titleOf(_ file: String) -> String {
  var name = file.normalized("NFC")
  while name.has(BOOK) { name = name.replacing(BOOK, by: "") }
  if !name.unicodeScalars.contains(" ") { name = name.split(at: "_").joined(separator: " ") }
  var title = name
  while title.has(NOTES) { title = title.replacing(NOTES, by: " ") }
  title = title.replacing(SPACE, by: " ").trimmingCharacters(in: CharacterSet(charactersIn: " -_,"))
  return title.isEmpty ? name.trimmingCharacters(in: .whitespacesAndNewlines) : title
}

// Both go through NSString, which looks at a text as Kotlin does. For Swift's own search a bracket with an accent after it is no bracket.
extension String {
  func has(_ pattern: String) -> Bool { (self as NSString).range(of: pattern, options: .regularExpression).length > 0 }

  fileprivate func replacing(_ pattern: String, by text: String) -> String {
    (self as NSString).replacingOccurrences(of: pattern, with: text, options: .regularExpression, range: NSRange(location: 0, length: utf16.count))
  }
}
