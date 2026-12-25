import simd

/// What a side of a sheet shows.
enum Face: Hashable {
  case cover, inside
  case page(Int)
}

/// A sheet to draw. Book space: the spine is at x = 0, x points right, y up along the spine and z at the reader, in page
/// widths. The sheet's angles are 0 while it lies on the left and pi on the right, as a leaf's are.
struct Sheet {
  /// Root, top and bottom.
  let pose: SIMD3<Float>
  /// Length from the spine, where the spine end is (x and z), half the height of the page.
  let lie: SIMD4<Float>
  /// What the two sides show, or nil for a side nobody can see. The upper side faces the reader while the sheet lies on the left.
  let upper: Face?, lower: Face?
  /// A page of paper, which darkens towards the fold and as it stands up. Otherwise a side of the cover.
  let page: Bool

  init(_ pose: Pose, _ length: Float, _ x: Float, _ z: Float, _ tall: Float, _ upper: Face?, _ lower: Face?, page: Bool = true) {
    self.pose = [Float(pose.root), Float(pose.top), Float(pose.bottom)]
    lie = [length, x, z, tall / 2]
    self.upper = upper
    self.lower = lower
    self.page = page
  }
}

/// A flat box hinged along a line parallel to the spine: the boards, the spine and the two stacks of pages.
struct Slab { let angle, x, z, from, to, reach, tall: Float, paper: Bool }

/// The soft shadow under the book.
struct Shadow { let left, right, half, blur, drop, strength: Float }

/// Everything one frame shows. The drawing side adds no decisions of its own.
struct Picture {
  /// From page widths to clip space, with a depth from -1 to 1 as in OpenGL.
  let camera: simd_float4x4
  let dim: Float
  /// How much paper darkens as it stands up.
  let shade: Float
  let shadow: Shadow
  let slabs: [Slab]
  /// From the left to the right, because each one shades the ones beside it.
  let sheets: [Sheet]
}

/// A stiff sheet at one angle.
func stiff(_ angle: Double) -> Pose { Pose(root: angle, top: angle, bottom: angle) }

let LEFT = stiff(0)
