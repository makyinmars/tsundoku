/// A side with nothing printed on it.
let BLANK = -1

/// Which page each side of each leaf shows, in reading order.
///
/// Sides 2k and 2k+1 face each other in spread k. Leaf k turns spread k into spread k+1: its front is side 2k+1 and
/// its back is side 2k+2. Leaf 0 is the cover. Side 0 is the table beside the closed book.
/// A wide page takes both sides of a spread, and each side draws the half that lies on it.
///
/// `shift` moves the pages up to the next wide one by a side, for a book whose pairs come out wrong.
func sides(wide: [Bool], shift: Bool) -> [Int] {
  let pages = wide.indices
  var out = [BLANK, 0]
  if wide[0] { out += [0, 0] }  // the closed book shows only its front half
  let start = pages.dropFirst().first { !wide[$0] }
  // The inside of a cover is blank. A wide page further on knows better: it has to start a spread.
  var blank = start == 1 && !wide[0]
  if let start, let next = pages.first(where: { $0 > start && wide[$0] }) { blank = (next - start) % 2 == 1 }
  for page in pages.dropFirst() {
    if page == start && blank != shift || wide[page] && out.count % 2 == 1 { out.append(BLANK) }
    out.append(page)
    if wide[page] { out.append(page) }
  }
  if out.count % 2 == 1 { out.append(BLANK) }
  return out
}

/// The spread that shows a page.
func spreadOf(_ sides: [Int], page: Int) -> Int { (sides.lastIndex(of: page) ?? 0) / 2 }

/// The page to remember for a spread: the first one on it.
func pageAt(_ sides: [Int], spread: Int) -> Int { sides[spread * 2] != BLANK ? sides[spread * 2] : sides[spread * 2 + 1] }
