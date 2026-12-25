import Foundation
import ImageIO
import Testing
import UniformTypeIdentifiers
import zlib

@testable import Book

private func decode(_ data: Data, _ width: Int, _ height: Int, cover: Bool = false, whole: Bool = true) throws -> Pixels {
  try decodePage(Content(bytes: data, whole: whole), width: width, height: height, cover: cover)
}

/// Something that no compression can make small.
private func noise(_ x: Int, _ y: Int, _ c: Int) -> UInt8 {
  let mixed = UInt32(truncatingIfNeeded: x &* 374_761_393 &+ y &* 668_265_263 &+ c &* 2_246_822_519), again = (mixed ^ mixed >> 13) &* 1_274_126_177
  return UInt8(truncatingIfNeeded: again ^ again >> 16)
}

extension Pixels {
  fileprivate func at(_ x: Int, _ y: Int) -> [UInt8] { grey ? [bytes[y * width + x]] : Array(bytes[((y * width + x) * 4)...].prefix(3)) }
  fileprivate func row(_ y: Int) -> [UInt8] { let line = width * (grey ? 1 : 4); return Array(bytes[(y * line)..<((y + 1) * line)]) }
  /// How many rows at the end are the grey of a part that never came.
  fileprivate var missing: Int { (0..<height).reversed().prefix { y in (0..<width).allSatisfy { at($0, y).allSatisfy { $0 == 208 } } }.count }
}

struct DecodeTest {
  /// The numbers are worked out by hand from Decode.kt, for a sheet of 200 by 300.
  @Test(arguments: [
    (600, 900, 0..<200, 0..<300), (600, 880, 0..<200, 0..<300),  // 2 % off fills the sheet
    (600, 860, 0..<200, 6..<293), (600, 300, 0..<200, 100..<200),
    (600, 940, 4..<195, 0..<300), (100, 900, 83..<116, 0..<300), (1, 900, 99..<100, 0..<300),
    (20, 30, 0..<200, 0..<300),
  ])
  func `a page fills the sheet or gets paper around it`(width: Int, height: Int, across: Range<Int>, down: Range<Int>) throws {
    let p = try decode(saved(picture(width, height) { _, _ in [100] }), 200, 300)
    #expect(p.width == 200 && p.height == 300 && p.grey && p.bytes.count == 200 * 300)
    let wrong = (0..<300).flatMap { y in (0..<200).filter { p.at($0, y) != [across.contains($0) && down.contains(y) ? 100 : 255] } }
    #expect(wrong.isEmpty)
  }

  @Test func `a cover is trimmed, unless too much would go`() throws {
    // 280 of the 300 columns show, and the ten at each side are black.
    let edged = try decode(saved(picture(300, 420) { x, _ in [x < 10 || x >= 290 ? 0 : 100] }), 200, 300, cover: true)
    #expect(edged.bytes.allSatisfy { $0 == 100 })
    let tall = try decode(saved(picture(300, 420) { _, y in [y < 10 || y >= 410 ? 0 : 100] }), 300, 400, cover: true)
    #expect(tall.bytes.allSatisfy { $0 == 100 })
    let far = try decode(saved(picture(300, 520) { _, _ in [100] }), 200, 300, cover: true)
    #expect(far.row(150) == Array(repeating: 255, count: 13) + Array(repeating: 100, count: 173) + Array(repeating: 255, count: 14))

    let half = saved(picture(300, 420) { x, y in [noise(x, y, 0)] }, .jpeg), cut = half.prefix(half.count / 2)
    let trimmed = try decode(cut, 300, 400, cover: true), all = try decode(cut, 300, 420)
    #expect(trimmed.missing > 100 && (0..<400).allSatisfy { trimmed.row($0) == all.row($0 + 10) })
  }

