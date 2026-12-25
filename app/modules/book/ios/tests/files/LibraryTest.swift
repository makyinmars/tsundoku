import Foundation
import ImageIO
import Testing
import UniformTypeIdentifiers
import os

@testable import Book

/// Each test has a folder of its own, which goes when it is over.
final class LibraryTest {
  private let place = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
  private let library: Library
  private let files = FileManager.default
  private var books: URL { place.appending(path: "app/books") }
  private var shelf: URL { place.appending(path: "app/library.json") }

  init() throws {
    try files.createDirectory(at: place, withIntermediateDirectories: true)
    library = Library(place.appending(path: "app"))
  }

  deinit { try? files.removeItem(at: place) }

  /// Pages of 60 by 90 in greys that go up from 50 in steps of 10.
  private func pages(_ count: Int) -> [(name: String, data: Data)] {
    (0..<count).map { n in ("\(n + 1).png", saved(picture(60, 90) { _, _ in [UInt8(50 + n * 10)] })) }
  }

  private func book(_ name: String, _ data: Data) throws -> URL {
    let file = place.appending(path: name)
    try data.write(to: file)
    return file
  }

  private func names(_ folder: URL) throws -> [String] { try files.contentsOfDirectory(atPath: folder.path).sorted() }

  private func refusal(_ from: URL) -> String {
    do { return "none, but \(try library.add(from, coverWidth: 40).title)" } catch { return (error as? NotABook)?.message ?? "\(error)" }
  }

