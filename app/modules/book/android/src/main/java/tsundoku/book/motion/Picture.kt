package tsundoku.book.motion

import kotlin.math.PI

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
class Sheet {
  val pose = FloatArray(3)
  /** Length from the spine, where the spine end is (x and z), half the height of the page. */
  val lie = FloatArray(4)
  /** What the two sides show, or null for a side nobody can see. The upper side faces the reader while the sheet lies on the left. */
  var upper: Face? = null
  var lower: Face? = null
  /** A page of paper, which darkens towards the fold and as it stands up. Otherwise a side of the cover. */
  var page = true

  fun set(pose: Pose, length: Float, x: Float, z: Float, tall: Float) {
    this.pose[0] = pose.root.toFloat()
    this.pose[1] = pose.top.toFloat()
    this.pose[2] = pose.bottom.toFloat()
    lie[0] = length
    lie[1] = x
    lie[2] = z
    lie[3] = tall / 2
  }
}

/** A flat box hinged along a line parallel to the spine: the boards, the spine and the two stacks of pages. */
class Slab {
  var angle = 0f
  var x = 0f
  var z = 0f
  var from = 0f
  var to = 0f
  var reach = 0f
  var tall = 0f
  var paper = false

  fun set(angle: Float, x: Float, z: Float, from: Float, to: Float, reach: Float, tall: Float, paper: Boolean) {
    this.angle = angle
    this.x = x
    this.z = z
    this.from = from
    this.to = to
    this.reach = reach
    this.tall = tall
    this.paper = paper
  }
}

/** Everything one frame shows. The drawing side adds no decisions of its own. */
class Picture {
  /** From page widths to clip space, column by column. */
  val camera = FloatArray(16)
  var dim = 0f
  /** How much paper darkens as it stands up. */
  var shade = 1f

  /** The soft shadow under the book: left, right, half height, blur, drop, strength. */
  val shadow = FloatArray(6)

  private val sheetPool = ArrayList<Sheet>()
  private val slabPool = ArrayList<Slab>()
  var sheets = 0
    private set
  var slabs = 0
    private set

  fun clear() {
    dim = 0f
    shadow.fill(0f)
    sheets = 0
    slabs = 0
  }

  fun sheet(i: Int) = sheetPool[i]
  fun slab(i: Int) = slabPool[i]

  fun addSheet(): Sheet {
    if (sheets == sheetPool.size) sheetPool.add(Sheet())
    return sheetPool[sheets++].also {
      it.upper = null
      it.lower = null
      it.page = true
    }
  }

  fun addSlab(): Slab {
    if (slabs == slabPool.size) slabPool.add(Slab())
    return slabPool[slabs++]
  }
}

/** A stiff sheet at one angle. */
fun stiff(angle: Double) = Pose(angle, angle, angle)

val LEFT = stiff(0.0)
val RIGHT = stiff(PI)
