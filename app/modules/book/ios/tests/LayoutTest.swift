import Foundation
import Testing

@testable import Book

/// What each face shows of the books in sides.tsv, in both directions. LayoutTest.kt turns the leaves of a real book over them.
struct LayoutTest {
  @Test func `every face shows its side, and the half of a wide page that lies there`() throws {
    let file = URL(filePath: #filePath).appending(path: "../../../shared/files/sides.tsv").standardized
    for line in try String(contentsOf: file, encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
      let row = line.split(separator: "\t"), count = Int(row[0])!, wide = row[1].split(separator: ",").compactMap { Int($0) }
      let spreads = row[3].split(separator: " ").map { $0.split(separator: ",").map { Int($0) ?? BLANK } }
      for rightToLeft in [true, false] {
        let layout = Layout(wide: (0..<count).map(wide.contains), rightToLeft: rightToLeft, shift: row[2] == "shift")
        let book: Comment = "\(line) \(rightToLeft)"
        #expect(layout.leaves == spreads.count - 1, book)

        // The table beside the closed book has no face. Behind the last page there is only plain paper.
        let shown = spreads.joined().dropFirst() + [BLANK, BLANK, BLANK]
        for (i, page) in shown.enumerated() {
          let face = i == 0 ? Face.cover : i == 1 ? .inside : .page(i - 1), left = (i % 2 == 0) == rightToLeft
          #expect(layout.page(face) == page, "\(book) \(face)")
          #expect(layout.part(face) == (wide.contains(page) ? (left ? 0 : 0.5, 0.5) : (0, 1)), "\(book) \(face)")
        }

        for (turned, spread) in spreads.dropFirst().enumerated() {
          let printed = spread.filter { $0 != BLANK }
          #expect(layout.page(turned: turned) == printed[0], book)
          #expect(printed.allSatisfy { layout.turned($0) == turned }, book)
        }
        if layout.leaves == 0 { #expect(layout.page(turned: 0) == 0, book) }
        for page in [0, count, -1, .min, .max] { #expect(layout.turned(page) == 0, "\(book) \(page)") }
      }
    }
  }
}
