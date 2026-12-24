package tsundoku.book.motion

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** The light left where no sky can be seen, as between two pages at the spine. A page standing upright gets halfway: 0.65, as in the reference video. */
private const val DARKEST = 0.3f
/** How much of the sky behind its neighbours a sheet really loses. All of it would be true to life, but too grey to read. */
private const val NEIGHBOURS = 0.5f

/**
 * Lights an open book from the sky it can see. Every sheet starts at the spine, so from any point a neighbour hides
 * everything between the spine and its highest point. What is left has a closed form.
 *
 * The sheets of a [Picture] go from the one lying on the left to the one lying on the right. A flat page with nothing
 * above it gets exactly 1, so a page at rest shows its own white.
 */
class Light {
  private val x = ArrayList<FloatArray>()
  private val z = ArrayList<FloatArray>()
  private val lit = ArrayList<Sheet>()

  fun fall(on: Picture) {
    lit.clear()
    var twisted = false
    for (i in 0 until on.sheets) {
      val sheet = on.sheet(i)
      if (sheet.lit) lit.add(sheet) else sheet.light.fill(1f)
      if (abs(sheet.pose[1] - sheet.pose[2]) > 1e-4f) twisted = true
    }
    while (x.size < lit.size) {
      x.add(FloatArray(POINTS))
      z.add(FloatArray(POINTS))
    }
    end(1, 0)
    if (twisted) end(2, 2)
    else for (sheet in lit) for (i in 0 until POINTS) {
      sheet.light[i * 4 + 2] = sheet.light[i * 4]
      sheet.light[i * 4 + 3] = sheet.light[i * 4 + 1]
    }
  }

  /** The light at one end of the spine. [corner] says which angle of the free edge counts there, [at] where the answer goes. */
  private fun end(corner: Int, at: Int) {
    for (i in lit.indices) lit[i].curve(lit[i].pose[corner], x[i], z[i])
    for (a in lit.indices) for (i in 0 until POINTS) {
      lit[a].light[i * 4 + at] = shade(a, i, 1)
      lit[a].light[i * 4 + at + 1] = shade(a, i, -1)
    }
  }

  /** [side] is 1 for the side that faces right once the sheet stands up, -1 for the other. The two are mirror images. */
  private fun shade(a: Int, i: Int, side: Int): Float {
    val ownX = x[a]
    val ownZ = z[a]
    val from = max(i - 1, 0)
    val to = if (i == from) 1 else i
    var dx = (ownX[to] - ownX[from]) * side
    var dz = ownZ[to] - ownZ[from]
    val length = sqrt(dx * dx + dz * dz)
    dx /= length
    dz /= length
    val px = ownX[i] * side
    val pz = ownZ[i]

    // The sky runs from the horizon at +x round to the sheet itself. Neighbours raise its near end, a curl lowers its far end.
    var nearX = 1f
    var nearZ = 0f
    var b = a + side
    while (b in lit.indices) {
      for (j in 0 until POINTS step 4) {
        val ox = x[b][j] * side - px
        val oz = z[b][j] - pz
        if (oz <= 1e-4f) continue
        val d = sqrt(ox * ox + oz * oz)
        if (ox / d < nearX) {
          nearX = ox / d
          nearZ = oz / d
        }
      }
      b += side
    }
    var farX = dx
    var farZ = dz
    if (dz <= 0f) {
      farX = if (dx < 0f) -1f else 1f
      farZ = 0f
    }
    for (j in i + 2 until POINTS step 2) {
      val ox = ownX[j] * side - px
      val oz = ownZ[j] - pz
      if (oz <= 1e-4f) continue
      val d = sqrt(ox * ox + oz * oz)
      if (ox / d > farX) {
        farX = ox / d
        farZ = oz / d
      }
    }
    // The normal is the direction of the sheet turned a quarter towards the open side.
    val alone = dz * farZ + dx * farX - dx
    val seen = if (nearX <= farX) 0f else dz * farZ + dx * farX - dz * nearZ - dx * nearX
    return DARKEST + (1f - DARKEST) * (mix(alone, seen, NEIGHBOURS) / 2).coerceIn(0f, 1f)
  }

  private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
}