  @Test func `a large JPEG is halved while decoding and still lands where it belongs`() throws {
    for width in [250, 500, 1000, 2100] {
      let p = try decode(saved(picture(width, width / 10 * 3) { x, _ in [UInt8(x * 256 / width)] }, .jpeg), 100, 30)
      let off = (3..<97).map { abs(Int(p.at($0, 15)[0]) - ($0 * 256 + 128) / 100) }.max()!
      #expect(off <= 2, "\(width) wide is off by \(off)")
    }
  }

  @Test(arguments: [
    (1, [0, 80, 160, 240]), (2, [80, 0, 240, 160]), (3, [240, 160, 80, 0]), (4, [160, 240, 0, 80]),
    (5, [0, 160, 80, 240]), (6, [160, 0, 240, 80]), (7, [240, 80, 160, 0]), (8, [80, 240, 0, 160]),
  ])
  func `a picture stands upright`(turn: Int, corners: [Int]) throws {
    for colour in [false, true] {
      let stored = picture(48, 32) { x, y in
        let v = UInt8((x < 24 ? 0 : 80) + (y < 16 ? 0 : 160))
        return colour ? [v, v / 2, 0] : [v]
      }
      let data = saved(stored, .jpeg, [kCGImagePropertyOrientation: turn, kCGImageDestinationLossyCompressionQuality: 1]), size = sizeOf(data)
      #expect(size == (turn > 4 ? Size(width: 32, height: 48) : Size(width: 48, height: 32)))
      let p = try decode(data, size!.width, size!.height), (w, h) = (p.width, p.height)
      let got = [(w / 4, h / 4), (w * 3 / 4, h / 4), (w / 4, h * 3 / 4), (w * 3 / 4, h * 3 / 4)].map { Int(p.at($0, $1)[0]) }
      #expect(p.grey != colour && zip(got, corners).allSatisfy { abs($0 - $1) <= 6 }, "\(got)")
    }
  }

  @Test(arguments: [CGColorSpace.genericGrayGamma2_2, CGColorSpace.linearGray])
  func `a grey picture keeps its stored values, whatever its profile says`(space: CFString) throws {
    for kind in [UTType.png, .jpeg, .tiff] {
      let p = try decode(saved(picture(256, 16, space) { x, _ in [UInt8(x)] }, kind, [kCGImageDestinationLossyCompressionQuality: 1]), 256, 16)
      #expect(p.grey && (0..<256).allSatisfy { abs(Int(p.at($0, 8)[0]) - $0) <= (kind == .jpeg ? 2 : 0) }, "\(kind)")
    }
  }

  @Test func `a colour is shown as sRGB`() throws {
    let wide = CGColor(colorSpace: CGColorSpace(name: CGColorSpace.displayP3)!, components: [200 / 255, 100 / 255, 50 / 255, 1])!
    let want = wide.converted(to: CGColorSpace(name: CGColorSpace.sRGB)!, intent: .defaultIntent, options: nil)!.components!.prefix(3).map { Int(($0 * 255).rounded()) }
    let p = try decode(saved(picture(8, 8, CGColorSpace.displayP3) { _, _ in [200, 100, 50] }), 8, 8)
    #expect(!p.grey && want[0] > 210 && zip(p.at(4, 4), want).allSatisfy { abs(Int($0) - $1) <= 1 }, "\(p.at(4, 4)) isn't \(want)")
    #expect(p.bytes[3] == 255)
  }

  @Test func `colour noise in a grey picture is no colour`() throws {
    let faint = try decode(saved(picture(40, 40) { _, _ in [100, 110, 105] }), 40, 40)
    #expect(faint.grey && faint.bytes.allSatisfy { $0 == 110 })
    #expect(try !decode(saved(picture(40, 40) { _, _ in [100, 111, 105] }), 40, 40).grey)
    #expect(try !decode(saved(picture(40, 40) { x, y in x == 39 && y == 32 ? [200, 0, 0] : [9, 9, 9] }), 40, 40).grey, "one red spot")
  }

