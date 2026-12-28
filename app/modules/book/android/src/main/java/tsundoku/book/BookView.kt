package tsundoku.book

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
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
import tsundoku.book.motion.Book
import tsundoku.book.motion.News
import tsundoku.book.motion.Slot
import java.io.File
import java.util.concurrent.Executors

/** Lies over the shelf. Every touch goes through to that, except while a book is open. Everything here runs on the UI thread. */
class BookView(context: Context, appContext: AppContext) :
  ExpoView(context, appContext), TextureView.SurfaceTextureListener, ReactPointerEventsView {
  private val onMessage by EventDispatcher<Map<String, Any>>()
  private val texture = Screen(context)
  private val ui = Handler(Looper.getMainLooper())
  /** Some screens slow down at rest, so ask while something moves. */
  private val rate = { (display?.refreshRate ?: 60f).toDouble() }
  private val log = FrameLog(context.getExternalFilesDir(null)?.let { File(it, "frames.csv") }, rate)
  private val reader = Reader(
    Book(resources.displayMetrics.density.toDouble(), ViewConfiguration.get(context).scaledTouchSlop.toDouble()), log, rate, { loop.wake() }, ::heard,
  )
  private val loop: RenderLoop = RenderLoop(texture, reader, log)
  private val desk = Desk()
  private var finger = NONE

  /** The shelf's own picture of the book that is out. It hides as soon as the book itself is on the screen. */
  private var cover: View? = null
  /** Where it was last. */
  private var place = Slot(0.0, 0.0, 1.0, 1.5)

  private val back = object : OnBackPressedCallback(false) {
    override fun handleOnBackPressed() = go(desk.back())
  }

  /** Nobody has touched the book for a long time, so the screen may go dark as it does anywhere else. */
  private val asleep = Runnable { keepScreenOn = false }

  /** When a book last set off for home. */
  private var folded = 0L

  // React Native looks for a touched view by position alone, so this one has to step aside. Not at once: Close lies over the covers, and the
  // second tap of a double one must not open the book under it.
  override val pointerEvents get() =
    if (desk.takesTouches || SystemClock.uptimeMillis() - folded < ViewConfiguration.getDoubleTapTimeout()) PointerEvents.AUTO else PointerEvents.NONE

  init {
    texture.isOpaque = false
    texture.surfaceTextureListener = this
    addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
  }

  /** Page flip motion preference from Blood: "system", "bend", or "instant". Kept during close so a fold honors it. */
  private var flip = "system"

  // ---------- what the desk hears ----------

  fun show(wish: Wish?) {
    if (wish != null) {
      flip = wish.flip
      reader.edgeTaps = wish.taps
      reader.swapTaps = wish.swap
      look()
    }
    go(desk.show(wish))
  }

  /** Whether anybody is to see a motion now. The setting is the one that "Remove animations" changes, which takes the focus from this window. */
  private fun look() {
    val systemCalm = Settings.Global.getFloat(context.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) == 0f
    val calm = when (flip) { "bend" -> false; "instant" -> true; else -> systemCalm }
    reader.calm = calm
    go(desk.still(calm || !loop.runs))
  }

  private fun heard(news: News) = when (news) {
    News.Opened -> {}
    is News.Place -> go(desk.went(news.leaf))
    News.Middle -> go(desk.middle())
    News.Home -> {
      uncover()
      postOnAnimation { go(desk.home()) } // one frame later, so the two covers never leave a gap
    }
  }

  // ---------- what the desk wants ----------

  private fun go(acts: List<Act>) {
    for (act in acts) when (act) {
      is Act.Read -> read(act.book)
      Act.Lift -> {
        cover = find()
        reader.lift(desk.out as Out.Open, slot(), cover?.let(::copy))
      }
      Act.Lie -> reader.lie(desk.out as Out.Open)
      Act.Fold -> {
        val now = find()
        if (now !== cover) uncover() // the shelf has made it anew
        cover = now
        folded = SystemClock.uptimeMillis()
        reader.fold(::slot)
      }
      Act.Away -> {
        uncover()
        reader.away()
      }
      is Act.Say -> onMessage(mapOf("data" to act.word.text))
    }
    if (acts.isNotEmpty()) loop.wake()
    back.isEnabled = desk.takesBack
    bare = desk.hidesBars
    awake()
  }

  /** Reads the book's list of pages off the UI thread. The cover stays where it is until then. */
  private fun read(book: String) = disk.execute {
    val pages = Library.of(context).open(book)
    ui.post {
      val acts = desk.read(book, pages.wide)
      if (acts.isEmpty()) return@post pages.close()
      reader.take(pages)
      go(acts)
    }
  }

  private fun find(): View? = ReactFindViewUtil.findView(rootView, "cover-${desk.out!!.book}")?.takeIf { it.width > 0 }

  /** Where the cover is now, or was before it scrolled out of reach. The middle has to do if the shelf doesn't have it. */
  private fun slot(): Slot {
    val cover = cover ?: return Slot(width * 0.45, height * 0.4, width * 0.1, width * 0.15)
    if (cover.isAttachedToWindow) {
      val (mine, its) = IntArray(2).also(::getLocationInWindow) to IntArray(2).also(cover::getLocationInWindow)
      place = Slot((its[0] - mine[0]).toDouble(), (its[1] - mine[1]).toDouble(), cover.width.toDouble(), cover.height.toDouble())
    }
    return place
  }

  /** The cover exactly as the shelf shows it, so that nobody can see one take the other's place. */
  private fun copy(view: View): Bitmap? = try {
    Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
  } catch (e: RuntimeException) {
    Log.w("tsundoku", "The cover could not be copied: $e")
    null
  }

  private fun uncover() {
    cover?.alpha = 1f
    cover = null
  }

  /** The picture that just reached the screen has the book in it, so the cover may go. */
  override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
    if (reader.seen) cover?.alpha = 0f
  }

  fun quit() {
    texture.surfaceTextureListener = null // nobody would release what this view makes for a window that still changes
    desk.show(null) // a list of pages that is still on its way finds nobody waiting. The rest of what this asks for follows here
    ui.removeCallbacks(asleep)
    reader.quit()
    loop.stop()
  }

  // ---------- the window ----------

  /** Whose window this view is in. If the app starts anew, the next one is the current one before this view has left. */
  private var activity: ComponentActivity? = null

  /** Android's bars are away, and the whole screen belongs to the book. */
  private var bare = false
    set(value) {
      if (field == value) return
      field = value
      edges()
    }

  /**
   * While reading, a swipe from the side turns a page. Both halves are needed: with the bars hidden this way Android
   * stops listening for the back swipe, and the excluded area keeps a side swipe from calling the bars back.
   */
  private fun edges() {
    ViewCompat.setSystemGestureExclusionRects(this, if (bare) listOf(Rect(0, 0, width, height)) else emptyList())
    val window = activity?.window ?: return
    val bars = WindowCompat.getInsetsController(window, window.decorView)
    if (bare) {
      bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      bars.hide(WindowInsetsCompat.Type.systemBars())
    } else {
      bars.show(WindowInsetsCompat.Type.systemBars())
    }
  }

  /** Android lays the window out anew whenever this changes, which takes longer than a frame. So it changes before a book moves, or after. */
  private fun awake() {
    ui.removeCallbacks(asleep)
    keepScreenOn = desk.out != null
    if (keepScreenOn) ui.postDelayed(asleep, LONG)
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    super.onLayout(changed, l, t, r, b)
    if (changed && bare) edges()
  }

  override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
    super.onWindowFocusChanged(hasWindowFocus)
    if (!hasWindowFocus) return
    look()
    if (bare) edges() // the bars can come back while another window is in front
  }

  /**
   * Android calls this to draw the window from scratch, not for each new picture of the book. After Home and straight back, or once somebody
   * switches "High contrast text", it has dropped them all. A book that lies still makes no new one, and the shelf was seen in its place.
   */
  override fun dispatchDraw(canvas: Canvas) {
    texture.take()
    super.dispatchDraw(canvas)
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    activity = appContext.currentActivity as? ComponentActivity
    activity?.onBackPressedDispatcher?.addCallback(back)
  }

  override fun onDetachedFromWindow() {
    back.remove()
    bare = false
    super.onDetachedFromWindow()
  }

  override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
    loop.start(texture, width, height)
    look()
  }

  override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = loop.start(texture, width, height)

  override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
    loop.stop()
    look()
    return true
  }

  // ---------- touches ----------

  override fun onInterceptTouchEvent(event: MotionEvent) = true

  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(event: MotionEvent): Boolean {
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        if (!desk.takesTouches) return false.also { reader.tapped = event.eventTime }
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
    awake()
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
    val lost = event.flags and MotionEvent.FLAG_CANCELED != 0 || event.actionMasked == MotionEvent.ACTION_CANCEL
    val time = event.eventTime / 1000.0
    touch { if (lost) cancel(time) else up(time) }
  }

  private fun touch(change: Book.() -> Unit) {
    reader.touch(change)
    loop.wake()
  }

  private companion object {
    const val NONE = -1
    /** Longer than anybody looks at two pages, in milliseconds. */
    const val LONG = 10 * 60_000L
    val disk = Executors.newSingleThreadExecutor()
  }
}
