/// Which page and which part of it each face of the paper shows.
struct Layout: Equatable {
  let wide: [Bool], rightToLeft: Bool, shift: Bool
  /// Its sides, worked out once: the drawing asks on every frame.
  private let shown: [Int]

  init(wide: [Bool], rightToLeft: Bool, shift: Bool) {
    (self.wide, self.rightToLeft, self.shift) = (wide, rightToLeft, shift)
    shown = sides(wide: wide, shift: shift)
  }

  /// Leaves after the cover. The last one has a front and nothing behind it, so it must not turn.
  var leaves: Int { shown.count / 2 - 1 }

  private func side(_ face: Face) -> Int {
    switch face {
    case .cover: 1
    case .inside: 2
    case .page(let index): index + 2
    }
  }

  /// BLANK for plain paper.
  func page(_ face: Face) -> Int { shown.indices.contains(side(face)) ? shown[side(face)] : BLANK }

  /// Where the face starts in its picture, and how much of the width it shows. Odd sides lie on the left in a right-to-left book.
  func part(_ face: Face) -> (start: Float, width: Float) {
    let page = page(face)
    if page == BLANK || !wide[page] { return (0, 1) }
    return (side(face) % 2 == 1) == rightToLeft ? (0, 0.5) : (0.5, 0.5)
  }

  /// How many leaves have turned when a page is on show, and the page to remember for that: the first one. A book with nothing but a cover
  /// has just that.
  func turned(_ page: Int) -> Int { max(0, (shown.firstIndex(of: page) ?? 0) / 2 - 1) }
  func page(turned: Int) -> Int { shown.dropFirst(2 * turned + 2).first { $0 != BLANK } ?? 0 }
}
