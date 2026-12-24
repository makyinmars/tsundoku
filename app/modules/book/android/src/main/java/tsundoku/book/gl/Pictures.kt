package tsundoku.book.gl

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import tsundoku.book.Egl
import tsundoku.book.files.PageLoader
import tsundoku.book.files.Pixels
import tsundoku.book.files.Volume
import tsundoku.book.files.Want
import kotlin.math.max
import kotlin.math.min

/**
 * Page pictures as textures, made for the size a page has on screen. No frame ever waits for one: two threads decode,
 * a third with a GL context of its own puts them on the GPU, and the drawing thread only picks up finished names.
 */
class Pictures(private val arrived: () -> Unit) {
  private var loader: PageLoader<Pixels>? = null
  private val gpu = Handler(HandlerThread("page upload").apply { start() }.looper)
  private val ui = Handler(Looper.getMainLooper())
  private var shared: Egl? = null

  /** The pages that have come. Both halves of a wide page are in one picture. */
  private val textures = HashMap<Int, Int>()
  private var wanted = emptySet<Int>()
  /** Goes up with every new GL context. The names of an old one mean nothing any more. */
  private var life = 0
  /** The life that the upload thread's own context belongs to. Only that thread uses it. */
  private var uploading = 0
  /** Goes up with every new book and page size. Pictures still on their way are the wrong ones then. */
  private var round = 0
  private var blank = 0
  /** The shelf's own picture of the cover. It is there at once, and at the size of the slot it is the better one. */
  var lent = 0
    private set
  private var sharpness = 1f

  fun created() {
    val born = ++life
    textures.clear()
    loader?.forget()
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
      uploading = born
    }
  }

  /** Another book, another page size, or no book: everything starts over. */
  fun show(volume: Volume?, width: Int, height: Int) {
    loader?.close()
    textures.values.forEach(::delete)
    textures.clear()
    val made = ++round
    loader = volume?.let { book ->
      PageLoader(2, { book.page(it.page, width, height, it.quick) }, { want, pixels -> gpu.post { upload(want.page, pixels, made) } })
    }
  }

  /** Nothing is drawn any more. The context of the drawing thread may be gone already. */
  fun quit() {
    show(null, 0, 0)
    gpu.post { shared?.release() }
    gpu.looper.quitSafely()
  }

  /** The pages needed now, most urgent first. The rest is let go. */
  fun want(pages: List<Want>) {
    wanted = pages.mapTo(HashSet()) { it.page }
    textures.entries.removeAll { (page, texture) -> (page !in wanted).also { if (it) delete(texture) } }
    loader?.want(pages)
  }

  private fun upload(page: Int, pixels: Pixels, made: Int) {
    val born = uploading
    val texture = texture(pixels)
    // The drawing thread may use the name only once the GPU has really finished the picture.
    val done = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
    while (glClientWaitSync(done, GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000) == GL_TIMEOUT_EXPIRED) Log.w("tsundoku", "page $page: the GPU takes its time")
    glDeleteSync(done)
    ui.post {
      if (born == life) if (made == round && page in wanted) {
        textures.put(page, texture)?.let(::delete) // a sharp picture takes the place of a rough one
        arrived()
      } else delete(texture)
    }
  }

  /** The picture's texture, or blank paper until it is there. */
  fun texture(page: Int): Int = textures[page] ?: blank

  fun lend(copy: Bitmap?) {
    delete(lent)
    lent = copy?.let { texture(it) } ?: 0
    copy?.recycle()
  }

  fun lends(small: Boolean) = lent != 0 && (small || 0 !in textures)

  fun ready(pages: List<Int>) = pages.all { it in textures }

  private fun delete(texture: Int) {
    if (texture != 0) glDeleteTextures(1, intArrayOf(texture), 0)
  }

  private fun texture(picture: Bitmap): Int = make(picture.width, picture.height, GL_RGBA8) { GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, picture) }

  private fun texture(p: Pixels): Int = make(p.width, p.height, if (p.grey) GL_R8 else GL_RGBA8) {
    glPixelStorei(GL_UNPACK_ALIGNMENT, 1) // rows of grey end anywhere
    glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, p.width, p.height, if (p.grey) GL_RED else GL_RGBA, GL_UNSIGNED_BYTE, p.bytes)
    if (p.grey) { // the shader sees the one channel as all three
      glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_SWIZZLE_G, GL_RED)
      glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_SWIZZLE_B, GL_RED)
    }
  }

  private inline fun make(width: Int, height: Int, kind: Int, fill: () -> Unit): Int {
    val name = IntArray(1)
    glGenTextures(1, name, 0)
    glBindTexture(GL_TEXTURE_2D, name[0])
    glTexStorage2D(GL_TEXTURE_2D, 32 - Integer.numberOfLeadingZeros(max(width, height)), kind, width, height)
    fill()
    glGenerateMipmap(GL_TEXTURE_2D)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    if (sharpness > 1f) glTexParameterf(GL_TEXTURE_2D, GLES11Ext.GL_TEXTURE_MAX_ANISOTROPY_EXT, sharpness)
    return name[0]
  }
}
