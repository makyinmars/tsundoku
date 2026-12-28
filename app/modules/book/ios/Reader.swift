import CoreGraphics
import Metal
import QuartzCore
import os

private let log = Logger(subsystem: "tsundoku", category: "book")

/// Puts the book and its pictures together. Everything here runs on the main thread.
final class Reader {
  private let book: Book
  /// How often the screen refreshes, in Hz.
  private let rate: () -> Double
  private let wake: () -> Void
  private let tell: (News) -> Void
  private var painter: Painter?
  private var pictures: Pictures?
  private var pages: Pages?
  /// Until a book comes, that of a book with one page.
  private var layout = Layout(wide: [false], rightToLeft: true, shift: false)
  private var wide = 0
  private var high = 0
  private var before = 0.0
  /// The next frame is the first one of an opening.
  private var lifted = false
  /// A book is out whose first pages have not come yet.
  private var missing = false

  /// A frame with the book in it has been handed over, so the shelf's own cover may go.
  private(set) var seen = false

  /// When the finger last touched the shelf, to see how long a book takes to start moving.
  var tapped = 0.0

  var calm: Bool {
    get { book.calm }
    set { book.calm = newValue }
  }
  var edgeTaps: Bool {
    get { book.edgeTaps }
    set { book.edgeTaps = newValue }
  }
  var swapTaps: Bool {
    get { book.swapTaps }
    set { book.swapTaps = newValue }
  }

  init(_ book: Book, rate: @escaping () -> Double, wake: @escaping () -> Void, tell: @escaping (News) -> Void) {
    self.book = book
    self.rate = rate
    self.wake = wake
    self.tell = tell
  }

  /// The GPU is ready. Until then nothing can be drawn, and no book may be lifted.
  func created(_ device: MTLDevice, _ painter: Painter) {
    self.painter = painter
    pictures = Pictures(device: device, arrived: wake)
    fit()
  }

  /// The `pages` are this reader's from here on, until the book is back on the shelf.
  func take(_ pages: Pages) {
    self.pages = pages
    fit()
  }

  /// `copy` is the shelf's own picture of the cover.
  func lift(_ open: Out.Open, _ slot: @escaping () -> Slot, _ copy: CGImage?) {
    lay(open.layout)
    pictures?.lend(copy)
    book.open(slot, leaves: layout.leaves, place: open.leaf)
    lifted = true
    missing = true
  }

  func lie(_ open: Out.Open) {
    lay(open.layout)
    book.lay(leaves: layout.leaves, place: open.leaf)
    seen = book.out  // without its pages it is not drawn, so the shelf shows its cover again
  }

  func fold(_ slot: @escaping () -> Slot) { book.close(slot) }

  func away() {
    book.putAway()
    seen = false
    pictures?.lend(nil)
    pictures?.show(nil)
    pages = nil
  }

  func touch(_ change: (Book) -> Void) {
    change(book)
    tellAll()
  }

  private func lay(_ new: Layout) {
    layout = new
    book.mirror = new.rightToLeft ? 1 : -1
    book.printed = new.page(.inside) != BLANK
  }

  /// The size of a page depends on the screen and on the book.
  private func fit() {
    guard let pages, wide != 0 else { return }  // no surface yet
    book.room(wide, high, tall: 1 / pages.shape)
    let (width, height) = (book.pageWide, book.pageTall)  // the pictures are made on other threads, which may not ask the book
    pictures?.show { pages.page($0, leafWidth: width, leafHeight: height) }
  }

  // ---------- what the loop calls ----------

  func scale(_ scale: Double) { book.scale(scale) }

  func resized(_ width: Int, _ height: Int) {
    (wide, high) = (width, height)
    fit()
  }

  /// Draws one frame. True asks for another one, so a still picture costs nothing.
  func draw(_ now: Double, into target: MTLTexture, with commands: MTLCommandBuffer) -> Bool {
    guard let painter, let pictures else { return false }
    pictures.want(numbers(book.faces()))
    // A page answers the finger in the very first frame. The opening begins with the cover still in its slot.
    let dt = lifted ? 0 : before != 0 ? min(now - before, 0.05) : 1 / rate()
    lifted = false
    let ready = pictures.ready(numbers(book.urgent()))
    if ready && missing {
      missing = false
      log.notice("pages there \(self.sinceTap) ms after the touch")
    }
    let moving = book.advance(dt, now: now, ready: ready)
    painter.draw(book.picture(), into: target, with: commands) { skin($0, pictures) }
    before = moving ? now : 0
    return moving
  }

  /// The frame is on its way to the screen, so what it shows may now be told.
  func shown() {
    if book.out && !seen { log.notice("first frame \(self.sinceTap) ms after the touch") }
    seen = book.out
    tellAll()
  }

  private var sinceTap: Int { Int((CACurrentMediaTime() - tapped) * 1000) }

  private func tellAll() {
    while !book.news.isEmpty { tell(book.news.removeFirst()) }
  }

  private func numbers(_ faces: [Face]) -> [Int] { faces.map(layout.page).filter { $0 != BLANK } }

  /// The cover wears the shelf's own picture of it, which shows the front alone, also when the scan is the whole jacket.
  private func skin(_ face: Face, _ pictures: Pictures) -> Skin {
    if face == .cover, pictures.lends(small: book.small), let lent = pictures.lent { return Skin(texture: lent, start: 0, width: 1) }
    let (start, width) = layout.part(face)
    return Skin(texture: pictures.texture(layout.page(face)), start: start, width: width)
  }
}
