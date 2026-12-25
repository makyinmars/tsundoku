import Foundation
import Testing

@testable import Book

/// Whole books have to look and act as they do on Android, so they give the answers in sessions.txt. The head of that file says how to read it.
struct SessionsTest {
  @Test func `every book gives the shared answers`() throws {
    let file = URL(filePath: #filePath).appending(path: "../../../../shared/sessions.txt").standardized
    let lines = try String(contentsOf: file, encoding: .utf8).split(separator: "\n", omittingEmptySubsequences: false).map(String.init)
    let session = Session()
    var i = 0
    while i < lines.count {
      let line = lines[i]
      i += 1
      let want = Array(lines[i...].prefix { $0.hasPrefix("  ") })
      let got = line.isEmpty || line.hasPrefix("#") ? [] : session.step(line)
      func at(_ all: [String], _ k: Int) -> String? { k < all.count ? all[k] : nil }
      let wrong = (0..<max(want.count, got.count)).filter { !session.same(at(want, $0), at(got, $0)) }
      try #require(wrong.isEmpty, "line \(i), \(line)\n\(wrong.map { "\(at(got, $0) ?? "nothing")\ninstead of\n\(at(want, $0) ?? "nothing")" }.joined(separator: "\n"))")
      i += want.count
    }
  }
}

private final class Session {
  private var book = Book(dp: 1, slop: 1)
  private var slot = Slot(x: 0, y: 0, wide: 1, tall: 1.5)
  private var ready = true
  private var now = 0.0
  private var moves = false
  /// How far a number may be off.
  private var within = 0.0

  /// Does what a line says, and tells what comes of it.
  func step(_ line: String) -> [String] {
    let words = line.split(separator: " "), v = words.dropFirst().map { Double($0)! }
    var told: [String] = []
    switch words[0] {
    case "within": within = v[0]
    case "book": (book, now, ready, moves) = (Book(dp: v[0], slop: v[1]), 0, true, false)
    case "mirror": book.mirror = v[0]
    case "printed": book.printed = v[0] == 1
    case "calm": book.calm = v[0] == 1
    case "room": book.room(Int(v[0]), Int(v[1]), tall: v[2])
    case "slot": slot = Slot(x: v[0], y: v[1], wide: v[2], tall: v[3])
    case "ready": ready = v[0] == 1
    case "open": book.open({ [slot] in slot }, leaves: Int(v[0]), place: Int(v[1]))
    case "lay": book.lay(leaves: Int(v[0]), place: Int(v[1]))
    case "close": book.close { self.slot }
    case "away": book.putAway()
    case "down": book.down(v[0], v[1], now + v[2])
    case "move": book.move(v[0], v[1], now + v[2])
    case "up": book.up(now + v[0])
    case "cancel": book.cancel(now + v[0])
    case "wait": now += v[0]
    case "frames":
      for i in 1...Int(v[0]) {
        now += v[1]
        let more = book.advance(v[1], now: now, ready: ready)
        told += news().map { "\(i) \($0)" }
        if more != moves { told.append(more ? "\(i) moves" : "\(i) rests") }
        moves = more
      }
    case "look": look(&told)
    default: Issue.record("No such step: \(line)")
    }
    return told + news()
  }

  private func news() -> [String] {
    defer { book.news = [] }
    return book.news.map { if case .place(let leaf) = $0 { "place \(leaf)" } else { "\($0)" } }
  }

  private func look(_ told: inout [String]) {
    told.append("out \(book.out) small \(book.small) place \(book.place) page \(book.pageWide) \(book.pageTall)")
    told.append("urgent \(book.urgent().map(text).joined(separator: " "))")
    told.append("faces \(book.faces().map(text).joined(separator: " "))")
    guard let picture = book.picture() else { return }
    let camera = picture.camera, shadow = picture.shadow
    told.append("camera \(text([camera.columns.0, camera.columns.1, camera.columns.2, camera.columns.3].flatMap { [$0.x, $0.y, $0.z, $0.w] }))")
    told.append("dim \(picture.dim) shade \(picture.shade) shadow \(text([shadow.left, shadow.right, shadow.half, shadow.blur, shadow.drop, shadow.strength]))")
    for s in picture.slabs { told.append("slab \(s.paper ? "paper" : "board") \(text([s.angle, s.x, s.z, s.from, s.to, s.reach, s.tall]))") }
    for s in picture.sheets {
      let numbers = [s.pose.x, s.pose.y, s.pose.z, s.lie.x, s.lie.y, s.lie.z, s.lie.w]
      told.append("sheet \(s.upper.map(text) ?? "-") \(s.lower.map(text) ?? "-") \(s.page ? "page" : "cover") \(text(numbers))")
    }
  }

  private func text(_ face: Face) -> String { if case .page(let index) = face { "\(index)" } else { "\(face)" } }
  private func text(_ numbers: [Float]) -> String { numbers.map { "\($0)" }.joined(separator: " ") }

  func same(_ want: String?, _ got: String?) -> Bool {
    guard let a = want?.split(separator: " "), let b = got?.split(separator: " "), a.count == b.count else { return false }
    return zip(a, b).allSatisfy { x, y in
      if x == y { return true }
      guard let x = Double(x), let y = Double(y) else { return false }
      return abs(x - y) <= within
    }
  }
}