  @Test func `paper shows where a picture is clear`() throws {
    for p in [picture(3, 2) { x, _ in [0, UInt8(x * 51)] }, picture(3, 2) { x, _ in [0, 0, 0, UInt8(x * 51)] }] {
      #expect(try decode(saved(p), 3, 2).bytes == [255, 204, 153, 255, 204, 153])
    }
    #expect(try decode(saved(picture(3, 2) { _, _ in [200, 0, 0, 0] }), 3, 2).bytes == Array(repeating: 255, count: 6))
  }

  @Test(arguments: [UTType.jpeg, .png], [1, 2, 3, 4])
  func `the part that never came is grey, and the rest is there`(kind: UTType, channels: Int) throws {
    if kind == .jpeg && channels % 2 == 0 { return }
    let data = saved(picture(320, 480) { x, y in (0..<channels).map { channels % 2 == 0 && $0 == channels - 1 ? 200 : noise(x, y, $0) } }, kind)
    let whole = try decode(data, 320, 480), half = data.prefix(data.count / 2)
    #expect(whole.missing == 0)
    for said in [false, true] {  // the archive may not know that the page was cut before it was packed
      let p = try decode(half, 320, 480, whole: said)
      #expect(p.grey == whole.grey && 200...330 ~= p.missing, "\(p.missing) rows are missing")
      #expect((0..<140).allSatisfy { p.row($0) == whole.row($0) })
    }
  }

  @Test func `a WebP shows what came of it too`() throws {
    let data = Data(base64Encoded: WEBP)!, whole = try decode(data, 64, 128)
    #expect(whole.missing == 0 && sizeOf(data.prefix(60)) == Size(width: 64, height: 128))
    for said in [false, true] {
      let p = try decode(data.prefix(219), 64, 128, whole: said)
      #expect(p.missing == 41 && (0..<64).allSatisfy { p.row($0) == whole.row($0) })
    }
    #expect(throws: (any Error).self, "not one row came") { try decode(data.prefix(90), 64, 128) }
    let lying = data.prefix(4) + [0, 0, 0, 7] + data[8..<16] + [0xf4, 0xff, 0xff, 6] + data[20...]
    #expect(sizeOf(lying) == nil, "it claims 112 MB")
  }

