import CoreText
import Foundation
import ImageIO
import UniformTypeIdentifiers

/// A picture ready to upload: rows from the top with no gaps, one byte a pixel for grey or four for colour.
struct Pixels { let width, height: Int, grey: Bool, bytes: [UInt8] }

struct Size: Equatable { let width, height: Int }

private let PAPER: UInt8 = 255
private let MISSING: Int32 = 208  // the part of a cut-off picture that never came
private let MOST_PIXELS = 60_000_000
private let LONGEST = 1 << 16  // a damaged file can claim any size, and scaling needs memory for each row and column
private let MOST_BYTES = 96 << 20

/// A picture's upright size, read from its first bytes without decoding it. Nil if this device can't read it.
func sizeOf(_ data: Data) -> Size? {
  autoreleasepool { CGImageSourceCreateWithData(filled(data) as CFData, nil).flatMap(sizeOf) }
}

private func sizeOf(_ source: CGImageSource) -> Size? {
  let width = number(source, kCGImagePropertyPixelWidth), height = number(source, kCGImagePropertyPixelHeight)
  if width <= 0 || height <= 0 { return nil }
  return number(source, kCGImagePropertyOrientation) > 4 ? Size(width: height, height: width) : Size(width: width, height: height)  // on its side
}

private func number(_ source: CGImageSource, _ key: CFString) -> Int {
  (CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any])?[key] as? Int ?? 0
}

/// ImageIO opens no WebP whose end is missing, unless it is filled up to the length that its first bytes name.
private func filled(_ data: Data) -> Data {
  guard data.starts(with: "RIFF".utf8) else { return data }
  let named = 8 + data.dropFirst(4).prefix(4).reversed().reduce(0) { $0 << 8 | Int($1) }
  return data.count < named && named < MOST_BYTES ? data + Data(repeating: 255, count: named - data.count) : data
}

/// Decodes a page to exactly `width` by `height`, with paper around it where its shape differs. A `cover` is trimmed instead.
func decodePage(_ page: Content, width: Int, height: Int, cover: Bool) throws -> Pixels {
  try autoreleasepool {
    let data = filled(page.bytes)
    guard let source = CGImageSourceCreateWithData(data as CFData, nil), let from = sizeOf(source) else { throw CocoaError(.fileReadCorruptFile) }
    if max(from.width, from.height) > LONGEST || from.width * from.height > MOST_PIXELS { throw NotAPage(message: "too big") }
    let fit = fitted(from, width, height), kind = CGImageSourceGetType(source).flatMap { UTType($0 as String) }
    // Only JPEG halves cleanly while decoding, and only with room to spare for the real scaling after it. ImageIO stops at an eighth.
    var sample = 1
    while kind == .jpeg && sample < 8 && from.width >= fit.width * sample * 5 / 2 { sample *= 2 }
    let options = [
      kCGImageSourceShouldCache: false, kCGImageSourceSubsampleFactor: sample,
      kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
    ] as CFDictionary
    // Only a thumbnail comes upright. Without a limit it is as large as the picture.
    let turned = number(source, kCGImagePropertyOrientation) > 1
    guard let image = turned ? CGImageSourceCreateThumbnailAtIndex(source, 0, options) : CGImageSourceCreateImageAtIndex(source, 0, options)
    else { throw CocoaError(.fileReadCorruptFile) }
    let drawn = try draw(image)

    var end = image.height
    // ImageIO takes a file for whole even if its end is missing. The preview inside a JPEG has an end mark too, so there only the last bytes count.
    let mark = kind == .jpeg ? Data([0xff, 0xd9]) : kind == .png ? Data("IEND".utf8) : nil, last = kind == .jpeg ? data.suffix(1 << 10) : data
    let cut = !page.whole || data.count > page.bytes.count || mark.map { last.range(of: $0, options: .backwards) == nil } ?? false
    if cut || drawn.bytes.allSatisfy({ $0 == PAPER }) {
      // HEIC, AVIF and JPEG XL draw nothing then, and nobody says so. Only the raw bytes are missing too.
      guard let raw = image.dataProvider?.data as Data? else { throw CocoaError(.fileReadCorruptFile) }
      if cut { end = rowsThatCame(image, raw, blank: kind == .jpeg ? 128 : 0) }
      if end == 0 { throw CocoaError(.fileReadCorruptFile) }
    }
    if !cover { return place(drawn, Size(width: image.width, height: image.height), fit, width, height, end) }
    let (wide, high) = trimmed(image.width, image.height, toWidth: width, toHeight: height), middle = Size(width: wide, height: high)
    return place(drawn, middle, fitted(middle, width, height), width, height, end)
  }
}

/// ImageIO leaves rows that never came at 128 in a JPEG, and at zero in anything else. The fourth byte of a colour is no colour.
private func rowsThatCame(_ image: CGImage, _ raw: Data, blank: UInt8) -> Int {
  let used = (image.width * image.bitsPerPixel + 7) / 8, fourth = blank == 0 || image.bitsPerPixel < 32 ? blank : 255
  if raw.count < image.bytesPerRow * image.height { return image.height }
  return raw.withUnsafeBytes { raw in
    var end = image.height
    while end > 0 && (0..<used).allSatisfy({ raw[(end - 1) * image.bytesPerRow + $0] == ($0 % 4 == 3 ? fourth : blank) }) { end -= 1 }
    return end
  }
}

