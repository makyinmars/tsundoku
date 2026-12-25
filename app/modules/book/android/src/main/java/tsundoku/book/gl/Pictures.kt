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
  /** The upload thread's own context. Only that thread uses it. */
  private var shared: Egl? = null

  /** The pages that have come. Both halves of a wide page are in one picture. */
  private val textures = HashMap<Int, Int>()
  /** Goes up with every new book, page size and GL context. Pictures still on their way are the wrong ones then. */
  private var round = 0
  private var blank = 0
  /** The shelf's own picture of the cover. It is there at once, and at the size of the slot it is the better one. */
  var lent = 0
    private set
  private var sharpness = 1f

  /** The names of a context that has gone, or is about to go, mean nothing any more. In another context they are other pictures. */
  fun forget() {
    textures.clear()
    lent = 0
    show(null)
  }

  fun created() {
    forget()
    blank = texture(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFF4F2EC.toInt()) })
    if (glGetString(GL_EXTENSIONS)?.contains("texture_filter_anisotropic") == true) {
      val most = FloatArray(1)
      glGetFloatv(GLES11Ext.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, most, 0)
      sharpness = min(4f, most[0])
    }
    val own = Egl(share = EGL14.eglGetCurrentContext()) // made here: by the time that thread gets to it, this context may be gone
    gpu.post {
      shared?.release()
      shared = own.also { it.attachNothing() }
    }
  }

  /** Another book, another page size, or no book: everything starts over. [load] makes the picture of a page, on threads of its own. */
  fun show(load: ((Int) -> Pixels)?) {
    loader?.close()
    textures.values.forEach(::delete)
    textures.clear()
    val made = ++round
    loader = load?.let { PageLoader(2, it) { page, pixels -> gpu.post { upload(page, pixels, made) } } }
  }

  /** Ends the upload thread. Pictures still on their way go with its context. */
  fun quit() {
    gpu.post { shared?.release() }
    gpu.looper.quitSafely()
  }

  /** The pages needed now, most urgent first. The rest is let go. */
  fun want(pages: List<Int>) {
    textures.entries.removeAll { (page, texture) -> (page !in pages).also { if (it) delete(texture) } }
    loader?.want(pages)
  }

  private fun upload(page: Int, pixels: Pixels, made: Int) {
    val home = shared
    val texture = texture(pixels)
    // The drawing thread may use the name only once the GPU has really finished the picture.
    val done = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
    while (glClientWaitSync(done, GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000) == GL_TIMEOUT_EXPIRED) Log.w("tsundoku", "page $page: the GPU takes its time")
    glDeleteSync(done)
    ui.post {
      if (made == round) { // one that nobody wants any more goes again before the next frame
        textures.put(page, texture)?.let(::delete)
        arrived()
      } else gpu.post { if (home === shared) delete(texture) } // this thread's context may be a newer one by now, which counts from 1 again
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