  /// The preview inside a photo has an end mark too.
  @Test func `an early end mark doesn't hide that the rest is missing`() throws {
    let data = saved(picture(320, 480) { x, y in [noise(x, y, 0)] }, .jpeg), rows = data.range(of: Data([0xff, 0xda]))!.lowerBound
    let cut = data.prefix(rows) + [0xff, 0xfe, 0, 4, 0xff, 0xd9] + data[rows...].prefix(2000)
    for said in [false, true] { #expect(try decode(cut, 320, 480, whole: said).missing > 400) }
  }

  @Test func `a black foot isn't taken for a missing one`() throws {
    let data = saved(picture(60, 90) { _, y in [y < 40 ? 100 : 0] })
    for junk in [0, 5000] { #expect(try decode(data + Data(count: junk), 60, 90).row(89) == Array(repeating: 0, count: 60), "\(junk) bytes behind its end") }
  }

  @Test func `nothing is an error, but a blank page is not`() throws {
    for kind in [UTType.png, .jpeg, .heic] {
      let blank = saved(picture(64, 96) { _, _ in [255, 255, 255] }, kind)
      #expect(try decode(blank, 64, 96).bytes.allSatisfy { $0 >= 254 }, "\(kind)")
      let full = saved(picture(320, 480) { x, y in (0..<3).map { noise(x, y, $0) } }, kind)
      for data in [Data(), Data("no picture".utf8), full.prefix(20), full.prefix(kind == .heic ? full.count / 2 : 200)] {
        #expect(throws: (any Error).self) { try decode(data, 64, 96) }
      }
    }
  }

  @Test func `a picture that is too big is refused before it is decoded`() throws {
    #expect(throws: NotAPage.self) { try decode(png(10_000, 6_001), 20, 30) }
    #expect(throws: NotAPage.self) { try decode(png(65_537, 8), 20, 30) }
    #expect(try decode(png(800, 60), 40, 3).bytes == Array(repeating: 0, count: 120))
    for side in [0x7fff_ffff, 0xffff_ffff] { #expect(throws: (any Error).self) { try decode(png(side, 8, claims: side), 20, 30) } }
  }

  @Test func `a notice has a frame and words in the middle`() {
    let p = notice(width: 600, height: 900, text: "Page 7 can't be shown.\nThe picture is damaged, or of a kind that iPadOS can't read.")
    #expect(p.width == 600 && p.height == 900 && p.grey && p.bytes.count == 540_000)
    for i in [14, 15] { #expect(p.at(300, i) == [136] && p.at(300, 899 - i) == [136] && p.at(i, 450) == [136] && p.at(599 - i, 450) == [136]) }
    #expect((0..<14).allSatisfy { p.row($0).allSatisfy { $0 == 255 } })
    let dark = p.bytes.indices.filter { p.bytes[$0] < 200 && 20..<580 ~= $0 % 600 && 20..<880 ~= $0 / 600 }, across = dark.map { $0 % 600 }, down = dark.map { $0 / 600 }
    #expect(across.min()! >= 75 && across.max()! < 525 && abs(across.min()! + across.max()! - 599) < 12, "\(across.min()!) to \(across.max()!)")
    #expect(abs(down.min()! + down.max()! - 899) < 24 && down.max()! - down.min()! > 60, "\(down.min()!) to \(down.max()!)")
    #expect(dark.map { p.bytes[$0] }.min() == 68)
    #expect(notice(width: 60, height: 20, text: "Far too much for a sheet that is as small as this one").bytes.count == 1200)
  }

  /// A black picture of one bit a pixel, whose first bytes may claim another size.
  private func png(_ width: Int, _ height: Int, claims: Int? = nil) -> Data {
    func big(_ x: Int) -> Data { withUnsafeBytes(of: UInt32(truncatingIfNeeded: x).bigEndian) { Data($0) } }
    func part(_ kind: String, _ b: Data) -> Data {
      let d = Data(kind.utf8) + b
      return big(b.count) + d + big(Int(d.withUnsafeBytes { crc32(0, $0.bindMemory(to: UInt8.self).baseAddress, uInt($0.count)) }))
    }
    let rows = Data(count: ((width + 7) / 8 + 1) * height)
    var room = compressBound(uLong(claims == nil ? rows.count : 0)), packed = Data(count: Int(room))
    packed.withUnsafeMutableBytes { out in
      rows.withUnsafeBytes { _ = compress(out.bindMemory(to: UInt8.self).baseAddress, &room, $0.bindMemory(to: UInt8.self).baseAddress, claims == nil ? uLong($0.count) : 0) }
    }
    return Data([0x89, 0x50, 0x4e, 0x47, 13, 10, 26, 10]) + part("IHDR", big(claims ?? width) + big(height) + Data([1, 0, 0, 0, 0])) + part("IDAT", packed.prefix(Int(room))) + part("IEND", Data())
  }
}

/// 64 by 128, in blocks of colour.
private let WEBP = "UklGRgoBAABXRUJQVlA4IP4AAADQBwCdASpAAIAAPrVSoU4nJCKjKBIKqOAWiU25Bg0B+GQBOgDdAMv8AGvYap5fk6Ik00RJQBYIST8fsbt//Xmz/vU4+wvDAAD+7ZRnf/y5L+Cn8mt73ny40gK47qp05AXVZcIm+GD0v6QIB4ZOqzOyoNmKFvTiIfNUqX1rZx8ZcM9SPBbHMybstKowC6AZXZ/lGuuYJJuwHpe1STDV5pTHGb1CAOrLJWu49wfNuTnFAFKDIl3UcppHKll48FDvhvH6zVHHDYLaK/asZMJye/OsUESnIO8MgI8FdtkiZokIXwl5sINimwwUVGzE6iWIqxUk4JiDeq9iA0Ot0AAAAA=="
