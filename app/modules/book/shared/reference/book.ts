/**
 * Several leaves at once: which one the finger gets, who gives way, who may land. Pure, no clock, no drawing.
 * Same units and leaf space as leaf.ts: the start side is +x, the end side is -x.
 *
 * `air` holds the leaves that are not flat, nearest the end side first. Two rules keep the stack physical:
 *   order    leaves never pass each other: the one last touched wins, the others are swung out of its way
 *   targets  read from the end side they are always PI, PI, ... 0, 0: a leaf cannot come down through another
 */
import * as L from './leaf.ts'
const { PI, abs, max, min, sin } = Math

export type Leaf = { pose: L.Pose; way: L.Way; speed: number; flight: L.Flight; at: number }
export type Book = {
  start: number //            leaves lying on the start side
  end: number //              leaves lying on the end side
  air: Leaf[]
  held: { i: number; grip: L.Grip; x: number; y: number } | null
  lead: number
  eye: L.Eye
  drift: { x: L.Ease; y: L.Ease } // how far the eye still is from where it belongs
}
const STILL = { at: 0, speed: 0 }
export const book = (start: number, end: number, t: L.Tuning): Book =>
  ({ start, end, air: [], held: null, lead: 0, eye: { x: 0, y: 0, h: t.eye }, drift: { x: STILL, y: STILL } })

const fresh = (way: L.Way): Leaf => { const pose = L.flat(way); return { pose, way, speed: 0, flight: L.launch(pose.root, 0, pose.root as 0, 1), at: 0 } }
const send = (l: Leaf, to: 0 | typeof PI, whole: number): Leaf => ({ ...l, flight: L.launch(l.pose.root, l.speed, to, whole), at: 0 })

const rowOf = (paper: number, height: number) => L.clamp(0.5 - paper / height, 0, 1)
/** Where the finger at (x, y) meets a leaf: distance from the spine, row, and height. The row depends on the height and back, so three rounds. */
function meet(l: Leaf, x: number, y: number, height: number, eye: L.Eye): { s: number; row: number; paper: number; z: number } | null {
  let paper = y
  let hit = null
  for (let i = 0; i < 3; i++) {
    const row = rowOf(paper, height)
    const a = L.cut(l.pose, row)
    const s = L.under(a, x, eye)
    if (s === null) return null
    const { z } = L.point(a, s)
    paper = L.unseen(y, z, eye.y, eye.h)
    hit = { s, row, paper, z }
  }
  return hit
}
/** The leaf in the air that the finger lands on, the topmost if there are several. y = 0 is the page's middle, y up. */
export function touched(b: Book, x: number, y: number, height: number): number | null {
  let best: number | null = null
  let top = -1
  b.air.forEach((l, i) => {
    const hit = meet(l, x, y, height, b.eye)
    if (hit && hit.s > 0.02 && abs(hit.paper) <= height / 2 && hit.z > top) { top = hit.z; best = i }
  })
  return best
}
/** The leaf a swipe or a tap means. way 1 is a forward turn. A leaf on its way back is turned round before a new one starts. */
export function meant(b: Book, way: L.Way): { book: Book; i: number } | null {
  if (way > 0) {
    const i = b.air.findIndex(l => l.flight.to === 0)
    if (i >= 0) return { book: b, i }
    return b.start > 0 ? { book: { ...b, start: b.start - 1, air: [...b.air, fresh(1)] }, i: b.air.length } : null
  }
  const i = b.air.findLastIndex(l => l.flight.to === PI)
  if (i >= 0) return { book: b, i }
  return b.end > 0 ? { book: { ...b, end: b.end - 1, lead: b.lead + 1, air: [fresh(-1), ...b.air] }, i: 0 } : null
}

/** Take hold of leaf i with the finger at (x, y) on screen. `height` is the page's height. */
export function hold(b: Book, i: number, x: number, y: number, height: number, t: L.Tuning): Book {
  const l = b.air[i]
  const hit = meet(l, x, y, height, b.eye) ?? { s: 1, row: rowOf(y, height), paper: y }
  // with everything flat nobody can see the eye move, so it goes straight to its place
  const alone = b.air.length === 1 && l.speed === 0 && sin(l.pose.root) < 1e-6
  const eye = alone ? L.gaze(max(t.hold, hit.s) * l.way, hit.paper, t) : b.eye
  const grip = L.grab(l.pose, l.speed, x, hit.row, eye, l.way, t)
  const goal = L.gaze(L.handleX(grip, x), hit.paper, t)
  return {
    ...b, eye, lead: i, held: { i, grip, x, y: hit.paper },
    drift: { x: { at: eye.x - goal.x, speed: b.drift.x.speed }, y: { at: eye.y - goal.y, speed: b.drift.y.speed } },
  }
}

