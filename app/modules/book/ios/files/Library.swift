import Foundation
import ImageIO
import UniformTypeIdentifiers
import os

private let SPARE = 50 << 20
private let HEAD = 1 << 16
private let log = Logger(subsystem: "tsundoku", category: "files")

/// A page of an imported book. A size of nothing means it couldn't be read at import.
struct Page {
  let entry: Entry, size: Size?
  var wide: Bool { size.map { $0.width > $0.height } ?? false }
}

/// The pages of an open book, the cover first. Safe to read from several threads. The file closes when nobody holds them any more.
protocol Pages: Sendable {
  /// Which ones are twice as wide as a leaf, or nil if the book can't be read. Then it has a cover and one page that says so.
  var wide: [Bool]? { get }

  /// Width over height of an ordinary page. Every leaf and the cover on the shelf get this shape.
  var shape: Double { get }

  /// Always gives a picture: a page that can't be read becomes one that says so. A wide page is two leaves wide.
  func page(_ index: Int, leafWidth: Int, leafHeight: Int) -> Pixels
}

private struct Volume: Pages {
  let pages: [Page], wide: [Bool]?, shape: Double
  private let cbz: Cbz

  init(_ pages: [Page], _ cbz: Cbz) {
    let narrow = pages.filter { !$0.wide }, some = narrow.isEmpty ? pages : narrow
    let shapes = some.compactMap { p in p.size.map { Double($0.width) / Double($0.height) / (p.wide ? 2 : 1) } }.sorted()
    self.pages = pages
    self.cbz = cbz
    wide = pages.map(\.wide)
    shape = min(1, max(0.5, shapes.isEmpty ? 2 / 3 : shapes[shapes.count / 2]))
  }

  func page(_ index: Int, leafWidth: Int, leafHeight: Int) -> Pixels {
    let page = pages[index], width = page.wide ? leafWidth * 2 : leafWidth, why: String
    do {
      return try decodePage(cbz.read(page.entry), width: width, height: leafHeight, cover: index == 0)
    } catch let e as NotAPage {
      why = "It is \(e.message)."
    } catch {
      log.warning("page \(index + 1): \(error, privacy: .public)")
      why = "The picture is damaged, or of a kind that iPadOS can't read."
    }
    return notice(width: width, height: leafHeight, text: "Page \(index + 1) can't be shown.\n\(why)")
  }

  /// Whether every page is there to its last byte. This reads all of the file.
  func whole() -> Bool { pages.allSatisfy { (try? cbz.read($0.entry).whole) ?? false } }
}

/// A book whose files are gone or damaged. The cover from the shelf may still be there.
private struct Lost: Pages {
  let wide: [Bool]? = nil, shape: Double
  private let cover: Data

  init(_ cover: URL) {
    self.cover = (try? Data(contentsOf: cover)) ?? Data()
    shape = sizeOf(self.cover).map { Double($0.width) / Double($0.height) } ?? 2 / 3
  }

  func page(_ index: Int, leafWidth: Int, leafHeight: Int) -> Pixels {
    if index == 0, let picture = try? decodePage(Content(bytes: cover, whole: true), width: leafWidth, height: leafHeight, cover: true) { return picture }
    return notice(width: leafWidth, height: leafHeight, text: "This book can't be opened. Its file is missing or damaged.\nAdd the file again to read on where you stopped.")
  }
}

/// What the shelf needs to know about a book. The names are the ones that Blood reads.
struct Summary: Encodable, Equatable { let id, title: String, rtl: Bool, cover_width, cover_height, pages: Int, cover: String }

/// book.json. A page is its header, method, locked, crc, packed, size, width and height. The book's id isn't in it: that is the folder's name.
private struct About: Codable { let title: String, rtl: Bool, cover_width, cover_height: Int, pages: [[Int]] }

/// The imported books, one folder for each:
///
///     books/<id>/book.cbz    our copy
///     books/<id>/book.json   its pages in reading order, so a later change to the sorting can't move a saved place
///     books/<id>/cover.png   the cover at shelf size
///
/// Beside them lies library.json, which is Blood's: what is on the shelf, and the place in each book.
final class Library {
  /// There is one, because making it clears away unfinished imports.
  static let shared = Library(.applicationSupportDirectory)

  private let shelf: URL
  private let home: URL
  private let files = FileManager.default
  private let saving = NSLock()
  private let moving = NSLock()  // apart from the other, so that no save waits while a book is compared

