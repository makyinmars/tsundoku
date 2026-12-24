package tsundoku.book

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.opengl.GLES30.*
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

private const val VERTEX = """#version 300 es
uniform float turn;
uniform vec2 shape;
in vec4 corner;
out vec2 at;
void main() {
  float c = cos(turn), s = sin(turn);
  gl_Position = vec4(mat2(c, s, -s, c) * corner.xy * shape, 0.0, 1.0);
  at = corner.zw;
}"""

private const val FRAGMENT = """#version 300 es
precision mediump float;
uniform sampler2D picture;
in vec2 at;
out vec4 color;
void main() { color = texture(picture, at); }"""

private const val REACH = 0.8f

/** Gate 2 only: one textured triangle, turning towards the angle it was given. */
class Triangle : Scene {
  private var program = 0
  private var width = 1
  private var height = 1
  private var goal = 0f
  private var turn = 0f
  private var before = 0L

  fun turnTo(degrees: Float) {
    goal = degrees * PI.toFloat() / 180f
  }

  /** Whether a touch in the view's pixels falls inside the circle the triangle turns in. */
  fun contains(x: Float, y: Float, width: Int, height: Int) =
    hypot(x - width / 2f, y - height / 2f) < min(width, height) / 2f * REACH * 0.6f

  override fun created() {
    program = glCreateProgram()
    for ((kind, source) in listOf(GL_VERTEX_SHADER to VERTEX, GL_FRAGMENT_SHADER to FRAGMENT)) {
      val shader = glCreateShader(kind)
      glShaderSource(shader, source)
      glCompileShader(shader)
      check(glGetShaderInfoLog(shader).isBlank()) { glGetShaderInfoLog(shader) }
      glAttachShader(program, shader)
    }
    glLinkProgram(program)
    glUseProgram(program)

    val third = 2 * PI / 3
    val corners = (0..2).flatMap { i ->
      val x = sin(i * third).toFloat() * REACH
      val y = cos(i * third).toFloat() * REACH
      listOf(x, y, x / 2 + 0.5f, 0.5f - y / 2)
    }.toFloatArray()
    val bytes = ByteBuffer.allocateDirect(corners.size * 4).order(ByteOrder.nativeOrder())
    bytes.asFloatBuffer().put(corners)
    val buffer = IntArray(1).also { glGenBuffers(1, it, 0) }
    glBindBuffer(GL_ARRAY_BUFFER, buffer[0])
    glBufferData(GL_ARRAY_BUFFER, bytes.capacity(), bytes, GL_STATIC_DRAW)
    val corner = glGetAttribLocation(program, "corner")
    glEnableVertexAttribArray(corner)
    glVertexAttribPointer(corner, 4, GL_FLOAT, false, 0, 0)

    val name = IntArray(1).also { glGenTextures(1, it, 0) }
    glBindTexture(GL_TEXTURE_2D, name[0])
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
    GLUtils.texImage2D(GL_TEXTURE_2D, 0, picture(), 0)
    glGenerateMipmap(GL_TEXTURE_2D)
  }

  private fun picture(): Bitmap {
    val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    for (row in 0..7) for (column in 0..7) {
      paint.color = if ((row + column) % 2 == 0) Color.WHITE else Color.rgb(0xC4, 0x12, 0x2F)
      canvas.drawRect(column * 64f, row * 64f, column * 64f + 64, row * 64f + 64, paint)
    }
    paint.color = Color.BLACK
    paint.textSize = 120f
    paint.textAlign = Paint.Align.CENTER
    paint.isFakeBoldText = true
    canvas.drawText("UP", 256f, 250f, paint)
    return bitmap
  }

  override fun resized(width: Int, height: Int) {
    this.width = width
    this.height = height
    glViewport(0, 0, width, height)
  }

  override fun draw(nanos: Long): Boolean {
    val seconds = if (before == 0L) 0f else min((nanos - before) / 1e9f, 0.05f)
    val left = goal - turn
    val moving = abs(left) > 0.001f
    turn = if (moving) turn + left * min(1f, seconds * 10f) else goal
    before = if (moving) nanos else 0L
    glClearColor(0f, 0f, 0f, 0f)
    glClear(GL_COLOR_BUFFER_BIT)
    val side = min(width, height).toFloat()
    glUniform1f(glGetUniformLocation(program, "turn"), -turn)
    glUniform2f(glGetUniformLocation(program, "shape"), side / width, side / height)
    glDrawArrays(GL_TRIANGLES, 0, 3)
    return moving
  }
}
