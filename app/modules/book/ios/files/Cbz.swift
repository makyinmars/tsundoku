import Foundation
import zlib

/// The message is a sentence for the reader.
struct NotABook: Error { let message: String }

/// One page can't be read. The rest of the book can.
struct NotAPage: Error { let message: String }

/// One file in the archive. `crc`, `packed` and `size` are the archive's claims, not facts.
struct Entry { let name: String, raw: [UInt8], method: Int, locked: Bool, crc: Int, packed: Int, size: Int, header: Int }

/// `whole` is false when the data was cut short or its checksum is wrong. What there is may still show.
struct Content { let bytes: Data, whole: Bool }

private let LOCAL = 0x0403_4b50
private let CENTRAL = 0x0201_4b50
private let END = 0x0605_4b50
private let END64 = 0x0606_4b50
private let LOCATOR64 = 0x0706_4b50
private let DESCRIPTOR = 0x0807_4b50
private let FULL = 0xffff_ffff
private let MOST = 96 << 20  // bytes in one page: far above any real one

/// Reads files out of a ZIP archive, keeping whatever is readable. Safe to read from several threads at once.
final class Cbz: Sendable {
  private let file: FileHandle
  private let length: Int

  init(_ path: URL) throws {
    file = try FileHandle(forReadingFrom: path)
    length = Int(try file.seekToEnd())
  }

  /// Every file in the archive. A name that comes twice counts once, and the later one wins.
  func entries() throws -> [Entry] {
    try refuse()
    let (listed, complete) = try directory() ?? ([], false)
    let scanned = complete ? [] : try scan()
    var files: [Entry] = [], places: [[UInt8]: Int] = [:]
    for e in scanned.count > listed.count ? scanned : listed where e.name.utf8.last != UInt8(ascii: "/") {
      let name = Array(e.name.utf8)  // as a String, é would be the same name whether it is one letter or two
      if let place = places[name] { files[place] = e } else { places[name] = files.count; files.append(e) }
    }
    if files.isEmpty { throw NotABook(message: "This file is empty or damaged beyond reading.") }
    return files
  }

  /// The contents of a file, or only about the first `atMost` bytes of them.
  func read(_ entry: Entry, atMost: Int = MOST) throws -> Content {
    if entry.locked { throw NotAPage(message: "locked with a password") }
    if entry.method != 0 && entry.method != 8 { throw NotAPage(message: "packed with method \(entry.method)") }
    if entry.header < 0 || entry.header > length - 30 { throw NotAPage(message: "missing from the file") }
    let local = try bytes(entry.header, 30)
    if local.u32(0) != LOCAL { throw NotAPage(message: "not where the file says it is") }
    let from = entry.header + 30 + local.u16(26) + local.u16(28)
    let count = min(entry.packed, length - from, atMost)
    if count < 0 { throw NotAPage(message: "missing from the file") }
    if count == MOST { throw NotAPage(message: "too big") }
    let packed = try bytes(from, count)
    let out = entry.method == 0 ? packed : try inflate(packed, claimed: entry.size, atMost: atMost)
    return Content(bytes: out, whole: checksum(out) == entry.crc)
  }

  private func refuse() throws {
    if length == 0 { throw NotABook(message: "This file is empty.") }
    let head = try bytes(0, min(6, length))
    if head.starts(with: "Rar!".utf8) { throw NotABook(message: "This is a RAR archive. Only CBZ and ZIP files open.") }
    if head.starts(with: [0x37, 0x7a, 0xbc, 0xaf]) { throw NotABook(message: "This is a 7-Zip archive. Only CBZ and ZIP files open.") }
    if head.starts(with: "%PDF".utf8) { throw NotABook(message: "This is a PDF. Only CBZ and ZIP files open.") }
  }

  /// The archive's own list of its files, and whether all of it is there.
  private func directory() throws -> ([Entry], Bool)? {
    let from = max(0, length - 66_600)  // the longest comment, and some junk after it
    let tail = try bytes(from, length - from)
    for i in stride(from: tail.count - 22, through: 0, by: -1) where tail.u32(i) == END {
      var count = tail.u16(i + 10), size = tail.u32(i + 12), offset = tail.u32(i + 16), stop = from + i
      if let locator = stop >= 76 ? try bytes(stop - 20, 20) : nil, locator.u32(0) == LOCATOR64,
        let end = try [locator.i64(8), stop - 76].first(where: { try isThere(END64, at: $0, room: 56) }) {
        let big = try bytes(end, 56)
        (count, size, offset, stop) = (big.i64(32), big.i64(40), big.i64(48), end)
      }
      if size < 46 || size > MOST { continue }
      // Normally it ends right where the end record starts, even if something was glued on in front of the archive.
      guard let start = try [stop - size, offset].first(where: { try isThere(CENTRAL, at: $0, room: size) }) else { continue }
      let list = try bytes(start, size)
      var found: [Entry] = [], p = 0
      while p + 46 <= size, list.u32(p) == CENTRAL, p + 46 + list.u16(p + 28) + list.u16(p + 30) <= size {
        found.append(try entry(list, fields: p + 8, name: p + 46, header: list.u32(p + 42), shift: start &- offset))
        p += 46 + list.u16(p + 28) + list.u16(p + 30) + list.u16(p + 32)
      }
      return (found, found.count & 0xffff == count & 0xffff)
    }
    return nil
  }

