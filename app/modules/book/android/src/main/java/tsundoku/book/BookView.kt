package tsundoku.book

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.Build
import android.util.Log
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.facebook.react.uimanager.PointerEvents
import com.facebook.react.uimanager.ReactPointerEventsView
import com.facebook.react.uimanager.events.NativeGestureUtil
import com.facebook.react.uimanager.util.ReactFindViewUtil
import expo.modules.kotlin.AppContext
import expo.modules.kotlin.viewevent.EventDispatcher
import expo.modules.kotlin.views.ExpoView
import tsundoku.book.files.Library
import tsundoku.book.files.Volume
import tsundoku.book.motion.Book
import tsundoku.book.motion.Slot
import java.io.File
import java.util.concurrent.Executors

/** Lies over the shelf. Lets touches through until a book is out, then owns them all. */
class BookView(context: Context, appContext: AppContext) :
  ExpoView(context, appContext), TextureView.SurfaceTextureListener, ReactPointerEventsView {
  private val onMessage by EventDispatcher<Map<String, Any>>()
  private val texture = TextureView(context)
  private val files = context.getExternalFilesDir(null)
  /** Some screens slow down at rest, so ask while something moves. */
  private val rate = { (display?.refreshRate ?: 60f).toDouble() }
  private val log = FrameLog(files?.let { File(it, "frames.csv") }, rate)
  private val dp = resources.displayMetrics.density.toDouble()
  private val slop = ViewConfiguration.get(context).scaledTouchSlop.toDouble()
  private val reader = Reader(dp, slop, log, rate, { loop.post {} }, ::say, ::home)
  private val loop: RenderLoop = RenderLoop(texture, reader, log)
  private var asked = BookValue()
  private var finger = NONE

  /** The shelf's own picture of the open book. It is hidden while the copy of it is out. */
  private var cover: View? = null

  /** A book is out of its slot, from the tap on its cover until it is back. */
  private var out = false

  /** A book is open with no menus over it, so the whole screen belongs to it. */
  private val reading get() = asked.book != "" && !asked.menus

  // React Native looks for a touched view by position alone, so a view with no book has to step aside.
  override val pointerEvents get() = if (out) PointerEvents.AUTO else PointerEvents.NONE

  init {
    texture.isOpaque = false
    texture.surfaceTextureListener = this
    addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
  }

  fun show(value: BookValue) {
    val before = asked
    val was = reading
    asked = value
    if (reading != was) edges()
    loop.post { reader.tune(value) }
    if (value.book != before.book) if (value.book != "") fetch(value) else loop.post { reader.close() }
  }

  /** Reads the book's list of pages off the UI thread. The cover stays where it is until then. */
  private fun fetch(value: BookValue) {
    out = true
    disk.execute {
      val volume = try {
        Library.of(context).open(value.book)
      } catch (e: Exception) { // its files are gone or damaged
        Log.w("tsundoku", "The book can't be opened", e)
        null
      }
      post {
        // Back can come before the book does.
        if (volume != null && asked.book == value.book) return@post open(volume, value)
        volume?.close()
        out = false
        say(if (volume == null) """{"Failed":{"why":"This book's file is missing or damaged. Add it again."}}""" else closed(value.page))
      }
    }
  }

  private fun open(volume: Volume, value: BookValue) {
    val found = ReactFindViewUtil.findView(rootView, "cover-${value.book}")
    cover = found
    val slot = if (found == null) Slot(width * 0.45, height * 0.4, width * 0.1, width * 0.15) else {
      val (mine, its) = IntArray(2).also(::getLocationInWindow) to IntArray(2).also(found::getLocationInWindow)
      Slot((its[0] - mine[0]).toDouble(), (its[1] - mine[1]).toDouble(), found.width.toDouble(), found.height.toDouble())
    }
    val copy = found?.let(::copy)
    loop.post { reader.open(volume, value.page, slot, copy) }
  }

  /** The cover exactly as the shelf shows it, so that nobody can see one take the other's place. */
  private fun copy(view: View): Bitmap? = try {
    Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
  } catch (e: RuntimeException) {
    Log.w("tsundoku", "The cover could not be copied: $e")
    null
  }

  /** The picture that just reached the screen has the copy in it, so the cover may go. */
  override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
    if (reader.copied && out) cover?.alpha = 0f
  }

  /** The copy lies on its slot. The cover comes back first, and one frame later the copy goes. */
  private fun home() {
    out = false
    cover?.alpha = 1f
    cover = null
    postOnAnimation {
      loop.post { reader.putAway() }
      say(closed(reader.page))
    }
  }

  private fun closed(page: Int) = """{"Closed":{"page":$page}}"""

  private fun say(what: String) = onMessage(mapOf("data" to what))

  fun quit() {
    reader.quit()
    loop.stop()
  }

  /**
   * While reading, a swipe from the side turns a page. Both halves are needed: with the bars hidden this way Android
   * stops listening for the back swipe, and the excluded area keeps a side swipe from calling the bars back.
   */
  private fun edges() {
    ViewCompat.setSystemGestureExclusionRects(this, if (reading) listOf(Rect(0, 0, width, height)) else emptyList())
    val window = appContext.currentActivity?.window ?: return
    val bars = WindowCompat.getInsetsController(window, window.decorView)
    if (reading) {
      bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      bars.hide(WindowInsetsCompat.Type.systemBars())
    } else {
      bars.show(WindowInsetsCompat.Type.systemBars())
    }
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    super.onLayout(changed, l, t, r, b)
    if (changed && reading) edges()
  }

  override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
    super.onWindowFocusChanged(hasWindowFocus)
    if (hasWindowFocus && reading) edges() // the bars can come back while another window is in front
  }

  override fun onDetachedFromWindow() {
    asked = BookValue()
    edges()
    super.onDetachedFromWindow()
  }

  override fun onInterceptTouchEvent(event: MotionEvent) = true

  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(event: MotionEvent): Boolean {
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        if (!out) return false.also { reader.tapped = event.eventTime }
        NativeGestureUtil.notifyNativeGestureStarted(this, event)
        requestUnbufferedDispatch(event) // every sample as it comes; Android forgets this when the finger lifts
        grab(event, 0)
      }
      MotionEvent.ACTION_POINTER_DOWN -> grab(event, event.actionIndex) // quick flicks with two thumbs both count
      MotionEvent.ACTION_MOVE -> move(event)
      MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == finger) release(event)
      MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
        release(event)
        NativeGestureUtil.notifyNativeGestureEnded(this, event)
      }
    }
    return true
  }

  private fun grab(event: MotionEvent, i: Int) {
    finger = event.getPointerId(i)
    val (x, y) = event.getX(i).toDouble() to event.getY(i).toDouble()
    val time = event.eventTime / 1000.0
    touch { down(x, y, time) }
  }

  private fun move(event: MotionEvent) {
    val i = event.findPointerIndex(finger)
    if (i < 0) return
    for (h in 0..event.historySize) {
      val now = h == event.historySize
      val x = (if (now) event.getX(i) else event.getHistoricalX(i, h)).toDouble()
      val y = (if (now) event.getY(i) else event.getHistoricalY(i, h)).toDouble()
      val time = (if (now) event.eventTime else event.getHistoricalEventTime(h)) / 1000.0
      touch { move(x, y, time) }
    }
  }

  /** Android marks a touch it took back, such as a palm, with a flag or a cancel. */
  private fun release(event: MotionEvent) {
    if (finger == NONE) return
    finger = NONE
    val palm = Build.VERSION.SDK_INT >= 33 && event.flags and MotionEvent.FLAG_CANCELED != 0
    val lost = palm || event.actionMasked == MotionEvent.ACTION_CANCEL
    val time = event.eventTime / 1000.0
    touch { if (lost) cancel(time) else up(time) }
  }

  private fun touch(change: Book.() -> Unit) = loop.post { reader.touch(change) }

  override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = loop.start(texture, width, height)

  override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = loop.start(texture, width, height)

  override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
    loop.stop()
    return true
  }

  private companion object {
    const val NONE = -1
    val disk = Executors.newSingleThreadExecutor()
  }
}
