package tsundoku.book

import android.view.MotionEvent
import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_POINTER_DOWN
import android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT
import android.view.MotionEvent.ACTION_POINTER_UP
import android.view.MotionEvent.ACTION_UP
import android.view.Window
import kotlin.math.hypot

/** What an event is to the [fingers] that take part in a gesture, which [began] when the first of them landed. */
data class Part(val action: Int, val fingers: List<Int>, val began: Long)

/**
 * A thumb that only holds the tablet must not hold up the other hand. React Native gives all fingers of a gesture to the view under the
 * first one, so with a thumb on the glass no button would answer. Here a finger that lands while all others rest ends their gesture and
 * begins one of its own. They take no part in that, or in any other, until they lift.
 */
class Hand(private val slop: Float) {
  private class Finger(val id: Int, val x: Float, val y: Float, val since: Long) {
    var rests = true
  }

  /** The fingers that take part, and when their gesture began. */
  private val hand = ArrayList<Finger>()
  private var began = 0L

  /** What an [action] of the finger [id] comes to. Where a finger is now is for [at] to say. */
  fun hear(action: Int, id: Int, time: Long, at: (Int) -> Pair<Float, Float>): List<Part> = when (action) {
    ACTION_DOWN, ACTION_POINTER_DOWN -> {
      val left = if (action == ACTION_DOWN || hand.all { it.rests && time - it.since > REST }) part(ACTION_CANCEL) else emptyList()
      if (left.isNotEmpty()) hand.clear()
      if (hand.isEmpty()) began = time
      val (x, y) = at(id)
      hand += Finger(id, x, y, time)
      left + part(if (hand.size == 1) ACTION_DOWN else ACTION_POINTER_DOWN)
    }
    ACTION_POINTER_UP, ACTION_UP -> if (hand.none { it.id == id }) emptyList() else {
      part(if (hand.size == 1) ACTION_UP else ACTION_POINTER_UP).also { hand.removeAll { it.id == id } }
    }
    ACTION_CANCEL -> part(action).also { hand.clear() }
    else -> {
      for (f in hand) at(f.id).let { (x, y) -> if (hypot(x - f.x, y - f.y) > slop) f.rests = false }
      part(action)
    }
  }

  private fun part(action: Int) = if (hand.isEmpty()) emptyList() else listOf(Part(action, hand.map { it.id }, began))

  companion object {
    /** A finger that has lain still for longer than this only rests, in milliseconds. A second flick comes sooner. */
    const val REST = 300L
  }
}

/** Lets the [window] hear only of the fingers that take part. */
class Hands(private val window: Window.Callback, slop: Int) : Window.Callback by window {
  private val hand = Hand(slop.toFloat())

  override fun dispatchTouchEvent(event: MotionEvent): Boolean {
    val parts = hand.hear(event.actionMasked, event.getPointerId(event.actionIndex), event.eventTime) { id ->
      event.findPointerIndex(id).let { event.getX(it) to event.getY(it) }
    }
    return parts.fold(true) { _, part -> pass(event, part) }
  }

  private fun pass(event: MotionEvent, part: Part): Boolean {
    val at = (0 until event.pointerCount).filter { event.getPointerId(it) in part.fingers }
    if (at.size == event.pointerCount && part.action == event.actionMasked && part.began == event.downTime) return window.dispatchTouchEvent(event)

    val which = if (part.action == ACTION_POINTER_DOWN || part.action == ACTION_POINTER_UP) at.indexOf(event.actionIndex) shl ACTION_POINTER_INDEX_SHIFT else 0
    val who = Array(at.size) { MotionEvent.PointerProperties().also { p -> event.getPointerProperties(at[it], p) } }
    val last = event.historySize
    fun time(h: Int) = if (h < last) event.getHistoricalEventTime(h) else event.eventTime
    fun where(h: Int) = Array(at.size) {
      MotionEvent.PointerCoords().also { p -> if (h < last) event.getHistoricalPointerCoords(at[it], h, p) else event.getPointerCoords(at[it], p) }
    }
    val own = MotionEvent.obtain(
      part.began, time(0), part.action or which, at.size, who, where(0), event.metaState, event.buttonState,
      event.xPrecision, event.yPrecision, event.deviceId, event.edgeFlags, event.source, event.flags,
    )
    for (h in 1..last) own.addBatch(time(h), where(h), event.metaState)
    return window.dispatchTouchEvent(own).also { own.recycle() }
  }
}