  /// Finds files by their own headers, for an archive whose list is missing.
  private func scan() throws -> [Entry] {
    var found: [Entry] = [], next = try find(0, LOCAL)
    while let p = next, p <= length - 30 {
      let fixed = try bytes(p, 30)
      let named = 30 + fixed.u16(26) + fixed.u16(28), data = p + named
      if data > length { break }
      let e = try entry(bytes(p, named), fields: 6, name: 30, header: p, shift: 0)
      let later = fixed.u16(6) & 8 != 0 && (e.packed == 0 || e.crc == 0)  // what is missing here follows the data
      let packed = later && e.packed == 0 ? try measure(data, e.method) : min(e.packed, length - data)
      let after = later && data + packed + 16 <= length ? try bytes(data + packed, 16) : nil
      let sizes = after?.u32(0) == DESCRIPTOR ? after : nil
      found.append(Entry(name: e.name, raw: e.raw, method: e.method, locked: e.locked, crc: sizes?.u32(4) ?? e.crc, packed: packed, size: sizes?.u32(12) ?? e.size, header: p))
      next = try find(data + packed, LOCAL)
    }
    return found
  }

  /// How long packed data is when only what follows it says so.
  private func measure(_ data: Int, _ method: Int) throws -> Int {
    if method == 8 {
      var z = z_stream(), sink = [UInt8](repeating: 0, count: 1 << 16), state = Z_OK, p = data
      inflateInit2_(&z, -MAX_WBITS, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size))
      defer { inflateEnd(&z) }
      while p < length && state == Z_OK {
        var some = try bytes(p, min(1 << 16, length - p))
        p += some.count
        some.withUnsafeMutableBytes { input in
          z.next_in = input.bindMemory(to: UInt8.self).baseAddress
          z.avail_in = uInt(input.count)
          while state == Z_OK && z.avail_in > 0 {
            sink.withUnsafeMutableBufferPointer { z.next_out = $0.baseAddress; z.avail_out = uInt($0.count); state = zlib.inflate(&z, Z_NO_FLUSH) }
          }
        }
      }
      if state >= Z_OK { return Int(z.total_in) }
      // damaged: take everything up to the next file
    }
    var next = try find(data, DESCRIPTOR, LOCAL, CENTRAL)
    while let p = next, p <= length - 16, try !ends(bytes(p, 16), p - data) { next = try find(p + 4, DESCRIPTOR, LOCAL, CENTRAL) }
    return (next ?? length) - data
  }

  /// Whether a mark ends the data before it. Its four bytes also turn up in a picture by chance.
  private func ends(_ mark: Data, _ count: Int) -> Bool {
    switch mark.u32(0) {
    case DESCRIPTOR: mark.u32(8) == count
    case LOCAL: mark.u16(8) < 100  // how the next file is packed: no such number is higher
    default: mark.u16(10) < 100
    }
  }

  /// Reads the part of a header that both kinds share: flags, method, time, checksum, sizes, name, extras.
  private func entry(_ b: Data, fields: Int, name: Int, header: Int, shift: Int) throws -> Entry {
    let raw = [UInt8](b[name..<name + b.u16(fields + 20)])
    var packed = b.u32(fields + 12), size = b.u32(fields + 16), place = header, unicode: String?
    var p = name + raw.count
    let stop = p + b.u16(fields + 22)
    while p + 4 <= stop {
      var v = p + 4
      let end = v + b.u16(p + 2)
      if end > stop { break }
      if b.u16(p) == 1 {
        if size == FULL && v + 8 <= end { size = b.u64(v); v += 8 }
        if packed == FULL && v + 8 <= end { packed = b.u64(v); v += 8 }
        if place == FULL && v + 8 <= end { place = b.u64(v) }
      }
      if b.u16(p) == 0x7075 && v + 5 <= end && b.u32(v + 1) == checksum(raw) { unicode = utf8([UInt8](b[(v + 5)..<end])) }
      p = end
    }
    // If a piece is missing or doubled further on, the list has moved, and this file still lies where the list says.
    if shift != 0, try isThere(LOCAL, at: place &+ shift, room: 30) { place &+= shift }
    return Entry(name: nameOf(raw, unicode), raw: raw, method: b.u16(fields + 2), locked: b.u16(fields) & 0x2041 != 0, crc: b.u32(fields + 8), packed: packed, size: size, header: place)
  }

  private func inflate(_ packed: Data, claimed: Int, atMost: Int) throws -> Data {
    var z = z_stream(), out = Data(count: min(max(claimed, 1024), MOST, packed.count * 1040 + 1024, max(atMost, 1024))), n = 0
    inflateInit2_(&z, -MAX_WBITS, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size))
    defer { inflateEnd(&z) }
    try packed.withUnsafeBytes { input in
      z.next_in = UnsafeMutablePointer(mutating: input.bindMemory(to: UInt8.self).baseAddress)
      z.avail_in = uInt(input.count)
      while true {
        if n == out.count {
          if n >= MOST { throw NotAPage(message: "too big") }
          if n >= atMost { return }
          out.count = min(MOST, n * 2)
        }
        let state = out.withUnsafeMutableBytes { room in
          z.next_out = room.bindMemory(to: UInt8.self).baseAddress.map { $0 + n }
          z.avail_out = uInt(room.count - n)
          return zlib.inflate(&z, Z_NO_FLUSH)
        }
        n = Int(z.total_out)  // a step that fails has still written something
        if state != Z_OK { return }
      }
    }
    out.count = n
    return out
  }

  private func find(_ from: Int, _ signatures: Int...) throws -> Int? {
    var base = from
    while base + 4 <= length {
      let b = try bytes(base, min(1 << 16, length - base))
      if let i = (0...(b.count - 4)).first(where: { b[$0] == 0x50 && signatures.contains(b.u32($0)) }) { return base + i }
      base += b.count - 3
    }
    return nil
  }

  private func isThere(_ signature: Int, at place: Int, room: Int) throws -> Bool {
    try place >= 0 && place <= length - room && bytes(place, 4).u32(0) == signature
  }

  private func bytes(_ from: Int, _ count: Int) throws -> Data {
    var out = Data(count: count), done = 0
    while done < count {
      let got = out.withUnsafeMutableBytes { pread(file.fileDescriptor, $0.baseAddress.map { $0 + done }, count - done, off_t(from + done)) }
      if got <= 0 { throw CocoaError(.fileReadUnknown) }
      done += got
    }
    return out
  }
}

