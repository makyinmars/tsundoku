package tsundoku.book.motion

/** What a side of a sheet shows. */
sealed interface Face {
  data object Cover : Face
  data object Inside : Face
  data class Page(val index: Int) : Face
}

/**
 * A sheet to draw. Book space: the spine is at x = 0, x points right, y up along the spine and z at the reader, in page
 * widths. The sheet's angles are 0 while it lies on the left and PI on the right, as a leaf's are.
 */
class Sheet(
  pose: Pose, length: Float, x: Float, z: Float, tall: Float,
  /** What the two sides show, or null for a side nobody can see. The upper side faces the reader while the sheet lies on the left. */
  val upper: Face?,
  val lower: Face?,
  /** A page of paper, which darkens towards the fold and as it stands up. Otherwise a side of the cover. */
  val page: Boolean = true,
) {
  val pose = floatArrayOf(pose.root.toFloat(), pose.top.toFloat(), pose.bottom.toFloat())
  /** Length from the spine, where the spine end is (x and z), half the height of the page. */
  val lie = floatArrayOf(length, x, z, tall / 2)
}

/** A flat box hinged along a line parallel to the spine: the boards, the spine and the two stacks of pages. */
class Slab(
  val angle: Float, val x: Float, val z: Float, val from: Float, val to: Float, val reach: Float, val tall: Float, val paper: Boolean,
)

/** Everything one frame shows. The drawing side adds no decisions of its own. */
class Picture(
  /** From page widths to clip space, column by column. */
  val camera: FloatArray,
  val dim: Float,
  /** How much paper darkens as it stands up. */
  val shade: Float,
  /** The soft shadow under the book: left, right, half height, blur, drop, strength. */
  val shadow: FloatArray,
  val slabs: List<Slab>,
  /** From the left to the right, because each one shades the ones beside it. */
  val sheets: List<Sheet>,
)

/** A stiff sheet at one angle. */
fun stiff(angle: Double) = Pose(angle, angle, angle)

val LEFT = stiff(0.0)