  init(_ folder: URL) {
    shelf = folder.appending(path: "library.json")
    home = folder.appending(path: "books", directoryHint: .isDirectory)
    try? files.createDirectory(at: home, withIntermediateDirectories: true)
    for left in inside() where left.lastPathComponent.hasPrefix(".") {  // imports and removals that never finished
      unlock(left.appending(path: "book.cbz"))
      try? files.removeItem(at: left)
    }
    // Kept out of the iCloud backup, where a hundred books take 8 GB. library.json is small and stays in it.
    var books = home, values = URLResourceValues()
    values.isExcludedFromBackup = true
    try? books.setResourceValues(values)
  }

  /// What the cover paths start from: "file:///…/books/". The app's folder moves with every update, so nobody may save it.
  var root: String { home.absoluteString }

  /// What Blood saved last, or "" if it never did. Any other trouble is thrown, so that nobody saves over a file that is only unreadable now.
  func load() throws -> String {
    try saving.withLock {
      do { return String(decoding: try Data(contentsOf: shelf), as: UTF8.self) } catch CocoaError.fileReadNoSuchFile { return "" }
    }
  }

  /// Replaces the file in one step, so a kill at any moment leaves the old one or the new one.
  func save(_ text: String) throws {
    try saving.withLock {
      let fresh = shelf.appendingPathExtension("new")
      try write(Data(text.utf8), to: fresh)
      if rename(fresh.path, shelf.path) != 0 { throw failure() }
    }
  }

  /// Copies a book in and says what the shelf needs to know about it. One that is already here stays as it was, unless only the new copy is whole.
  func add(_ from: URL, coverWidth: Int) throws -> Summary {
    let name = from.lastPathComponent, work = hidden()
    defer { try? files.removeItem(at: work) }
    do {
      try? files.createDirectory(at: work, withIntermediateDirectories: true)  // on a full disk, `copy` says so
      try copy(from, to: work.appending(path: "book.cbz"))
      let id = try describe(work, name, coverWidth)
      return try moving.withLock {
        let place = try folder(id)
        if let known = summary(place), whole(place) || !whole(work) { return known }
        // What is there can't be read, or not all of it. The two change places in one step, so a kill can't lose both, and the old one goes with `work`.
        if renamex_np(work.path, place.path, files.fileExists(atPath: place.path) ? UInt32(RENAME_SWAP) : 0) != 0 { throw failure() }
        try settle(home, F_FULLFSYNC)
        guard let new = summary(place) else { throw CocoaError(.fileReadCorruptFile) }
        return new
      }
    } catch let e as NotABook {
      throw NotABook(message: "\(name): \(e.message)")
    }
  }

  /// The books on the disk that aren't in Blood's `text`, or not with the cover they have now: the app ended before it was saved with them.
  func found(_ text: String) -> [Summary] {
    let parts = text.components(separatedBy: "\"id\":\"").map { (String($0.prefix { $0 != "\"" }), $0) }
    let said = Dictionary(parts) { $1 }  // what it says about each book, the id first
    return inside().filter { !$0.lastPathComponent.hasPrefix(".") && !said[$0.lastPathComponent, default: ""].contains(cover($0)) }.compactMap(summary)
  }

  /// The folder goes out of sight in one step first, so a kill halfway can't bring half a book back.
  func remove(_ id: String) throws {
    let place = try folder(id), gone = hidden()
    moving.withLock { try? files.moveItem(at: place, to: gone) }
    try? files.removeItem(at: gone)
  }

  /// Always gives a book, so nobody waits for one in vain.
  func open(_ id: String) -> any Pages {
    let folder = home.appending(path: id)
    do {
      return try volume(folder, about(folder))
    } catch {
      log.warning("The book can't be opened: \(error, privacy: .public)")
      return Lost(folder.appending(path: "cover.png"))
    }
  }

  private func inside() -> [URL] { (try? files.contentsOfDirectory(at: home, includingPropertiesForKeys: nil)) ?? [] }

  /// A name that nobody looks at, and that the next start clears away.
  private func hidden() -> URL { home.appending(path: ".\(UUID().uuidString)") }

  private func volume(_ folder: URL, _ about: About) throws -> Volume {
    if about.pages.isEmpty || about.pages.contains(where: { $0.count < 8 }) { throw CocoaError(.fileReadCorruptFile) }
    let pages = about.pages.map { r in
      Page(
        entry: Entry(name: "", raw: [], method: r[1], locked: r[2] == 1, crc: r[3], packed: r[4], size: r[5], header: r[0]),
        size: r[6] > 0 && r[7] > 0 ? Size(width: r[6], height: r[7]) : nil)
    }
    return Volume(pages, try Cbz(folder.appending(path: "book.cbz")))
  }

