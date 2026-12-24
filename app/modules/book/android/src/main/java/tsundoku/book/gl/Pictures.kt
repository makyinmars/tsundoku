package tsundoku.book.gl

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.opengl.EGL14
import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import tsundoku.book.Egl
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Page pictures as textures, made for the size a page has on screen. No frame ever waits for one: two threads decode,
 * a third with a GL context of its own puts them on the GPU, and the drawing thread only picks up finished names.
 */
class Pictures(private val assets: AssetManager, private val arrived: () -> Unit) {
  private val decoders = Executors.newFixedThreadPool(2) { Thread(it, "pages") }
  private val gpu = Handler(HandlerThread("page upload").apply { start() }.looper)
  private val ui = Handler(Looper.getMainLooper())
  private var shared: Egl? = null

  /** The texture of every picture that is wanted, 0 while it is on its way. */
  private val textures = HashMap<String, Int>()
  @Volatile private var wanted = emptySet<String>()
  /** Goes up with every new GL context. The names of an old one mean nothing any more. */
  private var life = 0
  /** Goes up with every new page size. Pictures still on their way are the wrong size then. */
  private var round = 0
  private var width = 0
  private var height = 0
  private var blank = 0
  private var lent = 0
  private var sharpness = 1f

  fun created() {
    life++
    textures.clear()
    lent = 0
    blank = texture(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFF4F2EC.toInt()) })
    if (glGetString(GL_EXTENSIONS)?.contains("texture_filter_anisotropic") == true) {
      val most = FloatArray(1)
      glGetFloatv(GLES11Ext.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, most, 0)
      sharpness = min(4f, most[0])
    }
    val context = EGL14.eglGetCurrentContext()
    gpu.post {
      shared?.release()
      shared = Egl(share = context).also { it.attachNothing() }
    }
  }

  /** Every picture is made for this page size. A new size starts over. */
  fun size(width: Int, height: Int) {
    if (width == this.width && height == this.height) return
    this.width = width
    this.height = height
    round++
    textures.values.forEach(::delete)
    textures.clear()
  }

  /** The pictures needed now, most urgent first. The rest is let go. */
  fun want(names: List<String>) {
    wanted = names.toHashSet()
    textures.entries.removeAll { (name, texture) -> (name !in wanted).also { if (it) delete(texture) } }
    for (name in names) if (name !in textures) {
      textures[name] = 0
      load(name)
    }
  }

  private fun load(name: String) {
    val (w, h) = width to height
    val (born, made) = life to round
    decoders.execute {
      if (name !in wanted) return@execute // the reader has moved on, and [want] has dropped it
      val picture = decode(name, w, h)
      gpu.post {
        val texture = texture(picture)
        picture.recycle()
        // The drawing thread may use the name only once the GPU has really finished the picture.
        val done = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        while (glClientWaitSync(done, GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000) == GL_TIMEOUT_EXPIRED) Log.w("tsundoku", "$name: the GPU takes its time")
        glDeleteSync(done)
        ui.post {
          if (born == life) if (made == round && textures[name] == 0) {
            textures[name] = texture
            arrived()
          } else delete(texture)
        }
      }
    }
  }

  /** The picture's texture, or blank paper until it is there. */
  fun texture(name: String?): Int = textures[name]?.takeIf { it != 0 } ?: blank

  /** The shelf's own picture of the cover. It is there at once, and at the size of the slot it is the better one. */
  fun lend(copy: Bitmap?) {
    delete(lent)
    lent = copy?.let { texture(it) } ?: 0
    copy?.recycle()
  }

  fun cover(name: String, small: Boolean): Int = if (lent != 0 && (small || !ready(listOf(name)))) lent else texture(name)

  fun ready(names: List<String>) = names.all { (textures[it] ?: 0) != 0 }

  private fun decode(name: String, w: Int, h: Int): Bitmap = try {
    ImageDecoder.decodeBitmap(if (name.startsWith("/")) ImageDecoder.createSource(File(name)) else ImageDecoder.createSource(assets, name)) { decoder, _, _ ->
      decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
      decoder.setTargetSize(w, h)
    }
  } catch (e: Exception) {
    Log.w("tsundoku", "$name: $e")
    Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF8A8A8A.toInt()) }
  }

  private fun delete(texture: Int) {
    if (texture != 0) glDeleteTextures(1, intArrayOf(texture), 0)
  }

  private fun texture(picture: Bitmap): Int {
    val name = IntArray(1)
    glGenTextures(1, name, 0)
    glBindTexture(GL_TEXTURE_2D, name[0])
    glTexStorage2D(GL_TEXTURE_2D, 32 - Integer.numberOfLeadingZeros(max(picture.width, picture.height)), GL_RGBA8, picture.width, picture.height)
    GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, picture)
    glGenerateMipmap(GL_TEXTURE_2D)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    if (sharpness > 1f) glTexParameterf(GL_TEXTURE_2D, GLES11Ext.GL_TEXTURE_MAX_ANISOTROPY_EXT, sharpness)
    return name[0]
  }
}
