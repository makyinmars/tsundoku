package tsundoku.book

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import expo.modules.kotlin.AppContext
import expo.modules.kotlin.viewevent.EventDispatcher
import expo.modules.kotlin.views.ExpoView

/** Gate 2: a triangle that turns when Blood says so and tells Blood when it is touched. */
class BookView(context: Context, appContext: AppContext) : ExpoView(context, appContext), TextureView.SurfaceTextureListener {
  private val onMessage by EventDispatcher<Map<String, Any>>()
  private val triangle = Triangle()
  private val loop = RenderLoop(triangle)
  private var touches = 0

  init {
    val texture = TextureView(context)
    texture.isOpaque = false
    texture.surfaceTextureListener = this
    addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
  }

  fun show(value: BookValue) = loop.post { triangle.turnTo(value.turn) }

  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (event.actionMasked == MotionEvent.ACTION_DOWN && triangle.contains(event.x, event.y, width, height)) {
      touches++
      onMessage(mapOf("data" to """{"touches":$touches}"""))
    }
    return true
  }

  override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = loop.start(Surface(texture), width, height)

  override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = loop.resize(width, height)

  override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
    loop.stop { texture.release() }
    return false
  }

  override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