  private func about(_ folder: URL) throws -> About { try JSONDecoder().decode(About.self, from: Data(contentsOf: folder.appending(path: "book.json"))) }

  private func whole(_ folder: URL) -> Bool { (try? volume(folder, about(folder)).whole()) ?? false }

  private func folder(_ id: String) throws -> URL {
    guard id.utf8.count == 32, id.utf8.allSatisfy("0123456789abcdef".utf8.contains) else { throw CocoaError(.fileReadInvalidFileName) }
    return home.appending(path: id)
  }

  /// What the shelf needs to know. Nil if there is no readable book in the folder.
  private func summary(_ folder: URL) -> Summary? {
    guard let a = try? about(folder), (try? volume(folder, a)) != nil else { return nil }
    return Summary(
      id: folder.lastPathComponent, title: a.title, rtl: a.rtl, cover_width: a.cover_width, cover_height: a.cover_height, pages: a.pages.count, cover: cover(folder))
  }

  /// The cover's address in the books folder. It is another one once a good copy has brought a new cover.
  private func cover(_ folder: URL) -> String {
    let made = (try? files.attributesOfItem(atPath: folder.appending(path: "cover.png").path))?[.modificationDate] as? Date
    return "\(folder.lastPathComponent)/cover.png?\(Int((made?.timeIntervalSince1970 ?? 0) * 1000))"
  }

  /// What iPadOS can clear away counts too, because the reader asked for this book.
  private var free: Int {
    // A new URL, because one that was asked before gives the same answer again.
    let now = try? URL(filePath: home.path).resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey, .volumeAvailableCapacityKey])
    return max(Int(now?.volumeAvailableCapacityForImportantUsage ?? 0), now?.volumeAvailableCapacity ?? 0)
  }

  /// On one volume the copy shares its bytes with the original, so it takes neither time nor room.
  private func copy(_ from: URL, to: URL) throws {
    let lent = from.startAccessingSecurityScopedResource()
    defer { if lent { from.stopAccessingSecurityScopedResource() } }
    var refused: NSError?, failed: (any Error)?
    // This also waits until a file that is only in the cloud has come.
    NSFileCoordinator().coordinate(readingItemAt: from, options: .resolvesSymbolicLink, error: &refused) { place in
      do {
        // Asked through a new URL, like the free space.
        guard let size = try URL(filePath: place.path).resourceValues(forKeys: [.fileSizeKey]).fileSize else { throw NotABook(message: "This file can't be opened.") }  // a folder
        if size + SPARE > free { throw NotABook(message: "There isn't enough free space for this book. It needs \((size >> 20) + 1) MB.") }
        try files.copyItem(at: place, to: to)
        unlock(to)
        if try to.resourceValues(forKeys: [.fileSizeKey]).fileSize != size { throw NotABook(message: "This file changed while it was being copied. Add it again.") }
        try settle(to, F_BARRIERFSYNC)
      } catch { failed = error }
    }
    guard let why = refused ?? failed else { return }
    if why is NotABook { throw why }
    switch (why as? CocoaError)?.code {
    case .fileReadNoPermission, .fileWriteNoPermission: throw NotABook(message: "iPadOS no longer lets this app read that file. Pick it again.")
    case .fileWriteOutOfSpace: throw NotABook(message: "There isn't enough free space for this book.")
    default: throw NotABook(message: "This file can't be copied. It may have moved.")
    }
  }

  /// Writes book.json and cover.png next to the copy. Returns the book's id.
  private func describe(_ folder: URL, _ name: String, _ coverWidth: Int) throws -> String {
    let cbz = try Cbz(folder.appending(path: "book.cbz")), entries = try cbz.entries()
    let info = try entries.first { $0.name.split(at: "/").last?.lowercased() == "comicinfo.xml" }.flatMap { e in
      try unlessDamaged { try comicInfo(cbz.read(e).bytes) }
    }
    var pictures = entries.filter { isPicture($0.name) }
    if pictures.isEmpty { pictures = try entries.filter { try looksLikePicture(cbz, $0) } }
    let pages = try inOrder(pictures, front: info?.front).map { Page(entry: $0, size: try measure(cbz, $0)) }
    if pages.isEmpty {
      let packed = entries.contains { $0.name.lowercased().hasSuffix(".cbz") }
      throw NotABook(message: packed ? "This file holds other books. Unpack it first." : "There are no pictures in this file.")
    }
    let rtl = info?.rightToLeft ?? true
    let coverHeight = try save(Volume(pages, cbz), rtl, coverWidth, to: folder.appending(path: "cover.png"))
    let rows = pages.map { p in
      let e = p.entry
      return [e.header, e.method, e.locked ? 1 : 0, e.crc, e.packed, e.size, p.size?.width ?? 0, p.size?.height ?? 0]
    }
    let about = About(title: info?.title ?? titleOf(name), rtl: rtl, cover_width: coverWidth, cover_height: coverHeight, pages: rows)
    try write(Data(json(about).utf8), to: folder.appending(path: "book.json"))
    return idOf(pages.map(\.entry))
  }

  private func looksLikePicture(_ cbz: Cbz, _ entry: Entry) throws -> Bool {
    try unlessDamaged { try startsLikePicture(cbz.read(entry, atMost: 32).bytes) } ?? false
  }

  /// The start of a file is nearly always enough to know a picture's size.
  private func measure(_ cbz: Cbz, _ entry: Entry) throws -> Size? {
    try unlessDamaged { try sizeOf(cbz.read(entry, atMost: HEAD).bytes) ?? (entry.size > HEAD ? sizeOf(cbz.read(entry).bytes) : nil) }
  }

  /// Returns the cover's height. The front of a wide cover is the half that lies on the left in a right-to-left book.
  private func save(_ book: Volume, _ rtl: Bool, _ width: Int, to: URL) throws -> Int {
    let height = Int((Double(width) / book.shape).rounded())
    let pixels = book.page(0, leafWidth: width, leafHeight: height), left = book.pages[0].wide && !rtl ? width : 0
    // A grey cover is saved in colour too. With a grey profile its tones would differ from those in the book, which shows the stored values.
    let colours = (0..<width * height * 4).map { i in
      let at = i / 4 / width * pixels.width + left + i / 4 % width
      return i % 4 == 3 ? 255 : pixels.bytes[pixels.grey ? at : at * 4 + i % 4]
    }
    let png = NSMutableData()
    guard let provider = CGDataProvider(data: Data(colours) as CFData), let space = CGColorSpace(name: CGColorSpace.sRGB),
      let image = CGImage(
        width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: width * 4, space: space,
        bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.noneSkipLast.rawValue), provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent),
      let out = CGImageDestinationCreateWithData(png, UTType.png.identifier as CFString, 1, nil)
    else { throw CocoaError(.fileWriteUnknown) }
    CGImageDestinationAddImage(out, image, nil)
    if !CGImageDestinationFinalize(out) { throw CocoaError(.fileWriteUnknown) }
    try write(png as Data, to: to)
    return height
  }
}

