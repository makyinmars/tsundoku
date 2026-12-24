package tsundoku.book.gl

import android.opengl.GLES30.*

/**
 * Smooth edges for a window that has none of its own. The frame is drawn aside with four samples a pixel and copied over.
 * Most tablets give the window its samples for nearly nothing, and then this does nothing. The emulator does not.
 */
class Smooth {
  private val frame = IntArray(1)
  private val layers = IntArray(2)
  private var width = 0
  private var height = 0

  /** Call it once per window size, with the window's own frame bound. */
  fun resized(width: Int, height: Int) {
    glDeleteFramebuffers(1, frame, 0)
    glDeleteRenderbuffers(2, layers, 0)
    frame[0] = 0
    val own = IntArray(1)
    glGetIntegerv(GL_SAMPLES, own, 0)
    if (own[0] > 0) return
    this.width = width
    this.height = height
    glGenRenderbuffers(2, layers, 0)
    glGenFramebuffers(1, frame, 0)
    glBindFramebuffer(GL_FRAMEBUFFER, frame[0])
    layer(layers[0], GL_RGBA8, GL_COLOR_ATTACHMENT0)
    layer(layers[1], GL_DEPTH_COMPONENT24, GL_DEPTH_ATTACHMENT)
    val works = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE && glGetError() == GL_NO_ERROR
    glBindFramebuffer(GL_FRAMEBUFFER, 0)
    if (!works) {
      glDeleteFramebuffers(1, frame, 0)
      frame[0] = 0
    }
  }

  private fun layer(id: Int, format: Int, place: Int) {
    glBindRenderbuffer(GL_RENDERBUFFER, id)
    glRenderbufferStorageMultisample(GL_RENDERBUFFER, SAMPLES, format, width, height)
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, place, GL_RENDERBUFFER, id)
  }

  fun draw(what: () -> Unit) {
    if (frame[0] == 0) return what()
    glBindFramebuffer(GL_FRAMEBUFFER, frame[0])
    what()
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0)
    glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL_COLOR_BUFFER_BIT, GL_NEAREST)
    glInvalidateFramebuffer(GL_READ_FRAMEBUFFER, 2, intArrayOf(GL_COLOR_ATTACHMENT0, GL_DEPTH_ATTACHMENT), 0)
    glBindFramebuffer(GL_FRAMEBUFFER, 0)
  }

  private companion object {
    const val SAMPLES = 4
  }
}
