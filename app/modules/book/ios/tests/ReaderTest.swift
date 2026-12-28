import CoreGraphics
import Foundation
import Metal
import Testing

@testable import Book

/// Plain pages, as bright as they were asked to be wide, and a little brighter from page to page. The right half of a wide one is brighter
/// still. Each waits at the gate.
private struct Plain: Pages {
  let wide: [Bool]?, shape = 0.5
  let asked = Post<Int>(), gate = DispatchSemaphore(value: 0)
  let life: Life

  init(wide: [Bool] = Array(repeating: false, count: 8), _ end: @escaping @Sendable () -> Void = {}) { (self.wide, life) = (wide, Life(end)) }

  func page(_ index: Int, leafWidth: Int, leafHeight: Int) -> Pixels {
    asked.put(leafWidth)
    gate.wait()
    let left = UInt8(leafWidth + 5 * index), right = wide?[index] == true ? left + 20 : left
    return Pixels(width: 2, height: 2, grey: true, bytes: [left, right, left, right])
  }

  /// Lets everybody through, also those who come later.
  func open() { for _ in 0..<99 { gate.signal() } }
}

private let SLOT = Slot(x: 20, y: 40, wide: 30, tall: 60)
/// Pages 2 and 3 are on show.
private let THERE = Out.Open(book: "a", layout: Layout(wide: Array(repeating: false, count: 8), rightToLeft: true, shift: false), page: 3, lost: false)

