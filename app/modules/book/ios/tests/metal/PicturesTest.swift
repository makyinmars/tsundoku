import CoreGraphics
import Foundation
import Metal
import Testing

@testable import Book

/// Pictures on this Mac's GPU, with a way to wait for them.
@MainActor struct Album {
  let device: MTLDevice, pictures: Pictures
  private let came: AsyncStream<Void>

  init() throws {
    let (came, tell) = AsyncStream.makeStream(of: Void.self)
    self.came = came
    device = try #require(MTLCreateSystemDefaultDevice())
    pictures = try #require(Pictures(device: device) { tell.yield() })
  }

  func ready(_ pages: [Int]) async { for await _ in came where pictures.ready(pages) { return } }
}

/// The bytes of a texture, in one of its sizes.
private func bytes(_ of: MTLTexture, level: Int = 0) -> [UInt8] {
  let width = max(1, of.width >> level), height = max(1, of.height >> level), line = width * (of.pixelFormat == .r8Unorm ? 1 : 4)
  var out = [UInt8](repeating: 77, count: line * height)
  of.getBytes(&out, bytesPerRow: line, from: MTLRegionMake2D(0, 0, width, height), mipmapLevel: level)
  return out
}

private func plain(_ v: Int) -> Pixels { Pixels(width: 2, height: 3, grey: true, bytes: Array(repeating: UInt8(v), count: 6)) }

