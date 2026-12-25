import CryptoKit
import Foundation

private let PICTURES: Set = ["jpg", "jpeg", "jpe", "jfif", "png", "webp", "gif", "bmp", "avif", "heic", "heif", "jxl"]
private let COVER = "^((front)?cover(0*1|a)?|front|folder|表紙)$"

/// Pictures in reading order, cover first. `front` is where ComicInfo says the cover is, counted before it moves.
/// A front of 0 says nothing, because tools write it by default.
func inOrder(_ pictures: [Entry], front: Int? = nil) -> [Entry] {
  var pages = pictures.map(Place.init).sorted {
    $0.key.lexicographicallyPrecedes($1.key) || $0.key == $1.key && $0.entry.raw.lexicographicallyPrecedes($1.entry.raw)
  }
  guard let first = pages.first else { return [] }
  // A file called "cover" sorts after the numbers, but only the one beside or above the first page is the book's.
  let named = pages.firstIndex { $0.plain.has(COVER) && first.folders.starts(with: $0.folders) }
  let cover = pages.remove(at: front.flatMap { $0 > 0 && $0 < pages.count ? $0 : nil } ?? named ?? 0)
  return ([cover] + pages).map(\.entry)
}

/// The same pages give the same id, whatever the file is called and however it was packed.
func idOf(_ pages: [Entry]) -> String {
  let lines = pages.map { String(format: "%08lx %ld\n", $0.crc, $0.size) }.sorted()
  return SHA256.hash(data: Data(lines.joined().utf8)).prefix(16).map { String(format: "%02x", $0) }.joined()
}

/// Whether bytes start like a picture, for archives whose files have no extension.
func startsLikePicture(_ b: Data) -> Bool {
  let head = b.prefix(12).map(UInt16.init)
  return ["\u{ff}\u{d8}\u{ff}", "\u{89}PNG", "GIF8", "BM", "\u{ff}\n"].contains { head.starts(with: $0.utf16) }
    || head.starts(with: "RIFF".utf16) && head.suffix(4).elementsEqual("WEBP".utf16)
    || ["ftyp", "JXL "].contains { head.dropFirst(4).starts(with: $0.utf16) }
}

func isPicture(_ name: String) -> Bool {
  let parts = name.split(at: "/"), file = parts[parts.count - 1]
  return PICTURES.contains(extensionOf(file)) && file.utf8.first != UInt8(ascii: ".") && !parts.contains("__MACOSX")
}

private struct Place {
  let entry: Entry, folders: [[UInt16]], plain: String
  /// Sorts by its characters alone, folder by folder.
  let key: [UInt16]

  init(_ entry: Entry) {
    let parts = partsOf(entry.name)
    self.entry = entry
    folders = Array(parts.dropLast())
    plain = String(decoding: parts[parts.count - 1].filter(isLetterOrDigit), as: UTF16.self)
    key = parts.flatMap { keyOf($0) + [0] }
  }
}

private func extensionOf(_ file: String) -> String {
  let parts = file.split(at: ".")
  return parts.count == 1 ? "" : parts[parts.count - 1].lowercased()
}

/// As UTF-16, which is what Kotlin compares by. Swift would take é for the same text whether it is one letter or two.
private func partsOf(_ name: String) -> [[UInt16]] {
  var parts = name.split(at: "/").filter { !$0.isEmpty && $0 != "." }
  guard let last = parts.last else { return [[]] }
  if PICTURES.contains(extensionOf(last)) { parts[parts.count - 1] = last.split(at: ".").dropLast().joined(separator: ".") }
  // A sigma at the end of a word has a small form of its own, and every system has its own idea of where a word ends.
  return parts.map { $0.normalized("NFKC").lowercased().split(at: "ς").joined(separator: "σ") }.map { Array($0.utf16) }
}

/// A text that sorts the way people count: 2 before 10, 10 before 10.5. Signs come before numbers and those before letters, so all begin with
/// their kind. In a number, how many digits it has comes before the digits, and a dot with more of them after whatever else can follow.
private func keyOf(_ name: [UInt16]) -> [UInt16] {
  var key: [UInt16] = [], rest = name[...]
  func count() {
    let digits = rest.prefix(while: isDigit), counted = digits.drop { $0 == 48 }
    key.append(UInt16(truncatingIfNeeded: counted.count))
    key += counted
    rest = rest[digits.endIndex...]
  }
  while let c = rest.first {
    if !isDigit(c) {
      key += [isSign(c) ? 1 : 3, c]
      rest = rest.dropFirst()
      continue
    }
    key.append(2)
    count()
    if rest.first == 46, let next = rest.dropFirst().first, isDigit(next) {
      key.append(0xffff)
      rest = rest.dropFirst()
      count()
    }
  }
  return key
}

private func isDigit(_ c: UInt16) -> Bool { 48...57 ~= c }

private func isSign(_ c: UInt16) -> Bool { c < 0x61 || 0x7b...0xbf ~= c || 0x2000...0x303f ~= c }

private func isLetterOrDigit(_ c: UInt16) -> Bool {
  guard let kind = Unicode.Scalar(c)?.properties.generalCategory else { return false }
  return [.uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter, .decimalNumber].contains(kind)
}

extension String {
  /// Cuts at every such sign. Swift's own split leaves one alone if an accent follows it, because for Swift they are one character.
  func split(at sign: Unicode.Scalar) -> [String] { unicodeScalars.split(separator: sign, omittingEmptySubsequences: false).map { String($0) } }

  /// NFC or NFKC by ICU, as on Android. Foundation's own properties for them leave ﾎﾞ in two pieces.
  func normalized(_ form: String) -> String { applyingTransform(StringTransform(form), reverse: false) ?? self }
}
