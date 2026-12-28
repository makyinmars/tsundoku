import Foundation

// What Blood and the book view say to each other, and what the view makes of it. No UIKit, no clock, no drawing.
//
// Blood says which book lies open and how its reader has it. The view says where the reader is. Neither says that a book opens, closes or
// fails: the view gets from any wish to any other by itself. The desk decides at once, and a motion only shows it. So any motion can be cut
// short, and nobody ever waits for one. Blood's half is app/src/border.blood.

// ---------- what crosses ----------

/// The book Blood wants to see open.
struct Wish: Equatable {
  let book: String
  /// Where the book opens. Later it only counts with a new `go`, because the view's own word is newer.
  let page: Int
  /// Another number each time Blood itself moves the page.
  let go: Int
  /// It reads from right to left.
  let rtl: Bool
  /// Its pages sit one side further on, for scans whose pairs come out wrong.
  let shift: Bool
  /// Blood's menus lie over the book.
  let menus: Bool
  /// Page flip motion: "system", "bend", or "instant".
  let flip: String
  /// Open straight to the page without the lift and riffle.
  let straight: Bool
  /// Taps near the edges turn pages.
  let taps: Bool
  /// Swap which edge tap turns forward and which turns back.
  let swap: Bool

  init(
    book: String, page: Int, go: Int, rtl: Bool, shift: Bool, menus: Bool,
    flip: String = "system", straight: Bool = false, taps: Bool = true, swap: Bool = false
  ) {
    self.book = book; self.page = page; self.go = go; self.rtl = rtl; self.shift = shift; self.menus = menus
    self.flip = flip; self.straight = straight; self.taps = taps; self.swap = swap
  }

  /// Nil is the shelf, and `{}` in Blood's text. Anything odd throws, and then the old wish stays: `try? desk.show(Wish.of(value))`. With a
  /// `try?` around this alone nobody could tell the two apart.
  static func of(_ value: [String: Any]) throws -> Wish? {
    // Expo brings a true and a 1 both as an NSNumber, and `as?` takes either for the other.
    func field<T>(_ name: String) throws -> T {
      let any = value[name] as CFTypeRef
      guard let it = any as? T, (CFGetTypeID(any) == CFBooleanGetTypeID()) == (T.self == Bool.self) else { throw NotAWish(field: name) }
      return it
    }
    if value.isEmpty { return nil }
    return try Wish(
      book: field("book"), page: field("page"), go: field("go"), rtl: field("rtl"), shift: field("shift"), menus: field("menus"),
      flip: field("flip"), straight: field("straight"), taps: field("taps"), swap: field("swap")
    )
  }
}

struct NotAWish: Error { let field: String }

/// All the view ever says. Every word names its book, so it is right whenever it arrives.
enum Word: Equatable {
  /// The reader is at this page now: a book opened there, a finger let go, or Blood moved the page.
  case at(book: String, page: Int)
  /// A tap in the middle.
  case middle(book: String)
  /// Android's Back. An iPad has none: this, `back()` and `takesBack` are here so that both desks run desk.txt.
  case back(book: String)

  var text: String {
    switch self {
    case .at(let book, let page): #"{"At":{"book":"\#(book)","page":\#(page)}}"#
    case .middle(let book): #"{"Middle":{"book":"\#(book)"}}"#
    case .back(let book): #"{"Back":{"book":"\#(book)"}}"#
    }
  }
}

// ---------- what the view does ----------

/// What is to be done now, in this order. What an act needs to know stands in `Desk.out`.
enum Act: Equatable {
  /// Read the book's list of pages, off this thread, and answer with `Desk.read`.
  case read(book: String)
  /// Take the book out of its slot and open it at its leaf.
  case lift
  /// The book lies open at its leaf, without a motion. Whatever moved is over, and a finger that is still down holds nothing.
  case lie
  /// Fold it, from however it is, into its slot, wherever that is by now. Then `Desk.home`.
  case fold
  /// No book is out any more. Whatever moved is over, and the shelf shows its own cover again.
  case away
  case say(Word)
}

/// The one book that is out of its slot, or about to be.
enum Out: Equatable {
  /// Its list of pages is being read. Nothing has moved yet.
  case fetching(book: String)
  /// It lies open, or is on its way there.
  case open(Open)
  /// It is on its way home.
  case folding(book: String)

  var book: String {
    switch self {
    case .fetching(let book), .folding(let book): book
    case .open(let open): open.book
    }
  }