@Suite(.timeLimit(.minutes(1))) @MainActor struct PicturesTest {
  private let album: Album
  private var pictures: Pictures { album.pictures }

  init() throws { album = try Album() }

  private func shows(_ page: Int) -> [UInt8] { Array(bytes(pictures.texture(page)).prefix(4)) }

  @Test func `a page is blank paper until its picture has come`() async {
    let gate = DispatchSemaphore(value: 0)
    pictures.show { gate.wait(); return plain($0) }
    pictures.want([3])
    #expect(shows(3) == [0xf4, 0xf2, 0xec, 0xff] && !pictures.ready([3]))
    gate.signal()
    await album.ready([3])
    pictures.want([3, 4])
    #expect(shows(3) == [3, 3, 3, 3] && shows(4) == [0xf4, 0xf2, 0xec, 0xff])
    gate.signal()
    await album.ready([4])
    #expect(shows(4) == [4, 4, 4, 4])
  }

  @Test func `a page that nobody wants is let go, and is loaded again when it comes back`() async {
    pictures.show(plain)
    pictures.want([1, 2])
    await album.ready([1, 2])
    pictures.want([2])
    #expect(!pictures.ready([1]) && pictures.ready([2]))
    pictures.want([2, 1])
    await album.ready([1])
  }

  @Test func `a late picture of another book does no harm`() async {
    let third = DispatchSemaphore(value: 0)
    pictures.show { if $0 == 2 { third.signal() }; return plain(1) }
    pictures.want([0, 1, 2])
    // A worker begins the third page once it has sent off another, which can't arrive while this thread is held.
    func hold() -> Bool { third.wait(timeout: .now() + 10) == .success }
    #expect(hold())
    pictures.show { _ in plain(2) }
    await withCheckedContinuation { go in DispatchQueue.main.async { go.resume() } }
    #expect(!pictures.ready([0]) && !pictures.ready([1]))
    pictures.want([0])
    await album.ready([0])
    #expect(shows(0) == [2, 2, 2, 2])
  }

  @Test func `of many page sizes in a row, those in between are never loaded`() throws {
    let started = Post<Int>(), gate = DispatchSemaphore(value: 0)
    for size in 1...9 {
      pictures.show { _ in started.put(size); gate.wait(); return plain(size) }
      pictures.want([0, 1])
      if size == 1 { #expect(try started.take(2) == [1, 1]) }  // nothing can stop these
      Thread.sleep(forTimeInterval: 0.01)  // enough for a third load to begin
    }
    for _ in 0..<4 { gate.signal() }
    #expect(try started.take(2) == [9, 9])
  }

  @Test func `a book that is put away loads nothing more`() throws {
    let started = Post<Int>(), ended = Post<Void>(), gate = DispatchSemaphore(value: 0)
    pictures.show { [life = Life { ended.put(()) }] page in
      withExtendedLifetime(life) { started.put(page); gate.wait() }
      return plain(page)
    }
    pictures.want([0, 1, 2, 3])
    #expect(try started.take(2).sorted() == [0, 1])
    pictures.show(nil)
    for _ in 0..<4 { gate.signal() }
    _ = try ended.take(1)
    started.put(-1)
    #expect(try started.take(1) == [-1])
  }

  @Test func `a picture that can't be made becomes blank paper, and nobody waits for it`() async {
    let sizes = [(0, 4), (4, 0), (16385, 1)]
    pictures.show { n in Pixels(width: sizes[n].0, height: sizes[n].1, grey: true, bytes: Array(repeating: 9, count: 16385)) }
    pictures.want([0, 1, 2])
    await album.ready([0, 1, 2])
    #expect((0..<3).allSatisfy { shows($0) == [0xf4, 0xf2, 0xec, 0xff] })
  }

  @Test func `the shelf's own cover stands in until the page has come, and is the better one while it is small`() async throws {
    let red = CGColor(srgbRed: 1, green: 0, blue: 0, alpha: 1), blue = CGColor(srgbRed: 0, green: 0, blue: 1, alpha: 1)
    let canvas = try #require(CGContext(
      data: nil, width: 1, height: 2, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
      bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue))
    for (y, color) in [blue, red].enumerated() {  // its rows count from the bottom
      canvas.setFillColor(color)
      canvas.fill(CGRect(x: 0, y: y, width: 1, height: 1))
    }
    #expect(!pictures.lends(small: true))
    pictures.lend(canvas.makeImage())
    #expect(bytes(try #require(pictures.lent)) == [255, 0, 0, 255, 0, 0, 255, 255])
    #expect(pictures.lends(small: false) && pictures.lends(small: true))
    pictures.show(plain)
    pictures.want([0])
    await album.ready([0])
    #expect(!pictures.lends(small: false) && pictures.lends(small: true))
    pictures.show(nil)
    #expect(pictures.lends(small: false))
    pictures.lend(nil)
    #expect(!pictures.lends(small: true))
  }

  /// It makes each from the one before, as we do, so what rounding adds may grow by one from size to size.
  @Test(arguments: [true, false]) func `the smaller sizes are like the GPU's own`(grey: Bool) async throws {
    let sizes = [(1, 1), (1, 9), (2, 1), (64, 32), (149, 223), (300, 7)]
    pictures.show { n in
      let (width, height) = sizes[n]
      return Pixels(width: width, height: height, grey: grey, bytes: (0..<width * height * (grey ? 1 : 4)).map { UInt8(truncatingIfNeeded: $0 * $0 * 7 + $0 / 5) })
    }
    pictures.want(Array(sizes.indices))
    await album.ready(Array(sizes.indices))
    for n in sizes.indices {
      let ours = pictures.texture(n), theirs = try #require(album.device.makeTexture(descriptor: .texture2DDescriptor(
        pixelFormat: ours.pixelFormat, width: ours.width, height: ours.height, mipmapped: true)))
      theirs.replace(region: MTLRegionMake2D(0, 0, ours.width, ours.height), mipmapLevel: 0, withBytes: bytes(ours), bytesPerRow: ours.width * (grey ? 1 : 4))
      if ours.mipmapLevelCount > 1 {
        let commands = try #require(album.device.makeCommandQueue()?.makeCommandBuffer()), encoder = try #require(commands.makeBlitCommandEncoder())
        encoder.generateMipmaps(for: theirs)
        encoder.endEncoding()
        commands.commit()
        await commands.completed()
      }
      #expect(ours.mipmapLevelCount == theirs.mipmapLevelCount)
      for level in 0..<ours.mipmapLevelCount {
        let most = zip(bytes(ours, level: level), bytes(theirs, level: level)).map { abs(Int($0) - Int($1)) }.max()!
        #expect(most <= level, "\(ours.width) x \(ours.height), level \(level)")
      }
    }
  }
}
