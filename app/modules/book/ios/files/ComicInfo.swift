import Foundation

/// What a ComicInfo.xml says that matters here. `front` is the place of the front cover among the pictures.
struct ComicInfo { let title: String?, rightToLeft: Bool?, front: Int? }

/// Nil if it can't be read. A book opens without it.
func comicInfo(_ xml: Data) -> ComicInfo? {
  if xml.count > 1 << 20 || xml.filter({ $0 != 0 }).range(of: Data("<!DOCTYPE".utf8)) != nil { return nil }  // no entity tricks, in UTF-16 either
  // What can be UTF-8 is UTF-8, whatever its first line says.
  let text = String(data: xml, encoding: .utf8)?
    .replacingOccurrences(of: #"^(\uFEFF?<\?xml[^>]*encoding=["'])[^"']*"#, with: "$1UTF-8", options: .regularExpression)
  let handler = Handler(), parser = XMLParser(data: text.map { Data($0.utf8) } ?? xml)
  parser.delegate = handler
  guard parser.parse() else { return nil }
  func say(_ key: String) -> String? { handler.said[key].flatMap { $0.isEmpty ? nil : $0 } }
  let number = say("Number") ?? say("Volume").flatMap(numberIn).flatMap { $0 >= 0 ? "v\($0)" : nil }
  // A series name alone would give every volume the same title, so the file name wins then.
  let title = if let series = say("Series") { number.map { "\(series) \($0)" } } else { say("Title") }
  let manga = handler.said["Manga"]
  return ComicInfo(title: title, rightToLeft: manga == "YesAndRightToLeft" ? true : manga == "No" ? false : nil, front: handler.front)
}

private final class Handler: NSObject, XMLParserDelegate {
  var said: [String: String] = [:], front: Int?
  private var text = "", depth = 0

  func parser(_ parser: XMLParser, didStartElement name: String, namespaceURI: String?, qualifiedName: String?, attributes: [String: String]) {
    depth += 1
    text = ""
    if name == "Page", front == nil, (attributes["Type"] ?? "").split(at: " ").contains("FrontCover") { front = attributes["Image"].flatMap(numberIn) }
  }

  func parser(_ parser: XMLParser, foundCharacters some: String) { text += some }

  func parser(_ parser: XMLParser, didEndElement name: String, namespaceURI: String?, qualifiedName: String?) {
    if depth == 2 { said[name] = text.trimmingCharacters(in: .whitespacesAndNewlines) }
    depth -= 1
  }
}

/// Also from the wide digits of a Japanese keyboard, as in Kotlin.
private func numberIn(_ text: String) -> Int? { text.applyingTransform(.fullwidthToHalfwidth, reverse: false).flatMap { Int32($0) }.map(Int.init) }
