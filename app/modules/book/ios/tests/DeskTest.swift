import Foundation
import Testing

@testable import Book

private func lines(_ name: String) throws -> [String] {
  let file = URL(filePath: #filePath).appending(path: "../../../shared/\(name)").standardized
  return try String(contentsOf: file, encoding: .utf8).split(separator: "\n").map(String.init)
}

private func wish(
  _ book: String, _ page: Int, go: Int = 0, rtl: Bool = true, shift: Bool = false, menus: Bool = false,
  flip: String = "system", straight: Bool = false, taps: Bool = true, swap: Bool = false
) -> Wish {
  Wish(book: book, page: page, go: go, rtl: rtl, shift: shift, menus: menus, flip: flip, straight: straight, taps: taps, swap: swap)
}

/// What the desk does about a step of desk.txt, what is out then, and what it takes, in the words of that file.
private func answer(_ desk: Desk, to heard: [String]) -> [String] {
  func says(_ word: String) -> Bool { heard.contains(word) }
  let acts: [Act]
  switch heard[0] {
  case "show" where heard[1] == ".": acts = desk.show(nil)
  case "show":
    let go = heard.firstIndex(of: "go").map { Int(heard[$0 + 1])! } ?? 0
    acts = desk.show(wish(heard[1], Int(heard[2])!, go: go, rtl: !says("ltr"), shift: says("shift"), menus: says("menus")))
  case "read": acts = desk.read(heard[1], wide: Int(heard[2]).map { count in (0..<count).map { heard.dropFirst(4).contains("\($0)") } })
  case "went": acts = desk.went(Int(heard[1])!)
  case "middle": acts = desk.middle()
  case "back": acts = desk.back()
  case "home": acts = desk.home()
  case "still": acts = desk.still(Bool(heard[1])!)
  default: fatalError("the desk never hears \(heard[0])")
  }
  let takes = [desk.takesTouches ? "touches" : nil, desk.takesBack ? "back" : nil, desk.hidesBars ? "no bars" : nil]
  return [acts.map(told).joined(separator: ", "), desk.out.map(told) ?? "", takes.compactMap { $0 }.joined(separator: ", ")]
    .map { $0.isEmpty ? "." : $0 }
}

private func told(_ act: Act) -> String {
  switch act {
  case .read(let book): "read \(book)"
  case .say(.at(let book, let page)): "say at \(book) \(page)"
  case .say(.middle(let book)): "say middle \(book)"
  case .say(.back(let book)): "say back \(book)"
  case .lift, .lie, .fold, .away: "\(act)"
  }
}

private func told(_ out: Out) -> String {
  switch out {
  case .fetching(let book): return "fetching \(book)"
  case .folding(let book): return "folding \(book)"
  case .open(let open):
    let layout = open.layout, faces: [Face] = [open.leaf == 0 ? .inside : .page(2 * open.leaf), .page(2 * open.leaf + 1)]
    let spread = faces.map { layout.page($0) == BLANK ? "." : "\(layout.page($0))" }.joined(separator: ",")
    return "open \(open.book) at \(open.page): \(spread) \(layout.rightToLeft ? "rtl" : "ltr"), leaf \(open.leaf) of \(layout.leaves)"
      + (open.lost ? ", lost" : "")
  }
}

struct DeskTest {
  // ---------- the texts. DeskTest.kt and Blood's border_tests.blood read the same file ----------

  private let texts = try! lines("border.txt").filter { !$0.hasPrefix("#") }

  /// As Expo hands it over: every number is a Double, and like a Bool it comes as an NSNumber.
  private func parsed(_ text: String) throws -> [String: Any] {
    try #require(JSONSerialization.jsonObject(with: Data(text.utf8)) as? [String: Any]).mapValues {
      guard let number = $0 as? NSNumber, CFGetTypeID(number) != CFBooleanGetTypeID() else { return $0 }
      return NSNumber(value: number.doubleValue)
    }
  }

  @Test func `what Blood says`() throws {
    let wishes = [nil, wish("b2", 56), wish("b2", 0, go: 1, rtl: false, shift: true, menus: true)]
    #expect(try texts.prefix(3).map { try Wish.of(parsed($0)) } == wishes)
  }

  @Test func `what the view says`() {
    #expect([Word.at(book: "b2", page: 58), .middle(book: "b2"), .back(book: "b2")].map(\.text) == Array(texts[3..<6]))
  }

  @Test func `a wish that is not whole is refused`() throws {
    for text in texts.dropFirst(6) {
      let value = try parsed(text)
      #expect(throws: NotAWish.self, "\(text)") { try Wish.of(value) }
    }
  }

  @Test func `no number is too odd`() throws {
    var value = try parsed(texts[1])
    for page in [56.5, 1e300, -.infinity, .nan] {
      value["page"] = NSNumber(value: page)
      #expect(throws: NotAWish.self, "\(page)") { try Wish.of(value) }
    }
    // The back of the last of 199 pages is blank, and BLANK is -1.
    for page in [Int.min, -1, 199, .max] {
      let desk = Desk()
      _ = desk.show(wish("b2", page))
      #expect(desk.read("b2", wide: Array(repeating: false, count: 199)) == [.lie, .say(.at(book: "b2", page: 1))], "\(page)")
    }
  }

  @Test func `opening straight skips lift but still folds on close`() {
    let desk = Desk()
    _ = desk.still(false)
    #expect(desk.show(wish("b2", 10, straight: true)) == [.read(book: "b2")])
    #expect(desk.read("b2", wide: Array(repeating: false, count: 20)) == [.lie, .say(.at(book: "b2", page: 10))])
    #expect(desk.show(nil) == [.fold])
  }

  // ---------- whole conversations. DeskTest.kt runs the same file ----------

  @Test func `the desk answers as written`() throws {
    var scene = "", desk = Desk()
    for line in try lines("desk.txt") where !line.trimmingCharacters(in: .whitespaces).hasPrefix("#") {
      if line.first != " " {
        (scene, desk) = (line, Desk())
        continue
      }
      let step = line.split(separator: #/  +/#).map(String.init)
      try #require(answer(desk, to: step[0].split(separator: " ").map(String.init)) == Array(step.dropFirst()), "\(scene): \(step[0])")
    }
  }
}
