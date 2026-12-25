package tsundoku.book.gl

import android.opengl.GLES30.*
import tsundoku.book.motion.Face
import tsundoku.book.motion.LEFT
import tsundoku.book.motion.Picture
import tsundoku.book.motion.Sheet
import tsundoku.book.motion.Slab
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What a side of a sheet wears: a texture, where the side starts in it, and how much of the width it shows. */
class Skin(val texture: Int, val start: Float, val width: Float)

/** Draws a [Picture]. It belongs to the GL context that is current when it is made. */
class Painter {
  private val sheet = Program(SHEET_VERTEX, SHEET_FRAGMENT)
  private val solid = Program(SOLID_VERTEX, SOLID_FRAGMENT)
  private val shade = Program(SHADOW_VERTEX, SHADOW_FRAGMENT)
  /** The grid every sheet is drawn with, and the order of its corners. */
  private val grid = IntArray(2)
  private val quads = ByteBuffer.allocateDirect(4 * 4 * 6 * 64).order(ByteOrder.nativeOrder()).asFloatBuffer()

  init {
    val corners = ByteBuffer.allocateDirect(POINTS * (ROWS + 1) * 8).order(ByteOrder.nativeOrder()).asFloatBuffer()
    for (row in 0..ROWS) for (i in 0 until POINTS) corners.put(i.toFloat()).put(row.toFloat() / ROWS)
    corners.position(0)
    val order = ByteBuffer.allocateDirect(CORNERS * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
    for (row in 0 until ROWS) for (i in 0 until POINTS - 1) {
      val a = row * POINTS + i
      for (c in intArrayOf(a, a + 1, a + POINTS, a + 1, a + POINTS + 1, a + POINTS)) order.put(c.toShort())
    }
    order.position(0)
    glGenBuffers(2, grid, 0)
    glBindBuffer(GL_ARRAY_BUFFER, grid[0])
    glBufferData(GL_ARRAY_BUFFER, POINTS * (ROWS + 1) * 8, corners, GL_STATIC_DRAW)
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, grid[1])
    glBufferData(GL_ELEMENT_ARRAY_BUFFER, CORNERS * 2, order, GL_STATIC_DRAW)
    glEnableVertexAttribArray(0)
    glDepthFunc(GL_LEQUAL)
    glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
    // A driver finishes a program the first time it draws. That belongs here and not under the first tap.
    val slab = Slab(0f, 0f, 0f, 0f, 0f, 0f, 0f, false)
    val sheet = Sheet(LEFT, 0f, 0f, 0f, 0f, Face.Cover, null, page = false)
    draw(Picture(FloatArray(16), 0f, 1f, floatArrayOf(0f, 0f, 0f, 0f, 0f, 1f), listOf(slab), listOf(sheet))) { Skin(0, 0f, 1f) }
  }

  fun draw(picture: Picture?, skin: (Face) -> Skin) {
    glClearColor(0f, 0f, 0f, picture?.dim ?: 0f)
    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
    if (picture == null) return

    glEnable(GL_BLEND)
    glDisable(GL_DEPTH_TEST)
    drawShadow(picture)
    glDisable(GL_BLEND)
    glEnable(GL_DEPTH_TEST)
    drawSlabs(picture)
    drawSheets(picture, skin)
  }

  private fun drawShadow(picture: Picture) {
    val (left, right, half, blur, drop) = picture.shadow
    if (picture.shadow[5] <= 0f) return
    glUseProgram(shade.id)
    glUniformMatrix4fv(shade.place("camera"), 1, false, picture.camera, 0)
    glUniform4f(shade.place("box"), left, right, -half - drop, half - drop)
    glUniform2f(shade.place("soft"), blur, picture.shadow[5])
    glDisableVertexAttribArray(0) // the four corners come from their numbers
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    glEnableVertexAttribArray(0)
  }

  private fun drawSlabs(picture: Picture) {
    quads.clear()
    picture.slabs.forEach(::sides)
    val corners = quads.position() / 4
    if (corners == 0) return
    glUseProgram(solid.id)
    glUniformMatrix4fv(solid.place("camera"), 1, false, picture.camera, 0)
    glBindBuffer(GL_ARRAY_BUFFER, 0)
    glEnableVertexAttribArray(1)
    quads.position(0)
    glVertexAttribPointer(0, 3, GL_FLOAT, false, 16, quads)
    quads.position(3)
    glVertexAttribPointer(1, 1, GL_FLOAT, false, 16, quads)
    glDrawArrays(GL_TRIANGLES, 0, corners)
    glDisableVertexAttribArray(1)
  }

