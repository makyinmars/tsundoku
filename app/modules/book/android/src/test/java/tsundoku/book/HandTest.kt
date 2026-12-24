package tsundoku.book

import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_POINTER_DOWN
import android.view.MotionEvent.ACTION_POINTER_UP
import android.view.MotionEvent.ACTION_UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Fingers on a glass, as Android tells of them. */
private class Glass(slop: Float = 10f) {
  private val hand = Hand(slop)
  val on = LinkedHashMap<Int, Pair<Float, Float>>()
  var now = 1000L

  private fun hear(action: Int, id: Int) = hand.hear(action, id, now, on::getValue)

  fun down(id: Int, x: Float = 0f): List<Part> {
    on[id] = x to 0f
    return hear(if (on.size == 1) ACTION_DOWN else ACTION_POINTER_DOWN, id)
  }

  fun move(id: Int, x: Float): List<Part> {
    on[id] = x to 0f
    return hear(ACTION_MOVE, on.keys.first())
  }

  fun up(id: Int) = hear(if (on.size == 1) ACTION_UP else ACTION_POINTER_UP, id).also { on -= id }

  fun cancel() = hear(ACTION_CANCEL, on.keys.first()).also { on.clear() }
}

private const val THUMB = 0
private const val FINGER = 1

class HandTest {
  @Test fun aRestingThumbTakesNoPart() = with(Glass()) {
    assertEquals(listOf(Part(ACTION_DOWN, listOf(THUMB), 1000)), down(THUMB))
    now = 2000
    assertEquals(listOf(Part(ACTION_CANCEL, listOf(THUMB), 1000), Part(ACTION_DOWN, listOf(FINGER), 2000)), down(FINGER))
    assertEquals(listOf(Part(ACTION_MOVE, listOf(FINGER), 2000)), move(THUMB, 500f))
    assertEquals(listOf(Part(ACTION_UP, listOf(FINGER), 2000)), up(FINGER))
    assertEquals(emptyList<Part>(), move(THUMB, 0f))
    now = 3000
    assertEquals(listOf(Part(ACTION_DOWN, listOf(FINGER), 3000)), down(FINGER))
    assertEquals(emptyList<Part>(), up(THUMB))
    assertEquals(listOf(Part(ACTION_UP, listOf(FINGER), 3000)), up(FINGER))
  }

  @Test fun twoQuickFingersBelongTogether() = with(Glass()) {
    down(THUMB)
    now += Hand.REST
    assertEquals(listOf(Part(ACTION_POINTER_DOWN, listOf(THUMB, FINGER), 1000)), down(FINGER))
    assertEquals(listOf(Part(ACTION_POINTER_UP, listOf(THUMB, FINGER), 1000)), up(THUMB))
    assertEquals(listOf(Part(ACTION_UP, listOf(FINGER), 1000)), up(FINGER))
  }

  /** It may hold a page halfway, however long. */
  @Test fun aFingerThatMovedDoesNotRest() = with(Glass()) {
    down(THUMB)
    move(THUMB, 11f)
    move(THUMB, 0f)
    now += 5000
    assertEquals(listOf(Part(ACTION_POINTER_DOWN, listOf(THUMB, FINGER), 1000)), down(FINGER))
  }

  /** Whatever the fingers do, each gesture begins with one finger and ends, and in between nobody comes or goes unheard. */
  @Test fun everyGestureIsWhole() {
    val r = Random(7)
    repeat(20_000) {
      val glass = Glass()
      var open = emptyList<Int>()
      var began = 0L
      fun check(parts: List<Part>, id: Int?) = parts.forEach { part ->
        if (part.action == ACTION_DOWN) {
          assertTrue(open.isEmpty())
          began = glass.now
          open = listOf(id!!)
        }
        if (part.action == ACTION_POINTER_DOWN) open = open + id!!
        assertEquals(open, part.fingers)
        assertEquals(began, part.began)
        assertTrue(open.isNotEmpty())
        when (part.action) {
          ACTION_UP -> { assertEquals(listOf(id), open); open = emptyList() }
          ACTION_POINTER_UP -> { assertTrue(open.size > 1); open = open - id!! }
          ACTION_CANCEL -> open = emptyList()
        }
      }
      repeat(30) {
        glass.now += r.nextLong(400)
        val id = r.nextInt(4)
        when {
          id !in glass.on -> check(glass.down(id, r.nextFloat() * 100), id)
          r.nextInt(3) > 0 -> check(glass.move(id, r.nextFloat() * 100), null)
          r.nextInt(20) == 0 -> check(glass.cancel(), null)
          else -> check(glass.up(id), id)
        }
        if (glass.on.isEmpty()) assertTrue(open.isEmpty())
      }
    }
  }
}
