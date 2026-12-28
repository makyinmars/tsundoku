import Foundation
import Testing
import zlib

@testable import Book

private let cases = URL(filePath: #filePath).appending(path: "../../../../shared/files").standardized

/// The awkward archives, made once for all tests.
private let zips: [URL] = try! {
  let folder = URL.temporaryDirectory.appending(path: UUID().uuidString), make = Process()
  make.executableURL = URL(filePath: "/usr/bin/env")
  make.arguments = ["python3", cases.appending(path: "mkzips.py").path, folder.path]
  make.standardOutput = nil
  try make.run()
  make.waitUntilExit()
  return try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).sorted { $0.path < $1.path }
}()

private func rows(_ name: String) throws -> [[String]] {
  try String(contentsOf: cases.appending(path: name), encoding: .utf8).split(separator: "\n").filter { !$0.hasPrefix("#") }
    .map { $0.split(separator: "\t", omittingEmptySubsequences: false).map(String.init) }
}

private func entry(_ name: String, crc: Int = 0, size: Int = 0) -> Entry {
  Entry(name: name, raw: Array(name.utf8), method: 0, locked: false, crc: crc, packed: 0, size: size, header: 0)
}

/// Swift takes é for the same text whether it is one letter or two. Kotlin doesn't, so texts are compared by their bytes here.
private func same(_ a: String, _ b: String) -> Bool { a.utf8.elementsEqual(b.utf8) }

private func checksum(_ b: some ContiguousBytes) -> String {
  b.withUnsafeBytes { String(format: "%08lx", crc32(0, $0.bindMemory(to: UInt8.self).baseAddress, uInt($0.count))) }
}

/// java.util.Random, so that both sides damage the same places.
private struct Random {
  private var state: Int

  init(_ seed: Int) { state = seed ^ 0x5_deec_e66d }

  mutating func next(_ bound: Int) -> Int {
    while true {
      state = (state &* 0x5_deec_e66d &+ 11) & 0xffff_ffff_ffff
      let bits = state >> 17
      if bound & (bound - 1) == 0 { return (bits * bound) >> 31 }
      if bits - bits % bound + bound <= 1 << 31 { return bits % bound }
    }
  }
}

/// The cases are shared with the Kotlin side, so the two can't drift apart.
struct FilesTest {
  @Test func `pages come in reading order`() throws {
    var random = Random(1)
    for row in try rows("order.tsv") {
      let want = row.dropFirst().map { entry($0) }
      for _ in 0..<20 {
        let mixed = want.map { ($0, random.next(1 << 20)) }.sorted { $0.1 < $1.1 }.map(\.0)
        #expect(inOrder(mixed).map(\.raw) == want.map(\.raw), "\(row[0])")
      }
    }
  }

  @Test func `ComicInfo names the cover, unless it only says the first page`() throws {
    for row in try rows("front.tsv") {
      let want = row.dropFirst().map { entry($0) }
      #expect(inOrder(want, front: Int(row[0])).map(\.raw) == want.map(\.raw), "\(row[0])")
    }
  }

  @Test func `sides face each other as in the paper book`() throws {
    for row in try rows("sides.tsv") {
      let wide = row[1].split(separator: ",").compactMap { Int($0) }, shown = sides(wide: (0..<Int(row[0])!).map(wide.contains), shift: row[2] == "shift")
      let spreads = stride(from: 0, to: shown.count, by: 2).map { shown[$0..<$0 + 2].map { $0 == BLANK ? "." : "\($0)" }.joined(separator: ",") }
      #expect(spreads.joined(separator: " ") == row[3], "\(row)")
    }
  }