  @Test func `a book comes in with its pages, its cover and its title`() throws {
    let from = try book("[Group] Title v01 (Digital).cbz", archive(pages(3))), new = try library.add(from, coverWidth: 40)
    #expect(new.title == "Title v01" && new.pages == 3 && new.rtl && new.cover_width == 40 && new.cover_height == 60)
    #expect(try names(books) == [new.id] && names(books.appending(path: new.id)) == ["book.cbz", "book.json", "cover.png"])
    #expect(files.contentsEqual(atPath: from.path, andPath: books.appending(path: "\(new.id)/book.cbz").path))
    let cover = try Data(contentsOf: #require(URL(string: library.root + new.cover)))
    #expect(sizeOf(cover) == Size(width: 40, height: 60))
    #expect(try decodePage(Content(bytes: cover, whole: true), width: 40, height: 60, cover: false).bytes.allSatisfy { $0 == 50 })

    let open = library.open(new.id)
    #expect(open.wide == [false, false, false] && abs(open.shape - 2 / 3) < 1e-9)
    for i in 0..<3 { #expect(open.page(i, leafWidth: 30, leafHeight: 45).bytes.allSatisfy { $0 == 50 + UInt8(i) * 10 }) }
  }

  /// Blood takes a number only without a point, and none of these may be missing.
  @Test func `the answer reads as it does on Android`() throws {
    let new = try library.add(book("A \"b\" \\ é 漢 字.zip", archive(pages(2))), coverWidth: 40)
    let text = json(new), said = try #require(JSONSerialization.jsonObject(with: Data(text.utf8)) as? [String: Any])
    #expect(Set(said.keys) == ["id", "title", "rtl", "cover_width", "cover_height", "pages", "cover"])
    #expect(said["title"] as? String == "A \"b\" \\ é 漢 字" && said["cover"] as? String == new.cover)
    for part in [#""pages":2"#, #""cover_width":40"#, #""cover_height":60"#, #""rtl":true"#, #""id":"\#(new.id)""#] {
      #expect(text.contains(part), "\(part) in \(text)")
    }
    #expect(new.cover.wholeMatch(of: #/[0-9a-f]{32}/cover\.png\?[0-9]{13}/#) != nil && new.cover.hasPrefix(new.id))
    #expect(library.root.hasPrefix("file:///") && library.root.hasSuffix("/app/books/"))
    #expect(json(library.found("")).hasPrefix("[{") && json([Summary]()) == "[]")
  }

  @Test func `the same book twice stays as it was and leaves nothing behind`() throws {
    let data = archive(pages(3))
    let first = try library.add(book("One.cbz", data), coverWidth: 40), again = try library.add(book("Another name.cbz", data), coverWidth: 80)
    #expect(try first == again && names(books) == [first.id])
  }

  @Test(arguments: [false, true])
  func `a damaged copy makes way for a whole one, but never the other way round`(readable: Bool) throws {
    let good = archive(pages(3)), bad = readable ? good.damaged() : good.changed("2.png", method: 99)
    let first = try library.add(book("Bad.cbz", bad), coverWidth: 40)
    let still = try library.add(book("Just as bad.cbz", bad), coverWidth: 40)
    #expect(first.cover == still.cover && still.title == "Bad")
    let second = try library.add(book("Good.cbz", good), coverWidth: 40)
    #expect(second.id == first.id && second.cover != first.cover && second.title == "Good")
    let third = try library.add(book("Bad again.cbz", bad), coverWidth: 40)
    #expect(try third == second && names(books) == [first.id])
    #expect(library.open(first.id).page(1, leafWidth: 30, leafHeight: 45).bytes.allSatisfy { $0 == 60 })
  }

  @Test func `a damaged copy stays in its place until the whole one is there`() throws {
    let library = library, files = files, over = DispatchSemaphore(value: 0), good = archive(pages(3))
    let place = try books.appending(path: library.add(book("Bad.cbz", good.damaged()), coverWidth: 40).id), from = try book("Good.cbz", good)
    for i in 0..<2000 { try Data().write(to: place.appending(path: "\(i)")) }  // so that it takes a while to remove
    var gone = 0
    Thread.detachNewThread { _ = try? library.add(from, coverWidth: 40); over.signal() }
    while over.wait(timeout: .now()) == .timedOut { if !files.fileExists(atPath: place.path) { gone += 1 } }
    #expect(gone == 0)
    #expect(try names(place) == ["book.cbz", "book.json", "cover.png"] && library.found("").map(\.title) == ["Good"])
  }

  @Test func `a book whose folder is damaged comes back when it is added again`() throws {
    let from = try book("One.cbz", archive(pages(3))), id = try library.add(from, coverWidth: 40).id, folder = books.appending(path: id)
    for spoil in [
      { try self.files.removeItem(at: folder.appending(path: "book.cbz")) }, { try Data("{".utf8).write(to: folder.appending(path: "book.json")) },
      { try self.files.removeItem(at: folder.appending(path: "book.json")) },
    ] {
      try spoil()
      #expect(library.open(id).wide == nil)
      #expect(try library.add(from, coverWidth: 40).pages == 3)
      #expect(library.open(id).wide?.count == 3)
    }
  }

  @Test func `a book is found again after a save that never came`() throws {
    let data = archive(pages(3)), new = try library.add(book("One.cbz", data.damaged()), coverWidth: 40)
    let other = try library.add(book("Two.cbz", archive(pages(2))), coverWidth: 40)
    func text(_ all: Summary...) -> String {
      #"{"books":["# + all.map { #"{"id":"\#($0.id)","title":"\#($0.title)","cover":"\#($0.cover)","page":3}"# }.joined(separator: ",") + #"],"last":"\#(new.id)"}"#
    }
    #expect(Set(library.found("").map(\.id)) == [new.id, other.id])
    #expect(library.found(text(other)) == [new])
    #expect(library.found(text(new, other)).isEmpty && library.found(text(new, other, new)).isEmpty)
    // The place of a cover counts only where the text speaks of that book.
    #expect(library.found(text(other).replacingOccurrences(of: "Two", with: new.cover)).map(\.id) == [new.id])
    let better = try library.add(book("One.cbz", data), coverWidth: 40)  // the same book, but another cover
    #expect(library.found(text(new, other)).map(\.cover) == [better.cover])
    #expect(library.found(text(better, other)).isEmpty)
  }

  @Test func `a book is known by its folder, whatever lies in it`() throws {
    let new = try library.add(book("One.cbz", archive(pages(3))), coverWidth: 40), other = String(repeating: "a", count: 32)
    try files.moveItem(at: books.appending(path: new.id), to: books.appending(path: other))
    #expect(library.found("").map(\.id) == [other])
  }

  @Test func `a removed book is gone, and nothing else is`() throws {
    let one = try library.add(book("One.cbz", archive(pages(3))), coverWidth: 40), two = try library.add(book("Two.cbz", archive(pages(2))), coverWidth: 40)
    try library.save("text")
    try library.remove(one.id)
    try library.remove(one.id)
    for id in ["", ".", "..", "../library.json", one.id + "/", String(repeating: "A", count: 32), String(repeating: "é", count: 16)] {
      #expect(throws: (any Error).self) { try library.remove(id) }
    }
    #expect(try names(books) == [two.id] && library.load() == "text")
    #expect(files.fileExists(atPath: place.appending(path: "One.cbz").path))
  }

  @Test func `what never got finished is cleared away at the start`() throws {
    let one = try library.add(book("One.cbz", archive(pages(3))), coverWidth: 40)
    let left = books.appending(path: ".\(UUID().uuidString)")
    try files.copyItem(at: books.appending(path: one.id), to: left)  // killed just before it was moved
    chflags(left.appending(path: "book.cbz").path, UInt32(UF_IMMUTABLE))  // or while the copy was still locked like its original
    #expect(library.found("").map(\.id) == [one.id])
    let next = Library(place.appending(path: "app"))
    #expect(try names(books) == [one.id] && next.found("").map(\.id) == [one.id])
  }

  @Test func `a library that can't be read is an error, and one that isn't there is empty`() throws {
    #expect(try library.load() == "")
    try library.save("{\"books\":[\"漢字 é\"]}")
    #expect(try library.load() == "{\"books\":[\"漢字 é\"]}")
    chmod(shelf.path, 0)
    #expect(throws: (any Error).self) { try library.load() }
    chmod(shelf.path, 0o600)
    #expect(try library.load() == "{\"books\":[\"漢字 é\"]}")
    try files.removeItem(at: shelf)
    try files.createDirectory(at: shelf, withIntermediateDirectories: true)
    #expect(throws: (any Error).self) { try library.load() }
    #expect(throws: (any Error).self) { try library.save("text") }
  }

  @Test func `saves don't get in each other's way, and whoever reads meanwhile gets the old text or the new one`() throws {
    let library = library, shelf = shelf, over = DispatchGroup(), long = 2_000_000, failed = OSAllocatedUnfairLock(initialState: 0)
    try library.save(String(repeating: "0", count: long))
    for n in 1...4 {
      DispatchQueue.global().async(group: over) {
        for _ in 0..<10 { do { try library.save(String(repeating: "\(n)", count: long)) } catch { failed.withLock { $0 += 1 } } }
      }
    }
    while over.wait(timeout: .now()) == .timedOut {
      let text = try Data(contentsOf: shelf)
      #expect(text.count == long && text.first == text.last)
    }
    #expect(failed.withLock { $0 } == 0)
    #expect(try names(shelf.deletingLastPathComponent()) == ["books", "library.json"])
  }

  @Test func `a save that was killed halfway changes nothing`() throws {
    try library.save("old")
    try Data("ne".utf8).write(to: shelf.appendingPathExtension("new"))
    #expect(try Library(place.appending(path: "app")).load() == "old")
    let old = try FileHandle(forReadingFrom: shelf)
    try library.save("newer")
    #expect(try library.load() == "newer")
    #expect(try old.readToEnd() == Data("old".utf8), "the old file is replaced and never written to")
  }

  @Test func `a save doesn't wait for an import`() throws {
    let library = library, from = try book("Slow.cbz", archive(pages(2)))
    let held = DispatchSemaphore(value: 0), go = DispatchSemaphore(value: 0), over = DispatchSemaphore(value: 0)
    // Another app writes the file, or it is still on its way from the cloud: the import waits.
    Thread.detachNewThread { NSFileCoordinator().coordinate(writingItemAt: from, error: nil) { _ in held.signal(); go.wait() } }
    held.wait()
    Thread.detachNewThread { _ = try? library.add(from, coverWidth: 40); over.signal() }
    #expect(over.wait(timeout: .now() + 0.3) == .timedOut)
    try library.save("meanwhile")
    #expect(try library.load() == "meanwhile" && library.found("").isEmpty)
    go.signal()
    over.wait()
    #expect(library.found("").map(\.title) == ["Slow"])
  }

  @Test func `a book whose file is gone still has a cover and a page that says so`() throws {
    let new = try library.add(book("One.cbz", archive(pages(3))), coverWidth: 40), folder = books.appending(path: new.id)
    let cover = library.open(new.id).page(0, leafWidth: 40, leafHeight: 60)
    let words = "This book can't be opened. Its file is missing or damaged.\nAdd the file again to read on where you stopped."
    func check(_ why: Comment) {
      let lost = library.open(new.id)
      #expect(lost.wide == nil && abs(lost.shape - 2 / 3) < 1e-9, why)
      #expect(lost.page(0, leafWidth: 40, leafHeight: 60).bytes == cover.bytes, why)
      #expect(lost.page(1, leafWidth: 40, leafHeight: 60).bytes == notice(width: 40, height: 60, text: words).bytes, why)
    }
    let row = "[0,0,0,0,0,0,0,0]", about = #"{"title":"One","rtl":true,"cover_width":40,"cover_height":60,"pages":"#
    for bad in ["", "null", "{}", about + "[]}", about + "[\(row),[0,0]]}", about + "[\(row),[\(Int.max)0,0,0,0,0,0,0,0]]}", about + "\(row)}"] {
      try Data(bad.utf8).write(to: folder.appending(path: "book.json"))
      check("\(bad)")
      #expect(library.found("").isEmpty)
    }
    try Data((about + "[\(row)]}").utf8).write(to: folder.appending(path: "book.json"))
    #expect(library.open(new.id).wide == [false], "but one that is only odd can be opened")
    try files.removeItem(at: folder.appending(path: "book.cbz"))
    check("no file")
    try files.removeItem(at: folder)
    for i in 0..<2 { #expect(library.open(new.id).page(i, leafWidth: 40, leafHeight: 60).bytes == notice(width: 40, height: 60, text: words).bytes) }
    #expect(abs(library.open(new.id).shape - 2 / 3) < 1e-9)
  }

  @Test func `numbers in book.json that make no sense harm nobody`() throws {
    let new = try library.add(book("One.cbz", archive(pages(1))), coverWidth: 40), file = books.appending(path: "\(new.id)/book.json")
    for bad in [Int.min, -1, 1 << 40, .max] {
      for column in 0..<8 {
        let row = (0..<8).map { $0 == column ? bad : 0 }
        try Data(#"{"id":"\#(new.id)","title":"","rtl":true,"cover_width":\#(bad),"cover_height":\#(bad),"pages":[\#(row)]}"#.utf8).write(to: file)
        let open = library.open(new.id)
        #expect(0.5...1 ~= open.shape && open.page(0, leafWidth: 20, leafHeight: 30).height == 30)
      }
    }
  }

  @Test func `a page that can't be read says why`() throws {
    var all = pages(5)
    all[1].data = Data("no picture".utf8)
    let data = archive(all).changed("3.png", method: 99).changed("4.png", flags: 1)
    let new = try library.add(book("One.cbz", data), coverWidth: 40), open = library.open(new.id)
    func says(_ page: Int, _ why: String) -> Bool {
      open.page(page, leafWidth: 40, leafHeight: 60).bytes == notice(width: 40, height: 60, text: "Page \(page + 1) can't be shown.\n\(why)").bytes
    }
    #expect(says(1, "The picture is damaged, or of a kind that iPadOS can't read."))
    #expect(says(2, "It is packed with method 99."))
    #expect(says(3, "It is locked with a password."))
    #expect(new.pages == 5 && open.page(4, leafWidth: 40, leafHeight: 60).bytes.allSatisfy { $0 == 90 })
  }

  @Test func `the cover of a wide scan is its front half`() throws {
    let jacket = saved(picture(120, 90) { x, _ in [x < 60 ? 70 : 170] })
    let info = #"<ComicInfo><Title>Left to right</Title><Manga>No</Manga><Pages><Page Image="3" Type="FrontCover"/></Pages></ComicInfo>"#
    func front(_ files: [(name: String, data: Data)]) throws -> (Summary, UInt8) {
      let new = try library.add(book("\(files.count).cbz", archive(files)), coverWidth: 40), data = try Data(contentsOf: books.appending(path: "\(new.id)/cover.png"))
      let shown = try decodePage(Content(bytes: data, whole: true), width: 40, height: 60, cover: false).bytes
      #expect(new.cover_height == 60 && sizeOf(data) == Size(width: 40, height: 60) && Set(shown[(60 * 20 - 30)..<(60 * 20 - 10)]).count == 1)
      return (new, shown[60 * 20 - 20])
    }
    #expect(try front([("0.png", jacket)] + pages(2)).1 == 70)
    let (new, tone) = try front(pages(3) + [("9.png", jacket), ("extra/COMICINFO.XML", Data(info.utf8))])
    #expect(tone == 170 && !new.rtl && new.title == "Left to right")
    #expect(library.open(new.id).wide == [true, false, false, false])
    #expect(library.open(new.id).page(0, leafWidth: 40, leafHeight: 60).width == 80)
  }

  @Test func `the cover has the same tones on the shelf as in the book`() throws {
    let ramp = saved(picture(256, 384, CGColorSpace.linearGray) { x, _ in [UInt8(x)] })
    let new = try library.add(book("One.cbz", archive([("1.png", ramp)])), coverWidth: 256)
    let data = try Data(contentsOf: books.appending(path: new.cover.components(separatedBy: "?")[0]))
    let source = try #require(CGImageSourceCreateWithData(data as CFData, nil)), image = try #require(CGImageSourceCreateImageAtIndex(source, 0, nil))
    #expect(image.colorSpace?.model == .rgb && image.colorSpace?.name == CGColorSpace.sRGB)
    let shown = try decodePage(Content(bytes: data, whole: true), width: 256, height: 384, cover: false)
    #expect((0..<256).allSatisfy { shown.bytes[$0] == $0 })
  }

  @Test func `a cover keeps its colours and loses its edges`() throws {
    let front = saved(picture(300, 420) { x, _ in x < 10 || x >= 290 ? [0, 0, 0] : x < 150 ? [200, 30, 10] : [10, 30, 200] })
    let new = try library.add(book("One.cbz", archive([("0.png", front)] + pages(2))), coverWidth: 200)
    let data = try Data(contentsOf: books.appending(path: "\(new.id)/cover.png"))
    let shown = try decodePage(Content(bytes: data, whole: true), width: 200, height: 300, cover: false)
    #expect(!shown.grey && Array(shown.bytes.prefix(4)) == [200, 30, 10, 255] && Array(shown.bytes.suffix(4)) == [10, 30, 200, 255])
  }

  @Test func `a book has the shape of its ordinary pages`() throws {
    func shape(_ sizes: (Int, Int)...) throws -> Double {
      let all = sizes.enumerated().map { i, s in ("\(i).png", s.0 == 0 ? Data("no picture".utf8) : saved(picture(s.0, s.1) { _, _ in [UInt8(i)] })) }
      return try library.open(library.add(book("One.cbz", archive(all)), coverWidth: 40).id).shape
    }
    #expect(try shape((90, 100), (70, 100), (60, 90), (180, 100), (200, 100)) == 0.7)
    #expect(try shape((180, 100), (180, 100)) == 0.9, "a wide page is two of them")
    #expect(try shape((0, 0), (0, 0), (0, 0), (70, 100)) == 0.7, "a page that can't be read says nothing")
    #expect(try shape((0, 0)) == 2 / 3 && shape((10, 90)) == 0.5 && shape((300, 100)) == 1)
  }

  @Test func `pictures without an extension count, and sizes far into a file are found`() throws {
    let comment = Data([0xff, 0xfe, 0xff, 0xff]) + Data(count: 0xfffd), jpeg = saved(picture(90, 60) { _, _ in [99] }, .jpeg)
    let late = jpeg.prefix(2) + comment + comment + jpeg.dropFirst(2)  // its size comes after more than 64 KB
    let new = try library.add(book("One.cbz", archive([("a", pages(1)[0].data), ("b", late), ("c", Data("text".utf8))])), coverWidth: 40)
    #expect(new.pages == 2 && library.open(new.id).wide == [false, true])
  }

  @Test func `a file that is no book is refused with a sentence and leaves nothing behind`() throws {
    let folder = place.appending(path: "Folder.cbz"), closed = place.appending(path: "Closed"), secret = try book("Secret.cbz", archive(pages(1)))
    for new in [folder, closed] { try files.createDirectory(at: new, withIntermediateDirectories: true) }
    let hidden = try book("Closed/Hidden.cbz", archive(pages(1)))
    chmod(secret.path, 0)
    chmod(closed.path, 0)
    defer { chmod(closed.path, 0o700) }
    #expect(try refusal(book("Empty.cbz", Data())) == "Empty.cbz: This file is empty.")
    #expect(try refusal(book("Text.cbz", Data("text".utf8))) == "Text.cbz: This file is empty or damaged beyond reading.")
    #expect(try refusal(book("Rar.cbr", Data("Rar!".utf8))) == "Rar.cbr: This is a RAR archive. Only CBZ and ZIP files open.")
    #expect(try refusal(book("Notes.zip", archive([("a.txt", Data("text".utf8))]))) == "Notes.zip: There are no pictures in this file.")
    #expect(try refusal(book("Set.zip", archive([("1.CBZ", archive(pages(1)))]))) == "Set.zip: This file holds other books. Unpack it first.")
    #expect(refusal(folder) == "Folder.cbz: This file can't be opened.")
    #expect(refusal(secret) == "Secret.cbz: iPadOS no longer lets this app read that file. Pick it again.")
    #expect(refusal(hidden) == "Hidden.cbz: iPadOS no longer lets this app read that file. Pick it again.")
    #expect(refusal(place.appending(path: "Gone.cbz")) == "Gone.cbz: This file can't be copied. It may have moved.")
    #expect(try names(books) == [])
  }

  @Test func `a file that changes while it is copied is refused`() throws {
    let data = archive(pages(2)), from = try book("One.cbz", data), over = OSAllocatedUnfairLock(initialState: false), done = DispatchSemaphore(value: 0)
    let file = try FileHandle(forWritingTo: from)
    Thread.detachNewThread {
      var more = UInt64(0)
      while !over.withLock({ $0 }) { more += 1; try? file.truncate(atOffset: UInt64(data.count) + more % 1000) }
      done.signal()
    }
    let why = (0..<50).lazy.map { _ in self.refusal(from) }.first { !$0.hasPrefix("none") }
    over.withLock { $0 = true }
    done.wait()
    #expect(why == "One.cbz: This file changed while it was being copied. Add it again.")
    #expect(try library.add(from, coverWidth: 40).pages == 2)
  }

  private func run(_ command: String, _ file: URL) throws {
    let shell = Process()
    shell.executableURL = URL(filePath: "/bin/sh")
    shell.arguments = ["-ec", command, "", file.path]
    try shell.run()
    shell.waitUntilExit()
    #expect(shell.terminationStatus == 0, "\(command)")
  }

  /// The copy takes over what the original has.
  @Test(arguments: [
    #"mv "$1" "$1.x"; ln -s "$1.x" "$1""#, #"chflags uchg "$1""#, #"chflags uappnd "$1""#, #"chmod +a "everyone deny delete" "$1""#,
    #"ditto --hfsCompression "$1" "$1.x"; mv "$1.x" "$1"; stat -f %Sf "$1" | grep -q compressed"#,
  ])
  func `a file that is locked, compressed or only a link is copied like any other`(how: String) throws {
    let from = try book("One.cbz", archive(pages(2) + [("notes.txt", Data(count: 100_000))]))
    try run(how, from)
    let new = try library.add(from, coverWidth: 40)
    try run(#"chflags nouchg,nouappnd "$1"; chmod -N "$1""#, from)
    #expect(try files.attributesOfItem(atPath: books.appending(path: "\(new.id)/book.cbz").path)[.type] as? FileAttributeType == .typeRegular)
    #expect(new.title == "One" && new.pages == 2)
    try library.remove(new.id)
    #expect(try names(books) == [])
  }

  @Test func `the books stay out of the backup, and the places in them don't`() throws {
    try library.save("text")
    #expect(try books.resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup == true)
    for url in [shelf, shelf.deletingLastPathComponent()] { #expect(try url.resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup == false) }
  }
}

extension Data {
  /// An archive with a wrong byte in one page. The list of pages is as it was, and so is the id.
  fileprivate func damaged() -> Data {
    var data = self
    data[count / 2] ^= 0x55
    return data
  }

  /// An archive in which a file is packed in another way, or locked. Two places say so.
  fileprivate func changed(_ name: String, method: UInt8 = 0, flags: UInt8 = 0) -> Data {
    var data = self
    let name = Data(name.utf8), first = range(of: name)!, second = range(of: name, in: first.upperBound..<count)!
    for (flag, way) in [(first.lowerBound - 24, first.lowerBound - 22), (second.lowerBound - 38, second.lowerBound - 36)] {
      data[flag] = flags
      data[way] = method
    }
    return data
  }
}