  /** The bottom, top and free edge of a slab, and the hinge and flat faces of a board. */
  private fun sides(slab: Slab) {
    val dx = -cos(slab.angle)
    val dz = sin(slab.angle)
    val h = slab.tall / 2
    fun corner(u: Float, v: Float, w: Float, light: Float) {
      quads.put(slab.x + dx * u + dz * w).put(v).put(slab.z + dz * u - dx * w).put(light)
    }
    fun quad(light: Float, a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray) {
      for (p in arrayOf(a, b, c, a, c, d)) corner(p[0], p[1], p[2], light)
    }
    val base = if (slab.paper) 0.9f else 0.07f
    val r = slab.reach
    val (lo, hi) = slab.from to slab.to
    quad(base * 0.86f, floatArrayOf(0f, -h, lo), floatArrayOf(r, -h, lo), floatArrayOf(r, -h, hi), floatArrayOf(0f, -h, hi))
    quad(base * 0.7f, floatArrayOf(0f, h, lo), floatArrayOf(r, h, lo), floatArrayOf(r, h, hi), floatArrayOf(0f, h, hi))
    quad(base * 0.94f, floatArrayOf(r, -h, lo), floatArrayOf(r, h, lo), floatArrayOf(r, h, hi), floatArrayOf(r, -h, hi))
    if (!slab.paper) {
      quad(base * 0.94f, floatArrayOf(0f, -h, lo), floatArrayOf(0f, h, lo), floatArrayOf(0f, h, hi), floatArrayOf(0f, -h, hi))
      quad(base, floatArrayOf(0f, -h, lo), floatArrayOf(r, -h, lo), floatArrayOf(r, h, lo), floatArrayOf(0f, h, lo))
      quad(base, floatArrayOf(0f, -h, hi), floatArrayOf(r, -h, hi), floatArrayOf(r, h, hi), floatArrayOf(0f, h, hi))
    }
  }

  private fun drawSheets(picture: Picture, skin: (Face) -> Skin) {
    val mirrored = picture.camera[0] < 0f // the camera swaps left and right for a book that reads from left to right
    glUseProgram(sheet.id)
    glUniformMatrix4fv(sheet.place("camera"), 1, false, picture.camera, 0)
    glUniform1f(sheet.place("shade"), picture.shade)
    glBindBuffer(GL_ARRAY_BUFFER, grid[0])
    glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, 0)
    glEnable(GL_CULL_FACE)
    glEnable(GL_POLYGON_OFFSET_FILL)
    for ((i, s) in picture.sheets.withIndex()) {
      glUniform3fv(sheet.place("pose"), 1, s.pose, 0)
      glUniform4fv(sheet.place("lie"), 1, s.lie, 0)
      glUniform1f(sheet.place("fold"), if (s.page) 1f else 0f)
      // Each side is shaded by the sheet beside it. The outside of the cover has none, and keeps its light.
      // Where two sheets touch, a few steps of depth say which one lies on top: on the left the later one, on the right the earlier one.
      s.upper?.let {
        glPolygonOffset(0f, -STEPS * i)
        if (s.page) beside(picture.sheets[i + 1].pose, FRONT, PI.toFloat()) else beside(s.pose, 0f, 0f)
        side(skin(it), false, mirrored)
      }
      s.lower?.let {
        glPolygonOffset(0f, STEPS * i)
        beside(picture.sheets[i - 1].pose, if (s.page) BACK else INSIDE, 0f)
        side(skin(it), true, mirrored)
      }
    }
    glDisable(GL_POLYGON_OFFSET_FILL)
    glDisable(GL_CULL_FACE)
  }

  /** The next sheet on this side. The side itself loses the share [dark] of its light standing upright, and [across] is the page it faces. */
  private fun beside(pose: FloatArray, dark: Float, across: Float) {
    glUniform3fv(sheet.place("beside"), 1, pose, 0)
    glUniform2f(sheet.place("dark"), dark, across)
  }

  /** The upper side faces the reader while the sheet lies on the left, with its spine at the right of the picture. */
  private fun side(skin: Skin, lower: Boolean, mirrored: Boolean) {
    glCullFace(if (lower == mirrored) GL_BACK else GL_FRONT)
    glBindTexture(GL_TEXTURE_2D, skin.texture)
    val spine = if (lower == mirrored) 1f else 0f
    glUniform2f(sheet.place("ends"), skin.start + skin.width * spine, skin.start + skin.width * (1f - spine))
    glDrawElements(GL_TRIANGLES, CORNERS, GL_UNSIGNED_SHORT, 0)
  }
}

/** A linked pair of shaders that remembers where its values go. */
private class Program(vertex: String, fragment: String) {
  val id = glCreateProgram()
  private val places = HashMap<String, Int>()

  init {
    for ((kind, source) in listOf(GL_VERTEX_SHADER to vertex, GL_FRAGMENT_SHADER to fragment)) {
      val shader = glCreateShader(kind)
      glShaderSource(shader, source)
      glCompileShader(shader)
      val fine = IntArray(1)
      glGetShaderiv(shader, GL_COMPILE_STATUS, fine, 0)
      check(fine[0] == GL_TRUE) { glGetShaderInfoLog(shader) }
      glAttachShader(id, shader)
      glDeleteShader(shader)
    }
    glLinkProgram(id)
    val fine = IntArray(1)
    glGetProgramiv(id, GL_LINK_STATUS, fine, 0)
    check(fine[0] == GL_TRUE) { glGetProgramInfoLog(id) }
  }

