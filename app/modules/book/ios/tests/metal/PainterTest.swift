import CoreGraphics
import Foundation
import ImageIO
import Metal
import Testing
import simd

@testable import Book

/// The number of the shelf's own picture of the cover, among those of the pages.
private let LENT = -2

private let drawn = URL(filePath: #filePath).appending(path: "../../../../shared/drawn").standardized

/// A frame as Drawn.kt writes it down. A side of a sheet says which picture it wears, where it starts in it, and how much of the width it shows.
private struct Moment: Decodable, CustomTestStringConvertible {
  struct Leaf: Decodable { let pose: SIMD3<Double>, lie: SIMD4<Float>, page: Bool, upper, lower: [Float]? }
  let name: String, camera: [SIMD4<Float>], dim, shade: Float, shadow: [Float], slabs: [[Float]], sheets: [Leaf]

  static let all = try! JSONDecoder().decode([Moment].self, from: Data(contentsOf: drawn.appending(path: "moments.json")))
  var testDescription: String { name }

  /// Every side is a face of its own here, so that what it wears can be found again.
  var picture: Picture {
    Picture(
      camera: simd_float4x4(camera), dim: dim, shade: shade,
      shadow: Shadow(left: shadow[0], right: shadow[1], half: shadow[2], blur: shadow[3], drop: shadow[4], strength: shadow[5]),
      slabs: slabs.map { Slab(angle: $0[0], x: $0[1], z: $0[2], from: $0[3], to: $0[4], reach: $0[5], tall: $0[6], paper: $0[7] == 1) },
      sheets: sheets.enumerated().map { i, s in
        Sheet(
          Pose(root: s.pose.x, top: s.pose.y, bottom: s.pose.z), s.lie.x, s.lie.y, s.lie.z, 2 * s.lie.w,
          s.upper.map { _ in .page(2 * i) }, s.lower.map { _ in .page(2 * i + 1) }, page: s.page)
      })
  }

  func wear(_ face: Face) -> [Float] {
    guard case .page(let side) = face else { return [] }
    return (side % 2 == 0 ? sheets[side / 2].upper : sheets[side / 2].lower) ?? []
  }
}

private func image(_ name: String) throws -> CGImage {
  let file = try #require(CGImageSourceCreateWithURL(drawn.appending(path: name) as CFURL, nil))
  return try #require(CGImageSourceCreateImageAtIndex(file, 0, nil))
}

/// The bytes as they are in the file, one for grey and four for colour.
private func pixels(_ name: String) throws -> Pixels {
  let image = try image(name), data = try #require(image.dataProvider?.data) as Data, line = image.width * image.bitsPerPixel / 8
  let bytes = (0..<image.height).flatMap { data[$0 * image.bytesPerRow..<$0 * image.bytesPerRow + line] }
  return Pixels(width: image.width, height: image.height, grey: image.bitsPerPixel == 8, bytes: bytes)
}

@Suite(.timeLimit(.minutes(1))) @MainActor struct PainterTest {
  private let album: Album, painter: Painter

  init() throws {
    album = try Album()
    painter = try Painter(device: album.device)
  }

  /// The bytes of a frame: blue, green, red and alpha of each pixel.
  private func frame(by painter: Painter, _ picture: Picture?, _ width: Int, _ height: Int, skin: (Face) -> Skin) throws -> [UInt8] {
    let what = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .bgra8Unorm, width: width, height: height, mipmapped: false)
    what.usage = .renderTarget
    what.storageMode = .shared
    let target = try #require(album.device.makeTexture(descriptor: what)), commands = try #require(album.device.makeCommandQueue()?.makeCommandBuffer())
    painter.draw(picture, into: target, with: commands, skin: skin)
    commands.commit()
    commands.waitUntilCompleted()
    #expect(commands.status == .completed)
    var bytes = [UInt8](repeating: 77, count: width * height * 4)
    target.getBytes(&bytes, bytesPerRow: width * 4, from: MTLRegionMake2D(0, 0, width, height), mipmapLevel: 0)
    return bytes
  }

  /// Everything agrees, also at the edges, because Drawn.kt puts the samples of a pixel where Metal has them. What is left is rounding: two
  /// bytes in a hundred may be off, one in a thousand by more than 1, and no more than a dozen by more than 4.
  @Test(arguments: Moment.all) private func `both painters draw the same`(_ m: Moment) async throws {
    let pictures = album.pictures, want = try pixels(m.name + ".png")
    let worn = m.sheets.flatMap { [$0.upper, $0.lower].compactMap { $0.map { Int($0[0]) } } }.filter { $0 >= 0 }
    pictures.lend(try image("pages/shelf.png"))
    pictures.show { try! pixels("pages/\($0).png") }
    pictures.want(worn)
    await album.ready(worn)

    let lent = try #require(pictures.lent)
    let got = try frame(by: painter, m.picture, want.width, want.height) { face in
      let wear = m.wear(face)
      return Skin(texture: Int(wear[0]) == LENT ? lent : pictures.texture(Int(wear[0])), start: wear[1], width: wear[2])
    }
    var off = [Int](repeating: 0, count: 256)  // how many bytes differ by so much. Red and blue have changed places
    for i in got.indices { off[abs(Int(got[i]) - Int(want.bytes[i % 2 == 0 ? i ^ 2 : i]))] += 1 }
    #expect(off[0] > got.count * 98 / 100 && off[2...].reduce(0, +) < got.count / 1000 && off[5...].reduce(0, +) <= 12, "\(off[...off.lastIndex { $0 > 0 }!])")
  }

  @Test func `without a picture one sees through the frame`() throws {
    #expect(try frame(by: painter, nil, 30, 20) { _ in fatalError() }.allSatisfy { $0 == 0 })
  }

  @Test func `the size may change with every frame`() throws {
    let picture = Moment.all[1].picture, blank = Skin(texture: album.pictures.texture(-1), start: 0, width: 1)
    for (width, height) in [(397, 223), (1, 1), (16384, 1), (2, 5000), (398, 223)] {
      let new = try Painter(device: album.device)
      #expect(try frame(by: painter, picture, width, height) { _ in blank } == frame(by: new, picture, width, height) { _ in blank }, "\(width) x \(height)")
    }
  }
}