extension Data {
  fileprivate func u16(_ at: Int) -> Int { Int(self[at]) | Int(self[at + 1]) << 8 }
  fileprivate func u32(_ at: Int) -> Int { u16(at) | u16(at + 2) << 16 }
  fileprivate func i64(_ at: Int) -> Int { u32(at) | u32(at + 4) << 32 }
  fileprivate func u64(_ at: Int) -> Int { i64(at) < 0 ? .max : i64(at) }
}

private func checksum(_ b: some ContiguousBytes) -> Int {
  b.withUnsafeBytes { Int(crc32(0, $0.bindMemory(to: UInt8.self).baseAddress, uInt($0.count))) }
}

private func utf8(_ raw: [UInt8]) -> String? {
  let text = String(decoding: raw, as: UTF8.self)
  return text.utf8.elementsEqual(raw) ? text : nil  // what isn't UTF-8 was replaced
}

/// Apple's decoder also knows signs in places where Japanese Windows had none. A name in another old encoding would then pass for Japanese.
private func shiftJIS(_ raw: [UInt8]) -> String? {
  var first = 0
  for b in raw.map(Int.init) {
    let pair = first << 8 | b
    if first > 0 && (b == 0x7f || 0x8540...0x86ff ~= pair || 0x879d...0x889e ~= pair || 0xeb40...0xecff ~= pair) { return nil }
    first = first == 0 && (0x81...0x9f ~= b || 0xe0...0xfc ~= b) ? b : 0
  }
  return String(bytes: raw, encoding: .shiftJIS)
}

/// Old archives don't say how names are written. Japanese Windows used Shift-JIS, everybody else code page 437.
private func nameOf(_ raw: [UInt8], _ unicode: String?) -> String {
  let name: String = unicode ?? utf8(raw) ?? shiftJIS(raw) ?? String(raw.map { $0 < 128 ? Character(Unicode.Scalar($0)) : CP437[Int($0) - 128] })
  return name.split(at: "\\").joined(separator: "/")  // only now: a backslash is also the second byte of some Shift-JIS characters
}

private let CP437 = Array(
  "ÇüéâäàåçêëèïîìÄÅÉæÆôöòûùÿÖÜ¢£¥₧ƒáíóúñÑªº¿⌐¬½¼¡«»░▒▓│┤╡╢╖╕╣║╗╝╜╛┐└┴┬├─┼╞╟╚╔╩╦╠═╬╧╨╤╥╙╘╒╓╫╪┘┌█▄▌▐▀αßΓπΣσµτΦΘΩδ∞φε∩≡±≥≤⌠⌡÷≈°∙·√ⁿ²■\u{a0}")
