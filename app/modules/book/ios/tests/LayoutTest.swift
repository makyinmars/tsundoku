import Foundation
import Testing

@testable import Book

private let FRAME = 1 / 60.0

/// Runs the real book with the pages of sides.tsv. What lies open is read from the drawing list.
struct LayoutTest {
  /// A book that lies open.
  private final class Table {
    let layout: Layout, book = Book(dp: 2, slop: 16)
    private var now = 0.0

    init(_ layout: Layout, _ at: Int) {
      self.layout = layout
      book.mirror = layout.rightToLeft ? 1 : -1
      book.printed = layout.page(.inside) != BLANK
      book.room(1600, 1200, tall: 1.5)
      book.open({ Slot(x: 0, y: 0, wide: 100, tall: 150) }, leaves: layout.leaves, place: at)
      run(3)
    }

    private func run(_ seconds: Double) {
      for _ in 0..<Int(seconds / FRAME) {
        now += FRAME
        _ = book.advance(FRAME, now: now, ready: true)
      }
    }

    func next() {
      book.down(layout.rightToLeft ? 40 : 1560, 600, now)
      run(0.05)
      book.up(now)
      run(2)
    }

    /// The two pages on show, as sides.tsv writes them.
    func spread() throws -> String {
      let sheets = try #require(book.picture()).sheets, loaded = book.faces().map(layout.page)
      let first = try #require(sheets.last { $0.lower != nil })
      return try [(first, first.lower), (sheets[0], sheets[0].upper)].map { sheet, side in
        let face = try #require(side), page = layout.page(face), part = layout.part(face)  // the drawing asks for blank paper too
        if page == BLANK { return "." }
        let what: Comment = "\(layout.wide): page \(page)"
        #expect(loaded.contains(page), "\(what) is not loaded")
        #expect(abs(sheet.lie[0] - 1) < 1e-5 && abs(sheet.lie[3] - 0.75) < 1e-5 && sheet.page, "\(what) doesn't lie there like one")
        let left = (face == sheet.upper) == layout.rightToLeft
        #expect(part == (!layout.wide[page] ? (0, 1) : left ? (0, 0.5) : (0.5, 0.5)), "\(what) shows the wrong half")
        return "\(page)"
      }.joined(separator: ",")
    }
  }

  @Test func `every spread lies right`() throws {
    let file = URL(filePath: #filePath).appending(path: "../../../shared/files/sides.tsv").standardized
    for line in try String(contentsOf: file, encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
      let row = line.split(separator: "\t"), wide = row[1].split(separator: ",").compactMap { Int($0) }
      let spreads = row[3].split(separator: " ").dropFirst().map(String.init)  // the first one is the closed book
      for rightToLeft in [true, false] {
        let layout = Layout(wide: (0..<Int(row[0])!).map(wide.contains), rightToLeft: rightToLeft, shift: row[2] == "shift")
        for (i, spread) in spreads.enumerated() { #expect(try Table(layout, i).spread() == spread, "\(line) opened at \(i)") }
        let front: (Float, Float) = !layout.wide[0] ? (0, 1) : rightToLeft ? (0, 0.5) : (0.5, 0.5)
        #expect(layout.page(.cover) == 0 && layout.part(.cover) == front, "\(line) closed")
        // One tap more than there are leaves: the last one stays.
        let table = Table(layout, 0)
        for i in spreads.indices {
          table.next()
          #expect(try table.spread() == spreads[min(i + 1, spreads.count - 1)], "\(line) after \(i + 1) taps")
        }
      }
    }
  }
}
