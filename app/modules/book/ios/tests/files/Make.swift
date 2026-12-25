import Foundation
import ImageIO
import UniformTypeIdentifiers
import zlib

/// A picture made by a rule. One number a pixel gives a grey one and three give a colour. One more says how much of it covers the paper.
func picture(_ width: Int, _ height: Int, _ space: CFString? = nil, _ at: (_ x: Int, _ y: Int) -> [UInt8]) -> CGImage {
  let channels = at(0, 0).count, grey = channels < 3
  var bytes = Data(capacity: width * height * channels)
  for y in 0..<height { for x in 0..<width { bytes.append(contentsOf: at(x, y)) } }
  return CGImage(
    width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 8 * channels, bytesPerRow: width * channels,
    space: CGColorSpace(name: space ?? (grey ? CGColorSpace.genericGrayGamma2_2 : CGColorSpace.sRGB))!,
    bitmapInfo: CGBitmapInfo(rawValue: (channels % 2 == 0 ? CGImageAlphaInfo.last : .none).rawValue),
    provider: CGDataProvider(data: bytes as CFData)!, decode: nil, shouldInterpolate: false, intent: .defaultIntent)!
}

/// The file that a picture is saved as.
func saved(_ image: CGImage, _ kind: UTType = .png, _ about: [CFString: Any] = [:]) -> Data {
  let data = NSMutableData(), out = CGImageDestinationCreateWithData(data, kind.identifier as CFString, 1, nil)!
  CGImageDestinationAddImage(out, image, about as CFDictionary)
  precondition(CGImageDestinationFinalize(out), "This Mac can't write \(kind)")
  return data as Data
}

/// A ZIP archive with its files stored as they are.
func archive(_ files: [(name: String, data: Data)]) -> Data {
  func number(_ x: Int, _ bytes: Int) -> Data { Data((0..<bytes).map { UInt8(truncatingIfNeeded: x >> (8 * $0)) }) }
  var body = Data(), list = Data()
  for f in files {
    let name = Data(f.name.utf8), crc = f.data.withUnsafeBytes { Int(crc32(0, $0.bindMemory(to: UInt8.self).baseAddress, uInt($0.count))) }
    let same = number(20, 2) + number(0, 8) + number(crc, 4) + number(f.data.count, 4) + number(f.data.count, 4) + number(name.count, 2) + number(0, 2)
    list += number(0x0201_4b50, 4) + number(20, 2) + same + number(0, 10) + number(body.count, 4) + name
    body += number(0x0403_4b50, 4) + same + name + f.data
  }
  return body + list + number(0x0605_4b50, 4) + number(0, 4) + number(files.count, 2) + number(files.count, 2) + number(list.count, 4) + number(body.count, 4) + number(0, 2)
}