@Suite(.timeLimit(.minutes(1))) @MainActor final class ReaderTest {
  private final class Heard { var news: [News] = [], wakes = 0 }
  private let heard: Heard, reader: Reader, device: MTLDevice, queue: MTLCommandQueue
  private var target: MTLTexture, now = 1000.0

  init() throws {
    let heard = Heard()
    self.heard = heard
    reader = Reader(Book(dp: 2, slop: 16), rate: { 60 }, wake: { heard.wakes += 1 }, tell: { heard.news.append($0) })
    device = try #require(MTLCreateSystemDefaultDevice())
    queue = try #require(device.makeCommandQueue())
    target = try #require(device.makeTexture(descriptor: .texture2DDescriptor(pixelFormat: .bgra8Unorm, width: 1, height: 1, mipmapped: false)))
    try resize(400, 300)
  }

  private func resize(_ width: Int, _ height: Int) throws {
    let what = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .bgra8Unorm, width: width, height: height, mipmapped: false)
    what.usage = .renderTarget
    what.storageMode = .shared
    target = try #require(device.makeTexture(descriptor: what))
    reader.resized(width, height)
  }

  private func created() throws { reader.created(device, try Painter(device: device)) }

  /// Draws a frame as the loop does. True asks for another one.
  @discardableResult private func frame() throws -> Bool {
    try Task.checkCancellation()  // a test that goes round for ever doesn't end at its time limit by itself
    let commands = try #require(queue.makeCommandBuffer())
    now += 1.0 / 60
    let more = reader.draw(now, into: target, with: commands)
    commands.commit()
    commands.waitUntilCompleted()
    reader.shown()
    return more
  }

  /// Pages arrive between the frames. The last frame shows the news.
  private func frames(until done: () -> Bool) async throws {
    while !done() {
      try frame()
      await Task.yield()
    }
    try frame()
  }

  /// Blue, green, red and alpha at a spot of the last frame.
  private func color(_ x: Int, _ y: Int) -> [UInt8] {
    var bytes = [UInt8](repeating: 77, count: 4)
    target.getBytes(&bytes, bytesPerRow: 4, from: MTLRegionMake2D(x, y, 1, 1), mipmapLevel: 0)
    return bytes
  }

  /// How bright the middles of the left and the right page are.
  private var spread: [UInt8] { [color(target.width / 4, 150)[0], color(target.width * 3 / 4, 150)[0]] }

  @Test func `a book waits for late pages with its cover shut, and opens when they come`() async throws {
    let pages = Plain(), red = CGColor(srgbRed: 1, green: 0, blue: 0, alpha: 1)
    let canvas = try #require(CGContext(
      data: nil, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
      bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
    canvas.setFillColor(red)
    canvas.fill(CGRect(x: 0, y: 0, width: 1, height: 1))
    try created()
    reader.take(pages)
    reader.lift(THERE, { SLOT }, canvas.makeImage())
    #expect(!reader.seen)
    #expect(try frame())
    #expect(reader.seen && color(35, 70) == [0, 0, 255, 255] && color(35, 30) == [0, 0, 0, 0] && color(200, 150) == [0, 0, 0, 0])
    for _ in 0..<120 { try frame() }
    #expect(heard.news.isEmpty && color(200, 150) == [0, 0, 255, 255])
    pages.open()
    try await frames { heard.wakes == 8 }
    #expect(color(200, 150)[0] > 100)  // the cover is big now, so it wears its own page and not the shelf's small picture
    try await frames { !heard.news.isEmpty }
    #expect(heard.news == [.opened] && spread == [165, 160])
  }

  @Test func `at a new size the old pictures stay until the new ones have come`() async throws {
    let pages = Plain()
    try created()
    reader.take(pages)
    reader.lie(THERE)
    #expect(try !frame())
    for _ in 0..<8 { pages.gate.signal() }
    try await frames { heard.wakes == 8 }
    #expect(heard.news == [.opened] && spread == [165, 160])
    #expect(try pages.asked.take(8) == Array(repeating: 150, count: 8))
    try resize(200, 300)
    #expect(try !frame())
    #expect(spread == [165, 160])
    pages.open()
    try await frames { heard.wakes == 16 }
    #expect(spread == [115, 110])
  }

  @Test func `a book may go home while its pages are still being read`() async throws {
    let ended = Post<Void>()
    var pages: Plain? = Plain { ended.put(()) }
    let gate = try #require(pages).gate
    try created()
    reader.take(try #require(pages))
    reader.lift(THERE, { SLOT }, nil)
    for _ in 0..<30 { try frame() }
    reader.fold { SLOT }
    while try frame() {}
    #expect(heard.news == [.home] && reader.seen)
    reader.away()
    #expect(!reader.seen)
    #expect(try !frame())
    #expect(!reader.seen && color(35, 70) == [0, 0, 0, 0])
    pages = nil
    for _ in 0..<2 { gate.signal() }  // these two had begun
    _ = try ended.take(1)
    await withCheckedContinuation { go in DispatchQueue.main.async { go.resume() } }
    #expect(heard.wakes == 0)
  }

  @Test func `a book from left to right has its pages the other way round, but not the halves of a wide one`() async throws {
    let wide = [true, true, false, false], pages = Plain(wide: wide)
    pages.open()
    try created()
    reader.take(pages)
    for (page, there) in [(0, [150, 170]), (1, [155, 175]), (2, [160, 165])] as [(Int, [UInt8])] {
      reader.lie(Out.Open(book: "a", layout: Layout(wide: wide, rightToLeft: false, shift: false), page: page, lost: false))
      try await frames { spread == there }
      #expect(color(48, 150) == [0, 0, 0, 255])  // nothing sticks out beside the page
    }
  }

  @Test func `neither a rest nor a late frame counts as motion`() async throws {
    let pages = Plain()
    pages.open()
    try created()
    reader.take(pages)
    reader.lie(THERE)
    try await frames { !heard.news.isEmpty }
    /// A tap at `x` turns a page. This many frames later it lies flat.
    func turn(_ x: Double, late: Double = 0) throws -> Int {
      reader.touch { $0.down(x, 150, now) }
      reader.touch { $0.up(now + 0.01) }
      var n = 1
      while try frame() {
        n += 1
        if n == 5 { now += late }
      }
      return n
    }
    let n = try turn(10)
    now += 60
    #expect(try turn(390) == n && turn(10, late: 60) > n - 4)
  }

  @Test func `a book that is to lie open at once leaves its slot to the shelf until its pages have come`() async throws {
    let pages = Plain()
    try created()
    reader.take(pages)
    reader.lift(THERE, { SLOT }, nil)
    try frame()
    reader.lie(THERE)
    #expect(!reader.seen)
    #expect(try !frame())
    #expect(!reader.seen && color(35, 70) == [0, 0, 0, 0])
    pages.open()
    try await frames { !heard.news.isEmpty }
    #expect(reader.seen && spread == [165, 160])
  }

  @Test func `a book that lies open before the GPU is ready shows its pages afterwards`() async throws {
    let pages = Plain()
    pages.open()
    reader.take(pages)
    reader.lie(THERE)
    #expect(try !frame())
    try created()
    try await frames { !heard.news.isEmpty }
    #expect(heard.news == [.opened] && spread == [165, 160])
  }

  @Test func `edge taps can be disabled or swapped, and putAway clears stale news`() async throws {
    let pages = Plain()
    pages.open()
    try created()
    reader.take(pages)
    reader.lie(THERE)
    try await frames { !heard.news.isEmpty }
    heard.news.removeAll()

    // With edge taps off, edge taps do nothing while middle tap still asks for menus.
    reader.edgeTaps = false
    reader.touch { $0.down(10, 150, now); $0.up(now + 0.01) }
    reader.touch { $0.down(390, 150, now + 0.1); $0.up(now + 0.11) }
    #expect(heard.news.isEmpty)
    reader.touch { $0.down(200, 150, now + 0.2); $0.up(now + 0.21) }
    #expect(heard.news == [.middle])
    heard.news.removeAll()

    // With edge taps on and swapped, right edge (390) turns forward (leaf 1 -> 2) and left edge (10) turns back (2 -> 1) in RTL.
    reader.edgeTaps = true
    reader.swapTaps = true
    reader.touch { $0.down(390, 150, now + 0.3); $0.up(now + 0.31) }
    #expect(heard.news == [.place(2)])
    heard.news.removeAll()
    reader.touch { $0.down(10, 150, now + 0.4); $0.up(now + 0.41) }
    #expect(heard.news == [.place(1)])
    heard.news.removeAll()

    // Stale .home from closing before drawing is cleared by away().
    let book = Book(dp: 2, slop: 16)
    book.room(400, 300, tall: 1.5)
    book.lay(leaves: 10, place: 3)
    book.close { SLOT }
    #expect(book.news == [.home])
    book.putAway()
    #expect(book.news.isEmpty)
  }
}