/// The way everything crosses to Blood. Texts and whole numbers can always be written.
func json(_ value: some Encodable) -> String { String(decoding: try! JSONEncoder().encode(value), as: UTF8.self) }

/// A page that can't be read gives nothing. If it is the disk that can't, the import has to stop.
private func unlessDamaged<T>(_ read: () throws -> T?) throws -> T? {
  do { return try read() } catch is NotAPage { return nil }
}

/// A copy is as locked as its original, and then nobody could ever remove it.
private func unlock(_ copy: URL) {
  try? FileManager.default.setAttributes([.immutable: false, .appendOnly: false], ofItemAtPath: copy.path)
  let rules = acl_init(0)  // none
  acl_set_file(copy.path, ACL_TYPE_EXTENDED, rules)
  acl_free(UnsafeMutableRawPointer(rules))
}

private func write(_ data: Data, to: URL) throws {
  try data.write(to: to)
  try settle(to, F_BARRIERFSYNC)
}

/// After fsync alone the bytes can still be in the disk's own memory, and get out of it in any order.
/// F_BARRIERFSYNC keeps whatever comes later from getting there first. That takes 2 ms and is enough for a save after every page: a battery
/// that dies can cost the last page turn, but never the file. F_FULLFSYNC waits until all of it is really there, and an import ends with it.
private func settle(_ place: URL, _ how: Int32) throws {
  let file = open(place.path, O_RDONLY)
  defer { close(file) }
  if file < 0 || fcntl(file, how) != 0 { throw failure() }
}

/// Why the last call to the system failed.
private func failure() -> POSIXError { POSIXError(.init(rawValue: errno) ?? .EIO) }