/// The picture at its own size on paper, one byte a pixel for a grey file.
func draw(_ image: CGImage) throws -> Pixels {
  let (width, height) = (image.width, image.height), grey = image.colorSpace?.model == .monochrome, step = grey ? 1 : 4
  let space = CGColorSpace(name: grey ? CGColorSpace.genericGrayGamma2_2 : CGColorSpace.sRGB)!
  var bytes = [UInt8](repeating: PAPER, count: width * height * step)
  // A grey picture keeps its stored values, as on Android. Its profile would make them darker or lighter.
  let shown = grey ? image.copy(colorSpace: space) : image
  let info = grey ? CGImageAlphaInfo.none : .noneSkipLast
  try bytes.withUnsafeMutableBytes {
    guard let shown, let canvas = CGContext(
      data: $0.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * step, space: space, bitmapInfo: info.rawValue)
    else { throw CocoaError(.fileReadCorruptFile) }
    canvas.draw(shown, in: CGRect(x: 0, y: 0, width: width, height: height))
  }
  return Pixels(width: width, height: height, grey: grey, bytes: bytes)
}

/// The largest size of the same shape that fits. A shape that is nearly right fills the page instead of leaving slivers.
private func fitted(_ from: Size, _ width: Int, _ height: Int) -> Size {
  let stretch = Double(from.width) * Double(height) / (Double(from.height) * Double(width))
  if abs(stretch - 1) < 0.03 { return Size(width: width, height: height) }
  if stretch > 1 { return Size(width: width, height: max(1, Int((Double(height) / stretch).rounded()))) }
  return Size(width: max(1, Int((Double(width) * stretch).rounded())), height: height)
}

/// Scales the `middle` of a picture to `fit`, and puts that in the middle of the paper. Rows from `end` on never came.
private func place(_ p: Pixels, _ middle: Size, _ fit: Size, _ width: Int, _ height: Int, _ end: Int) -> Pixels {
  let left = (p.width - middle.width) / 2, top = (p.height - middle.height) / 2
  return p.bytes.withUnsafeBufferPointer { b in
    let plain = p.grey || stride(from: top, to: top + middle.height, by: 16).allSatisfy { y in
      (left..<left + middle.width).allSatisfy { isGrey(b, (y * p.width + $0) * 4) }
    }
    let from = p.grey ? 1 : 4, step = plain ? 1 : 4, first = plain && !p.grey ? 1 : 0  // green, if all three are the same
    let rows: Rows = { y, into in
      for (c, plane) in into.enumerated() {
        if top + y >= end { plane.update(repeating: MISSING); continue }
        let at = ((top + y) * p.width + left) * from + first + c
        for x in plane.indices { plane[x] = Int32(b[at + x * from]) }
      }
    }
    var out = [UInt8](repeating: PAPER, count: width * height * step)
    let start = ((height - fit.height) / 2 * width + (width - fit.width) / 2) * step
    shrink(rows, grey: plain, fromWidth: middle.width, fromHeight: middle.height, width: fit.width, height: fit.height, into: &out, stride: width * step, start: start)
    return Pixels(width: width, height: height, grey: plain, bytes: out)
  }
}

/// Colour noise from a lossy grey picture doesn't count as colour.
private func isGrey(_ b: UnsafeBufferPointer<UInt8>, _ at: Int) -> Bool {
  max(b[at], b[at + 1], b[at + 2]) - min(b[at], b[at + 1], b[at + 2]) <= 10
}

/// Paper with a sentence on it, for what can't be shown.
func notice(width: Int, height: Int, text: String) -> Pixels {
  let wide = CGFloat(width), high = CGFloat(height), column = wide * 3 / 4, space = CGColorSpace(name: CGColorSpace.genericGrayGamma2_2)!
  func ink(_ grey: CGFloat) -> CGColor { CGColor(colorSpace: space, components: [grey / 255, 1])! }
  var bytes = [UInt8](repeating: PAPER, count: width * height), centre = CTTextAlignment.center
  let centred = withUnsafePointer(to: &centre) {
    CTParagraphStyleCreate([CTParagraphStyleSetting(spec: .alignment, valueSize: MemoryLayout<CTTextAlignment>.size, value: $0)], 1)
  }
  let style: [CFString: Any] = [
    kCTFontAttributeName: CTFontCreateUIFontForLanguage(.system, wide / 20, nil)!, kCTForegroundColorAttributeName: ink(0x44),
    kCTParagraphStyleAttributeName: centred,
  ]
  let words = CTFramesetterCreateWithAttributedString(CFAttributedStringCreate(nil, text as CFString, style as CFDictionary))
  let tall = CTFramesetterSuggestFrameSizeWithConstraints(words, CFRange(), nil, CGSize(width: column, height: high), nil).height
  bytes.withUnsafeMutableBytes {
    guard let canvas = CGContext(
      data: $0.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width, space: space, bitmapInfo: CGImageAlphaInfo.none.rawValue)
    else { return }
    canvas.setStrokeColor(ink(0x88))
    canvas.stroke(CGRect(x: 0, y: 0, width: wide, height: high).insetBy(dx: wide / 40, dy: wide / 40), width: max(2, wide / 300))
    // The words begin at the top of their column and may run on, so that rounding can't cost the last line.
    let room = CGRect(x: wide / 8, y: 0, width: column, height: (high + tall) / 2)
    CTFrameDraw(CTFramesetterCreateFrame(words, CFRange(), CGPath(rect: room, transform: nil), nil), canvas)
  }
  return Pixels(width: width, height: height, grey: true, bytes: bytes)
}