  fun place(name: String) = places.getOrPut(name) { glGetUniformLocation(id, name) }
}

/** Points from the spine to the free edge, and rows from the top of a page to the bottom: a leaf pulled at a corner is slanted. */
private const val POINTS = 33
private const val ROWS = 8
private const val CORNERS = (POINTS - 1) * ROWS * 6

/** The share of its light that a side loses standing upright, as measured in the reference video. */
private const val FRONT = 0.39f
private const val BACK = 0.32f
private const val INSIDE = 0.16f

/** Steps of the depth buffer between two touching sheets. Rounding is off by up to three, and the thinnest gap in a book has hundreds. */
private const val STEPS = 8f

/** The curve is that of point() in Leaf.kt, for every row between the two corners of the free edge. */
private const val SHEET_VERTEX = """#version 300 es
precision highp float;
uniform mat4 camera;
uniform vec3 pose;
uniform vec4 lie;
uniform vec2 ends;
uniform vec3 beside;
uniform vec2 dark;
uniform float shade;
layout(location = 0) in vec2 at;
out vec2 spot;
out float light;
out float along;

// The straight line from the spine to a point of a sheet: its angle and its length.
vec2 line(vec3 sheet, float s) {
  float turn = (sheet.x - mix(sheet.y, sheet.z, at.y)) * s * 0.5;
  return vec2(sheet.x - turn, s * (abs(turn) < 0.01 ? 1.0 - turn * turn / 6.0 : sin(turn) / turn));
}

// The share of the sky that a sheet reaching to one point hides from another.
float hidden(vec2 to, vec2 from) {
  float gap = abs(to.x - from.x);
  vec2 way = vec2(to.y * cos(gap) - from.y, to.y * sin(gap));
  return 0.5 + 0.5 * way.x / max(length(way), 0.0001);
}

void main() {
  along = at.x / float(${POINTS - 1});
  vec2 here = line(pose, along);
  float r = lie.x * here.y;
  gl_Position = camera * vec4(lie.y - r * cos(here.x), mix(lie.w, -lie.w, at.y), lie.z + r * sin(here.x), 1.0);
  spot = vec2(mix(ends.x, ends.y, along), at.y);
  float upright = sin(mix(pose.x, mix(pose.y, pose.z, at.y), along));
  // The page across hides a part too, but that is in the measured loss already.
  float more = dark.x > 0.0 ? max(0.0, hidden(line(beside, 1.0), here) - hidden(vec2(dark.y, 1.0), here)) : 0.0;
  light = mix(1.0, (1.0 - dark.x * upright) * (1.0 - 0.15 * more), shade);
}"""

/** The fold darkens a page towards the spine, as measured in the reference video. The noise is too weak to see and breaks up bands. */
private const val SHEET_FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D picture;
uniform float fold;
in vec2 spot;
in float light;
in float along;
out vec4 color;
void main() {
  float shade = light * (1.0 - fold * (0.28 * exp(-along * 28.6) + 0.4 * exp(-along * 500.0)));
  float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
  color = vec4(texture(picture, spot).rgb * shade + (shade < 0.999 ? noise / 255.0 : 0.0), 1.0);
}"""

private const val SOLID_VERTEX = """#version 300 es
uniform mat4 camera;
layout(location = 0) in vec3 at;
layout(location = 1) in float light;
out float tone;
void main() {
  gl_Position = camera * vec4(at, 1.0);
  tone = light;
}"""

private const val SOLID_FRAGMENT = """#version 300 es
precision mediump float;
in float tone;
out vec4 color;
void main() {
  color = vec4(vec3(tone), 1.0);
}"""

private const val SHADOW_VERTEX = """#version 300 es
uniform mat4 camera;
uniform vec4 box;
uniform vec2 soft;
out vec2 spot;
void main() {
  vec2 at = vec2(gl_VertexID >> 1, gl_VertexID & 1);
  float wide = soft.x * 3.0;
  spot = vec2(mix(box.x - wide, box.y + wide, at.x), mix(box.z - wide, box.w + wide, at.y));
  gl_Position = camera * vec4(spot, 0.0, 1.0);
}"""

/** A box blurred by a bell curve, in closed form. */
private const val SHADOW_FRAGMENT = """#version 300 es
precision highp float;
uniform vec4 box;
uniform vec2 soft;
in vec2 spot;
out vec4 color;
vec4 bell(vec4 x) {
  vec4 s = sign(x), a = abs(x);
  x = 1.0 + (0.278393 + (0.230389 + 0.078108 * (a * a)) * a) * a;
  x *= x;
  return s - s / (x * x);
}
void main() {
  vec4 far = vec4(spot.x - box.x, spot.x - box.y, spot.y - box.z, spot.y - box.w) / (soft.x * 1.41421356);
  vec4 b = 0.5 + 0.5 * bell(far);
  color = vec4(0.0, 0.0, 0.0, soft.y * (b.x - b.y) * (b.z - b.w));
}"""
