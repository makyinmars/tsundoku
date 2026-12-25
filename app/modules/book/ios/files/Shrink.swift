import Foundation

/// Gives row y of a picture as numbers from 0 to 255, in one buffer for each channel.
typealias Rows = (_ y: Int, _ into: [UnsafeMutableBufferPointer<Int32>]) -> Void

/// Writes a picture at exactly `width` by `height` into `out`, one byte a pixel for grey or four for colour. Its first
/// pixel goes to `start`, and each row begins `stride` bytes after the one above.
///
/// Every source pixel counts (Lanczos, three lobes, widened by the scale). Works on the stored values rather than on light,
/// so thin black lines stay black. Shrink.kt gives the same bytes, so a page looks the same on both.
func shrink(
  _ rows: Rows, grey: Bool, fromWidth: Int, fromHeight: Int, width: Int, height: Int, into out: inout [UInt8], stride: Int? = nil, start: Int = 0
) {
  let planes = grey ? 1 : 3, step = grey ? 1 : 4
  var line = [UInt8](repeating: 255, count: width * step)
  func put(_ y: Int) {
    let at = start + y * (stride ?? line.count)
    out.replaceSubrange(at..<at + line.count, with: line)
  }
  func buffer() -> UnsafeMutableBufferPointer<Int32> { .allocate(capacity: fromWidth) }

  if fromWidth == width && fromHeight == height {  // the filter would give the same bytes, only later
    let row = (0..<planes).map { _ in buffer() }
    defer { row.forEach { $0.deallocate() } }
    for y in 0..<height {
      rows(y, row)
      for c in 0..<planes { for x in 0..<width { line[x * step + c] = UInt8(truncatingIfNeeded: row[c][x]) } }
      put(y)
    }
    return
  }
  let across = Weights(fromWidth, width), down = Weights(fromHeight, height)
  let near = (0..<down.taps).map { _ in (0..<planes).map { _ in buffer() } }  // the source rows in reach
  let sum = buffer()
  defer { (near.joined() + [sum]).forEach { $0.deallocate() } }
  var read = 0
  for y in 0..<height {
    let top = down.starts[y]
    while read < top + down.taps {
      rows(read, near[read % down.taps])
      read += 1
    }
    for c in 0..<planes {
      sum.update(repeating: 1 << 7)
      for t in 0..<down.taps {
        let weight = down.values[y * down.taps + t]
        if weight != 0 { add(near[(top + t) % down.taps][c], weight, sum) }
      }
      for x in sum.indices { sum[x] >>= 8 }
      gather(across, sum, &line, c, step)
    }
    put(y)
  }
}

/// How much of a cover's width and height shows where its shape isn't the book's. A printed cover runs over the edge too, so losing a
/// little there looks better than strips of paper. One that would lose more than a tenth is shown whole.
func trimmed(_ width: Int, _ height: Int, toWidth: Int, toHeight: Int) -> (width: Int, height: Int) {
  let wide = min(width, roundToInt(Double(height) * Double(toWidth) / Double(toHeight)))
  let high = min(height, roundToInt(Double(width) * Double(toHeight) / Double(toWidth)))
  return wide * 10 < width * 9 || high * 10 < height * 9 ? (width, height) : (wide, high)
}

private func add(_ row: UnsafeMutableBufferPointer<Int32>, _ weight: Int32, _ sum: UnsafeMutableBufferPointer<Int32>) {
  for x in sum.indices { sum[x] &+= weight &* row[x] }
}

private func gather(_ w: Weights, _ sum: UnsafeMutableBufferPointer<Int32>, _ line: inout [UInt8], _ first: Int, _ step: Int) {
  w.values.withUnsafeBufferPointer { values in
    var to = first
    for (x, from) in w.starts.enumerated() {
      let at = x * w.taps, fours = w.taps & ~3
      var s: Int32 = 1 << 19
      // The compiler works on four numbers at once only where it sees four, and this is where most of the time for a page goes.
      for t in stride(from: 0, to: fours, by: 4) {
        s &+= values[at + t] &* sum[from + t] &+ values[at + t + 1] &* sum[from + t + 1]
          &+ values[at + t + 2] &* sum[from + t + 2] &+ values[at + t + 3] &* sum[from + t + 3]
      }
      for t in fours..<w.taps { s &+= values[at + t] &* sum[from + t] }
      line[to] = UInt8(min(255, max(0, s >> 20)))
      to += step
    }
  }
}

/// For each output pixel, the first source pixel in reach and how much each counts. They add up to about 1 << 14.
private struct Weights {
  let taps: Int
  var starts: [Int] = []
  var values: [Int32] = []

  init(_ from: Int, _ to: Int) {
    let scale = Double(from) / Double(to), stretch = max(1, scale)
    taps = min(from, Int((LOBES * 2 * stretch).rounded(.up)) + 1)
    for i in 0..<to {
      let centre = (Double(i) + 0.5) * scale - 0.5
      let start = min(from - taps, max(0, Int((centre - LOBES * stretch).rounded(.down))))
      let raw = (0..<taps).map { lanczos((Double(start + $0) - centre) / stretch) }
      let total = raw.reduce(0, +)
      starts.append(start)
      values += raw.map { Int32(roundToInt($0 / total * Double(1 << 14))) }
    }
  }
}

private let LOBES = 3.0

private func lanczos(_ x: Double) -> Double {
  abs(x) < 1e-9 ? 1 : abs(x) >= LOBES ? 0 : sin(.pi * x) * sin(.pi * x / LOBES) * LOBES / (.pi * .pi * x * x)
}

/// A half goes up, also below zero. Swift's own rounding would go away from zero.
private func roundToInt(_ x: Double) -> Int {
  let down = x.rounded(.down)
  return Int(x - down < 0.5 ? down : down + 1)
}