  @Test func `every small book pairs up`() {
    for count in 1...11 { for bits in 0..<(1 << count) { for shift in [false, true] {
      let wide = (0..<count).map { bits >> $0 & 1 == 1 }, shown = sides(wide: wide, shift: shift)
      let layout = Layout(wide: wide, rightToLeft: true, shift: shift), label: Comment = "\(wide) \(shift) \(shown)"
      #expect(shown.count % 2 == 0 && !stride(from: 0, to: shown.count, by: 2).contains { shown[$0] == BLANK && shown[$0 + 1] == BLANK }, label)
      let printed = shown.filter { $0 != BLANK }
      #expect(zip(printed, printed.dropFirst()).allSatisfy { $1 == $0 || $1 == $0 + 1 }, label)
      for page in 0..<count {
        let at = shown.indices.filter { shown[$0] == page }
        #expect(at.count == (page == 0 ? (wide[0] ? 3 : 1) : wide[page] ? 2 : 1), label)
        if wide[page], let side = at.dropLast().last { #expect(side % 2 == 0 && at.last == side + 1, label) }
        let turned = layout.turned(page), first = layout.page(turned: turned)
        #expect((page - 1...max(page, 1)).contains(first) && layout.turned(first) == turned, label)
      }
      #expect(layout.turned(count) == 0, "a page it doesn't have: \(label)")
      if wide.dropFirst().contains(false) { #expect(sides(wide: wide, shift: !shift) != shown, "shift does nothing: \(label)") }
    } } }
  }

  @Test func titles() throws {
    for row in try rows("titles.tsv") { #expect(same(titleOf(row[0]), row[1]), "\(row[0]) gave \(titleOf(row[0]))") }
  }

  @Test func `ComicInfo is read`() throws {
    func say(_ x: Any?) -> String { x.map { "\($0)" } ?? "null" }
    for row in try rows("comicinfo.tsv") {
      let kind = CFStringConvertIANACharSetNameToEncoding((row.count > 2 ? row[2] : "UTF-8") as CFString)
      let xml = try #require(row[0].data(using: String.Encoding(rawValue: CFStringConvertEncodingToNSStringEncoding(kind))))
      let got = comicInfo(xml).map { "\(say($0.title)) \(say($0.rightToLeft)) \(say($0.front))" } ?? "nothing"
      #expect(same(got, row[1]), "\(row) gave \(got)")
    }
    #expect(comicInfo(Data(("<ComicInfo/>" + String(repeating: " ", count: 1 << 20)).utf8)) == nil, "one that is too long")
  }

  @Test func `pictures are known by their first bytes`() throws {
    for row in try rows("heads.tsv") {
      let hex = Array(row[0]), bytes = stride(from: 0, to: hex.count, by: 2).map { UInt8(String(hex[$0..<$0 + 2]), radix: 16)! }
      #expect(startsLikePicture(Data(bytes)) == (row[1] == "yes"), "\(row[0])")
    }
  }

  @Test func `hidden files and what a Mac adds are no pictures`() throws {
    for row in try rows("names.tsv") { for name in row.dropFirst() { #expect(isPicture(name) == (row[0] == "yes"), "\(name)") } }
  }

  @Test func `an id depends on the pages alone`() throws {
    for row in try rows("ids.tsv") {
      func pages(_ name: String) -> [Entry] { row.dropFirst().map { let page = $0.split(separator: " "); return entry(name, crc: Int(page[0], radix: 16)!, size: Int(page[1])!) } }
      #expect(idOf(pages("a")) == row[0])
      #expect(idOf(pages("b").reversed()) == row[0])
    }
  }

  private func told(_ file: URL) throws -> String {
    var out = ""
    do {
      let cbz = try Cbz(file)
      for e in try cbz.entries() {
        out += "  \(e.name.replacingOccurrences(of: "\0", with: "\\0")) | "
        do {
          let c = try cbz.read(e)
          out += "\(c.bytes.count) bytes \(checksum(c.bytes))\(c.whole ? "" : " damaged")\n"
        } catch let why as NotAPage { out += "can't: \(why.message)\n" }
      }
    } catch let why as NotABook { out += "  refused: \(why.message)\n" }
    return out
  }

  @Test func `awkward archives give what they hold`() throws {
    let want = try String(contentsOf: cases.appending(path: "zips.txt"), encoding: .utf8), got = try zips.map { try $0.lastPathComponent + "\n" + told($0) }.joined()
    #expect(same(got, want), "\(got.split(separator: "\n").difference(from: want.split(separator: "\n")))")
  }

  private func plain() throws -> Cbz { try Cbz(#require(zips.first { $0.lastPathComponent == "plain.cbz" })) }

  @Test func `the first bytes can be read alone`() throws {
    let cbz = try plain()
    for e in try cbz.entries() {
      let c = try cbz.read(e, atMost: 32)
      #expect(c.bytes.count < e.size && !c.whole && startsLikePicture(c.bytes), "\(c.bytes.count) of the \(e.size) bytes of \(e.name)")
    }
  }

  @Test func `a partial read of a large packed entry stops at what was asked`() throws {
    for name in ["bomb_40mb.cbz", "bomb_97mb.cbz", "bomb_lying_size.cbz"] {
      let cbz = try Cbz(#require(zips.first { $0.lastPathComponent == name })), big = try #require(cbz.entries().first { $0.name == "2.png" })
      for limit in [32, 1 << 16] {
        let c = try cbz.read(big, atMost: limit)
        #expect(c.bytes.count == max(limit, 1024) && !c.whole, "\(name) atMost \(limit) gave \(c.bytes.count)")
      }
    }
  }

  @Test func `several threads read at once`() async throws {
    let cbz = try plain(), entries = try cbz.entries()
    let wrong = await withTaskGroup(of: Int.self) { group in
      for _ in 0..<4 { group.addTask { (0..<3000).filter { (try? cbz.read(entries[$0 % 3]).whole) != true }.count } }
      return await group.reduce(0, +)
    }
    #expect(wrong == 0)
  }

  @Test func `random damage never gives an unexpected error`() throws {
    var random = Random(7), all = ""
    let seeds = try zips.map { try Data(contentsOf: $0) }.filter { (1...5000).contains($0.count) }
    let file = URL.temporaryDirectory.appending(path: UUID().uuidString)
    for _ in 0..<5000 {
      var b = seeds[random.next(seeds.count)]
      for _ in 0...random.next(6) {
        let at = random.next(b.count)
        switch random.next(4) {
        case 0: b[at] = UInt8(random.next(256))
        case 1: b.removeSubrange((at + 1)...)
        case 2: for k in at..<min(at + 4, b.count) { b[k] = 255 }
        default: b.replaceSubrange((at + 1)..., with: seeds[random.next(seeds.count)])
        }
      }
      try b.write(to: file)
      all += try told(file)  // anything but NotABook and NotAPage comes through and fails the test
    }
    let want = try rows("damaged.txt")[0][0]
    #expect(checksum(Data(all.utf8)) == want)
  }

  private func size(_ text: String) -> [Int] { text.split(separator: "x").map { Int($0)! } }

  @Test func `a page is the same on every device`() throws {
    for row in try rows("shrink.tsv") {
      let from = size(row[0]), to = size(row[1]), grey = row[2] == "grey"
      var out = [UInt8](repeating: 0, count: to[0] * to[1] * (grey ? 1 : 4))
      let picture: Rows = { y, into in for (c, line) in into.enumerated() { for x in line.indices { line[x] = Int32((x * x + x * y + 2 * y * y + 90 * c) % 256) } } }
      shrink(picture, grey: grey, fromWidth: from[0], fromHeight: from[1], width: to[0], height: to[1], into: &out)
      #expect(checksum(out) == row[3], "\(row)")
    }
  }

  @Test func `paper stays white and a dot pattern keeps its tone`() {
    func shrunk(_ at: @escaping (Int, Int) -> Int32) -> [UInt8] {
      var out = [UInt8](repeating: 0, count: 80 * 120)
      shrink({ y, into in for x in into[0].indices { into[0][x] = at(x, y) } }, grey: true, fromWidth: 210, fromHeight: 311, width: 80, height: 120, into: &out)
      return out
    }
    #expect(shrunk { _, _ in 255 }.allSatisfy { $0 == 255 })
    let dots = shrunk { x, y in (x + y) % 2 == 0 ? 255 : 0 }
    #expect(abs(dots.reduce(0) { $0 + Double($1) } / Double(dots.count) - 127.5) < 1)
  }

  /// The same filter written down as plainly as possible, and the picture somewhere inside a larger one, as in the book.
  @Test func `every pixel counts for what it is worth`() {
    func weights(_ from: Int, _ to: Int) -> [[Double]] {
      let scale = Double(from) / Double(to)
      return (0..<to).map { i in
        let raw = (0..<from).map { u in
          let far = (Double(u) + 0.5 - (Double(i) + 0.5) * scale) / max(1, scale)
          return abs(far) >= 3 ? 0 : abs(far) < 1e-9 ? 1 : 3 * sin(.pi * far) * sin(.pi * far / 3) / (.pi * far * .pi * far)
        }
        return raw.map { $0 / raw.reduce(0, +) }
      }
    }
    func sum(_ share: [Double], _ of: [Double]) -> Double { zip(share, of).reduce(0) { $0 + $1.0 * $1.1 } }
    var random = Random(5)
    for (fromWidth, fromHeight) in [(70, 100), (24, 36), (24, 100), (9, 14), (2, 3)] { for step in [1, 4] {
      let from = (0..<min(step, 3)).map { _ in (0..<fromHeight).map { _ in (0..<fromWidth).map { _ in
        random.next(2) == 0 ? 255 : Double(random.next(256))
      } } }
      let length = 30 * step
      var out = [UInt8](repeating: 77, count: 40 * length)
      shrink({ y, into in for (c, line) in into.enumerated() { for x in line.indices { line[x] = Int32(from[c][y][x]) } } }, grey: step == 1,
        fromWidth: fromWidth, fromHeight: fromHeight, width: 24, height: 36, into: &out, stride: length, start: 2 * length + 3 * step)
      let across = weights(fromWidth, 24), down = weights(fromHeight, 36)
      let narrow = from.map { $0.map { row in across.map { sum($0, row) } } }  // every row at its new width
      for y in 0..<40 { for x in 0..<30 { for c in 0..<step {
        let inside = 2...37 ~= y && 3...26 ~= x
        let want = !inside ? 77 : c == 3 ? 255 : min(255, max(0, sum(down[y - 2], narrow[c].map { $0[x - 3] })))
        #expect(abs(Double(out[y * length + x * step + c]) - want) <= 1, "\(fromWidth) x \(fromHeight), byte \(c) at \(x), \(y)")
      } } }
    } }
  }

  @Test func `a cover loses its edges, unless they are too much of it`() throws {
    for row in try rows("trimmed.tsv") {
      let cover = size(row[0]), book = size(row[1]), shown = trimmed(cover[0], cover[1], toWidth: book[0], toHeight: book[1])
      #expect([shown.width, shown.height] == size(row[2]), "\(row)")
    }
  }
}