  struct Open: Equatable {
    let book: String
    var layout: Layout
    /// A page on show: the first one of its spread, unless the pairs were changed since. So changing them back and forth never drifts.
    var page: Int
    /// It can't be read, and its one page says so. It has no places, so what Blood knows of it stays.
    let lost: Bool

    /// How many leaves have turned.
    var leaf: Int { layout.turned(page) }

    /// The cover, and any page the book doesn't have, is the start.
    func at(_ page: Int) -> Open {
      Open(book: book, layout: layout, page: layout.turned(page) > 0 ? page : layout.page(turned: 0), lost: lost)
    }
  }
}

/// A cover, and the page that says why there are no others.
private let NOTICE = [false, false]

/// Holds one book at a time and gets from any wish to any other. Every call says what to do now. It lives on the thread of the touches and
/// the motion, so nobody ever acts on an older decision.
final class Desk {
  /// Blood's newest. The ones before it are history.
  private var wish: Wish?
  private(set) var out: Out?
  /// Nobody is to see a motion: there is no surface, or Reduce motion is on. A new view has no surface yet.
  private var still = true

  /// The touches are for the book. Once it goes home, the shelf has them again, so nobody waits for that.
  var takesTouches: Bool {
    switch out {
    case .open, .fetching: true
    case .folding, nil: false
    }
  }

  /// Back is the view's as long as any book is out. Blood hears late: a second Back would leave the app.
  var takesBack: Bool { out != nil }

  /// The status bar is away while somebody reads.
  var hidesBars: Bool { wish?.menus == false }

  /// Blood has a new wish.
  func show(_ new: Wish?) -> [Act] {
    let old = wish
    wish = new
    switch out {
    case nil: return fetch()
    case .fetching(let book): return new?.book == book ? [] : fetch()
    case .folding: return []  // one after the other
    case .open(let now):
      guard let new, new.book == now.book else { return putBack() }
      let moved = new.go != old?.go
      var next = now
      next.layout = Layout(wide: now.layout.wide, rightToLeft: new.rtl, shift: new.shift)
      if moved { next = next.at(new.page) }
      return (next == now ? [] : lay(next)) + (moved ? say(next) : [])
    }
  }

  /// The list of pages is there: which ones are `wide`, or nil if the book can't be read. If there is nothing to do after that, nobody
  /// waits for this book any more, and it can be closed.
  func read(_ book: String, wide: [Bool]?) -> [Act] {
    guard let wish, out == .fetching(book: book) else { return [] }
    let layout = Layout(wide: wide ?? NOTICE, rightToLeft: wish.rtl, shift: wish.shift)
    let new = Out.Open(book: book, layout: layout, page: 0, lost: wide == nil).at(wish.page)
    out = .open(new)
    return [still || wish.straight ? .lie : .lift] + say(new)
  }

  /// A finger let go, or tapped a side: once every page in the air is down, this many leaves will have turned.
  func went(_ leaf: Int) -> [Act] {
    guard case .open(var now) = out, leaf != now.leaf else { return [] }
    now.page = now.layout.page(turned: leaf)
    out = .open(now)
    return say(now)
  }

  /// A tap in the middle of the open book.
  func middle() -> [Act] {
    guard case .open(let now) = out else { return [] }
    return [.say(.middle(book: now.book))]
  }

  /// Back is meant for the book Blood has open. Over one that only goes home it means nothing.
  func back() -> [Act] { wish.map { [.say(.back(book: $0.book))] } ?? [] }

  /// The folded book lies over its slot.
  func home() -> [Act] {
    guard case .folding = out else { return [] }
    return away()
  }

  /// True when the surface has gone or Reduce motion is on, false when neither is so any more.
  func still(_ new: Bool) -> [Act] {
    if new == still { return [] }
    still = new
    switch out {
    case .open where new: return [.lie]
    case .folding where new: return away()
    default: return []
    }
  }

  private func fetch() -> [Act] {
    out = wish.map { .fetching(book: $0.book) }
    return wish.map { [.read(book: $0.book)] } ?? []
  }

  private func putBack() -> [Act] {
    if still { return away() }
    out = out.map { .folding(book: $0.book) }
    return [.fold]
  }

  private func away() -> [Act] { [.away] + fetch() }

  private func lay(_ next: Out.Open) -> [Act] {
    out = .open(next)
    return [.lie]
  }

  private func say(_ now: Out.Open) -> [Act] { now.lost ? [] : [.say(.at(book: now.book, page: now.page))] }
}