/** Let go at `x`, which may be further than the last frame had it. `vx` is the finger's speed on screen in widths per second. */
export function letGo(b: Book, x: number, vx: number, t: L.Tuning): Book {
  if (!b.held) return b
  const { i, grip, x: drawn } = b.held
  const l = b.air[i]
  return freed(b, L.release(l.pose, grip, drawn, x, vx, b.eye, l.way, t), vx, t)
}
/** The finger lifted without having moved, or the system took the touch away: the leaf carries on to where it was going. */
export function drop(b: Book, t: L.Tuning): Book {
  if (!b.held) return b
  const l = b.air[b.held.i]
  return freed(b, L.launch(l.pose.root, 0, l.flight.to, t.settle), 0, t)
}
function freed(b: Book, flight: L.Flight, vx: number, t: L.Tuning): Book {
  const { i, grip, x, y } = b.held!
  const goal = L.gaze(L.handleX(grip, x), y, t)
  const air = b.air.map((m, j) => (j === i ? { ...m, flight, at: 0, speed: flight.speed } : m))
  const drift = { x: { at: goal.x + b.drift.x.at, speed: L.gaze(vx, 0, t).x + b.drift.x.speed }, y: { at: goal.y + b.drift.y.at, speed: b.drift.y.speed } }
  return aim({ ...b, held: null, air, drift }, i, t.settle)
}
/** A tap, or one page of a riffle. */
export function turn(b: Book, way: L.Way, whole: number, t: L.Tuning): Book {
  const m = meant(b, way)
  if (!m) return b
  const air = m.book.air.map((l, j) => (j === m.i ? send(l, way > 0 ? PI : 0, whole) : l))
  return aim({ ...m.book, air, lead: m.i }, m.i, whole)
}
/** Leaf i has a new target: whoever is in its way must share it. */
function aim(b: Book, i: number, whole: number): Book {
  const to = b.air[i].flight.to
  return { ...b, air: b.air.map((l, j) => ((to === PI ? j < i : j > i) && l.flight.to !== to && b.held?.i !== j ? send(l, to, whole) : l)) }
}

/** Advance everything by dt. While held, `x` is where the finger is now. */
export function step(b: Book, x: number, dt: number, t: L.Tuning): Book {
  let held = b.held && { ...b.held, x }
  const goal = held ? L.gaze(L.handleX(held.grip, x), held.y, t) : { x: 0, y: 0 }
  const drift = b.air.length ? { x: L.ease(b.drift.x, 0, t.look, dt), y: L.ease(b.drift.y, 0, t.look, dt) } : { x: STILL, y: STILL }
  const eye = { x: goal.x + drift.x.at, y: goal.y + drift.y.at, h: t.eye }
  const moved = b.air.map((l, i) => {
    if (!held || held.i !== i) return L.fly(l.pose, l.flight, l.at, dt, l.way, t)
    const next = L.hold(l.pose, held.grip, x, eye, dt, l.way, t)
    held = { ...held, grip: next.grip }
    return next.pose
  })
  const poses = L.apart(moved, b.lead)
  let air = b.air.map((l, i): Leaf => {
    const pose = poses[i]
    const pushed = abs(pose.root - moved[i].root) + abs(pose.top - moved[i].top) + abs(pose.bottom - moved[i].bottom) > 1e-9
    const speed = L.clamp((pose.root - l.pose.root) / dt, -t.top, t.top)
    if (held && held.i === i) return { ...l, pose, speed }
    // a leaf that was pushed carries on from where it was pushed to, at the speed it was given
    if (pushed) return { ...l, pose, speed, at: 0, flight: L.launch(pose.root, speed, l.flight.to, t.settle) }
    return { ...l, pose, speed: L.flown(l.flight, l.at + dt).speed, at: l.at + dt }
  })
  // only the outermost leaf may land, or one still in the air would be left under a flat page
  let { start, end, lead } = b
  const down = (l: Leaf, i: number, to: number) => (held === null || held.i !== i) && l.flight.to === to && L.landed(l.pose, l.flight, l.at)
  while (air.length && down(air[0], 0, PI)) { air = air.slice(1); end++; lead--; if (held) held = { ...held, i: held.i - 1 } }
  while (air.length && down(air[air.length - 1], air.length - 1, 0)) { air = air.slice(0, -1); start++ }
  return { start, end, air, held, lead: L.clamp(lead, 0, max(0, air.length - 1)), eye, drift }
}

/**
 * How fast the finger moves when it lifts, at `now`: the slope, at the newest sample, of a parabola through its last
 * 0.1 s. 0 when it had rested for 0.04 s. This is the rule of Android's own tracker, so every port agrees with it.
 * Leave the lift itself out of the samples: it only repeats the last place.
 */
export function fingerSpeed(samples: { t: number; x: number }[], now: number): number {
  const last = samples[samples.length - 1]
  if (!last || now - last.t > 0.04) return 0
  const s = samples.slice(-20).filter(p => p.t >= last.t - 0.1)
  const n = s.length
  if (n < 2) return 0
  const sum = (f: (u: number, w: number) => number) => s.reduce((a, p) => a + f(p.t - last.t, p.x - last.x), 0)
  const u = sum(u => u)
  const uu = sum(u => u * u)
  const w = sum((_, w) => w)
  const a = uu - (u * u) / n
  const b = sum((u, w) => u * w) - (u * w) / n
  if (n === 2) return b / a
  const c = sum(u => u * u * u) - (u * uu) / n
  const d = sum(u => u * u * u * u) - (uu * uu) / n
  const e = sum((u, w) => u * u * w) - (uu * w) / n
  const under = a * d - c * c
  // after a sudden stop the parabola points backwards, so keep to the speeds of the steps that ended in the last 40 ms
  const steps = s.slice(1).map((p, i) => ({ end: p.t, speed: (p.x - s[i].x) / (p.t - s[i].t) })).filter(q => last.t - q.end < 0.04).map(q => q.speed)
  return under === 0 ? 0 : L.clamp((b * d - e * c) / under, Math.min(...steps), Math.max(...steps))
}
