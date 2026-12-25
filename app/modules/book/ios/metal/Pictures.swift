import CoreGraphics
import Foundation
import Metal

/// Page pictures as textures, made for the size a page has on screen. No frame ever waits for one: the loader's threads decode, make the
/// smaller sizes and write them all, and the GPU has no part in it. So a page is whole even if it comes while the app is in the background,
/// where iPadOS refuses the GPU. Everything here is called on the main thread.
final class Pictures {
  private let device: MTLDevice
  private let arrived: () -> Void
  private var loader: PageLoader<MTLTexture?>?
  /// Every book and page size has a loader of its own, but these load for all. What has begun can't be stopped, and while somebody drags a
  /// window's corner the size changes with every frame.
  private let workers = (0..<2).map { _ in DispatchQueue(label: "pages", qos: .userInitiated) }

  /// The pages that have come. Both halves of a wide page are in one picture.
  private var textures: [Int: MTLTexture] = [:]
  /// Goes up with every new book and page size. Pictures still on their way are the wrong ones then.
  private var round = 0
  private let blank: MTLTexture
  /// The shelf's own picture of the cover. It is there at once, and at the size of the slot it is the better one.
  private(set) var lent: MTLTexture?

  init?(device: MTLDevice, arrived: @escaping () -> Void) {
    guard let blank = device.texture(Pixels(width: 1, height: 1, grey: false, bytes: [0xf4, 0xf2, 0xec, 0xff])) else { return nil }
    self.device = device
    self.arrived = arrived
    self.blank = blank
  }

  /// Another book, another page size, or no book: everything starts over. `load` makes the picture of a page, on other threads.
  func show(_ load: ((Int) -> Pixels)?) {
    loader?.close()
    textures = [:]
    round += 1
    let made = round
    loader = load.map { load in
      PageLoader(workers: workers, load: { [device] in device.texture(load($0)) }) { [weak self] page, texture in
        DispatchQueue.main.async {
          guard let self, made == self.round else { return }
          self.textures[page] = texture ?? self.blank
          self.arrived()
        }
      }
    }
  }

  /// The pages needed now, most urgent first. The rest is let go.
  func want(_ pages: [Int]) {
    textures = textures.filter { pages.contains($0.key) }
    loader?.want(pages)
  }

  /// The picture's texture, or blank paper until it is there.
  func texture(_ page: Int) -> MTLTexture { textures[page] ?? blank }

  func lend(_ copy: CGImage?) { lent = copy.flatMap(pixels).flatMap(device.texture) }

  func lends(small: Bool) -> Bool { lent != nil && (small || textures[0] == nil) }

  func ready(_ pages: [Int]) -> Bool { pages.allSatisfy { textures[$0] != nil } }
}

private func pixels(_ of: CGImage) -> Pixels? {
  guard let space = CGColorSpace(name: CGColorSpace.sRGB), let canvas = CGContext(
    data: nil, width: of.width, height: of.height, bitsPerComponent: 8, bytesPerRow: of.width * 4, space: space,
    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
  else { return nil }
  canvas.draw(of, in: CGRect(x: 0, y: 0, width: of.width, height: of.height))
  return canvas.data.map { Pixels(width: of.width, height: of.height, grey: false, bytes: Array(UnsafeRawBufferPointer(start: $0, count: of.width * of.height * 4))) }
}

extension MTLDevice {
  /// A picture and all its smaller sizes.
  fileprivate func texture(_ picture: Pixels) -> MTLTexture? {
    let sides = 1...16384  // Metal ends the app over any other
    guard sides ~= picture.width && sides ~= picture.height else { return nil }
    let what = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: picture.grey ? .r8Unorm : .rgba8Unorm, width: picture.width, height: picture.height, mipmapped: true)
    if picture.grey { what.swizzle = MTLTextureSwizzleChannels(red: .red, green: .red, blue: .red, alpha: .one) }
    guard let texture = makeTexture(descriptor: what) else { return nil }
    var p = picture
    for level in 0..<texture.mipmapLevelCount {
      if level > 0 { p = half(p) }
      texture.replace(region: MTLRegionMake2D(0, 0, p.width, p.height), mipmapLevel: level, withBytes: p.bytes, bytesPerRow: p.width * (p.grey ? 1 : 4))
    }
    return texture
  }
}

/// A picture at half its size, as the GPU itself would make it: each pixel is mixed from the four around its middle. Where a side is even these count alike.
private func half(_ p: Pixels) -> Pixels {
  /// The first of the two pixels that go into each new one, and how much the second counts, out of 256.
  func near(_ from: Int, _ to: Int) -> [(first: Int, share: Int)] {
    (0..<to).map { i in
      let at = ((2 * i + 1) * from * 256 / to + 1) / 2 - 128
      return (at >> 8, at & 255)
    }
  }
  let width = max(1, p.width / 2), height = max(1, p.height / 2), step = p.grey ? 1 : 4, line = p.width * step
  let across = near(p.width, width), down = near(p.height, height)
  let bytes = [UInt8](unsafeUninitializedCapacity: width * height * step) { out, count in
    p.bytes.withUnsafeBufferPointer { from in
      withUnsafeTemporaryAllocation(of: UInt16.self, capacity: line) { mixed in  // two rows in one
        for (y, share) in down {
          let v = UInt16(share), upper = y * line, lower = p.height > 1 ? upper + line : upper
          for i in 0..<line { mixed[i] = UInt16(from[upper + i]) &* (256 - v) &+ UInt16(from[lower + i]) &* v }
          for (x, share) in across {
            let u = UInt32(share), left = x * step, right = p.width > 1 ? left + step : left
            for c in 0..<step {
              out[count] = UInt8(truncatingIfNeeded: (UInt32(mixed[left + c]) &* (256 - u) &+ UInt32(mixed[right + c]) &* u &+ 1 << 15) >> 16)
              count += 1
            }
          }
        }
      }
    }
  }
  return Pixels(width: width, height: height, grey: p.grey, bytes: bytes)
}
