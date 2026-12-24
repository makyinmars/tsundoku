/**
 * Writes vectors.json, the inputs and outputs every port of leaf.ts and book.ts must match. node vectors.ts
 *   calls  [function, [numbers in], [numbers out]]   null out means "no answer"
 *   plays  whole gestures: events by frame, and the state of the book every few frames
 */
import { writeFileSync } from 'node:fs'
import * as L from './leaf.ts'
import * as B from './book.ts'
import { random } from './random.ts'
const T = L.TUNING, { PI } = Math, rnd = random(2024)
const round = (x: number) => Number(x.toFixed(13)) + 0
const calls: [string, number[], number[] | null][] = []
const put = (name: string, args: number[], out: number[] | null) => { const a = args.map(round); calls.push([name, a, out]) }
/** Inputs are rounded first, so what is stored is exactly what was fed in. */
const call = (name: string, args: number[], fn: (...a: number[]) => number[] | null) => { const a = args.map(round), r = fn(...a); calls.push([name, a, r && r.map(round)]) }
const r = (lo: number, hi: number) => lo + (hi - lo) * rnd()
const angle = () => (rnd() < 0.1 ? 0 : rnd() < 0.1 ? PI : r(0, PI))
const way = () => (rnd() < 0.5 ? 1 : -1)
const pose = (root: number, top: number, bottom: number): L.Pose => ({ root, top, bottom })
const list = (p: L.Pose) => [p.root, p.top, p.bottom]

for (let i = 0; i < 24; i++) {
  call('point', [angle(), angle(), r(0, 1)], (a, b, s) => { const p = L.point({ root: a, edge: b }, s); return [p.x, p.z] })
  call('cut', [angle(), angle(), angle(), r(0, 1)], (a, b, c, row) => [L.cut(pose(a, b, c), row).edge])
  call('under', [angle(), angle(), r(-1.1, 1.1), r(-1.5, 1.5)], (a, b, x, eye) => { const s = L.under({ root: a, edge: b }, x, { x: eye, y: 0, h: T.eye }); return s === null ? null : [s] })
  call('fingerBearing', [r(-1.1, 1.1), r(0.15, 1), r(-1.5, 1.5)], (x, reach, eye) => [L.fingerBearing(x, reach, { x: eye, y: 0, h: T.eye }, T)])
  call('seen', [r(-1, 1), r(0, 1), r(-1.5, 1.5)], (a, z, eye) => [L.seen(a, z, eye, T.eye), L.unseen(a, z, eye, T.eye)])
  call('lagged', [angle(), angle(), angle(), i ? r(0.002, 0.05) : 0, T.lag], (a, b, c, dt, lag) => [L.lagged(a, b, c, dt, lag)])
  call('ease', [r(-1, 1), r(-20, 20), r(-1, 1), T.give, r(0.002, 0.05)], (at, speed, goal, rate, dt) => { const e = L.ease({ at, speed }, goal, rate, dt); return [e.at, e.speed] })
  call('flown', [angle(), r(-30, 30), rnd() < 0.5 ? 0 : 1, r(0.2, 0.4), r(0, 1.1)], (from, speed, far, whole, part) => { const f = L.launch(from, speed, far ? PI : 0, whole), s = L.flown(f, f.time * part); return [f.time, s.root, s.speed] })
  call('gap', [angle(), angle(), angle(), angle(), angle(), angle()], (a, b, c, d, e, f) => [L.gap(pose(a, b, c), pose(d, e, f))])
  call('shadow', [angle(), angle(), r(0, 1), angle(), angle()], (a, b, s, c, d) => [L.shadow({ root: a, edge: b }, s, { root: c, edge: d })])
  call('light', [angle(), angle(), r(0, 1), rnd() < 0.5 ? 1 : 0, angle(), angle()], (a, b, s, up, c, d) => [L.light({ root: a, edge: b }, s, up > 0, { root: c, edge: d }, L.LIGHT)])
  { // three leaves near each other, so that some must give way
    const c = r(0.4, 2.7), n = () => L.clamp(c + r(-0.4, 0.4), 0, PI)
    call('apart', [Math.floor(r(0, 3)), n(), n(), n(), n(), n(), n(), n(), n(), n()], (lead, ...v) => L.apart([0, 3, 6].map(k => pose(v[k], v[k + 1], v[k + 2])), lead).flatMap(list)) }
  { // take hold somewhere, move the finger, take one step
    const w = way(), root = angle(), top = L.clamp(root - w * r(0, 0.8), 0, PI), bottom = L.clamp(top + r(-0.2, 0.2), 0, PI)
    call('hold', [root, top, bottom, r(-15, 15), r(-1.2, 1.2), r(0, 1), r(-1.5, 1.5), w, r(-0.08, 0.08), r(0.004, 0.034), r(-6, 6)], (a, b, c, speed, x, row, eyeX, w, dx, dt, vx) => {
      const p = pose(a, b, c), eye = { x: eyeX, y: 0, h: T.eye }, g = L.grab(p, speed, x, row, eye, w as L.Way, T), to = { ...eye, x: eyeX + L.gaze(dx, 0, T).x }, h = L.hold(p, g, x + dx, to, dt, w as L.Way, T), f = L.release(h.pose, h.grip, x + dx, x + dx, vx, to, w as L.Way, T)
      return [g.s, g.slip, g.off.at, g.off.speed, ...list(h.pose), h.grip.off.at, h.grip.off.speed, f.speed, f.to, f.time] }) }
  call('fly', [angle(), angle(), angle(), r(-10, 10), rnd() < 0.5 ? 0 : 1, way(), r(0, 0.3), r(0.004, 0.034)], (a, b, c, speed, far, w, at, dt) => list(L.fly(pose(a, b, c), L.launch(a, speed, far ? PI : 0, T.settle), at, dt, w as L.Way, T)))
}
{ // a finger's path, and when it lifts
  const speed = (now: number, path: [number, number][]) => call('fingerSpeed', [now, ...path.flat()], (now, ...v) => { const p = []; for (let i = 0; i < v.length; i += 2) p.push({ t: v[i], x: v[i + 1] }); return [B.fingerSpeed(p, now)] })
  const flick: [number, number][] = [0, 0.008, 0.017, 0.031, 0.046, 0.062, 0.08].map((t, i) => [t, [0.61, 0.6, 0.57, 0.5, 0.41, 0.3, 0.2][i]])
  for (const now of [0.08, 0.1, 0.119, 0.13]) speed(now, flick)
  for (const n of [1, 2, 3]) speed(0.081, flick.slice(-n))
  speed(0.305, Array.from({ length: 30 }, (_, i) => [i * 0.01, 0.9 - 40 * (i * 0.01) ** 3 - 0.3 * i * 0.01]))
  // fast, then all but still, and fast one way, then back the other
  for (const hz of [60, 120, 240]) for (const [slow, v] of [[1, -0.1], [2, -0.1], [4, -0.1], [2, 3], [4, 3]]) {
    const turn = 0.2, end = turn + slow / 60
    speed(end + 0.005, Array.from({ length: Math.round(end * hz) + 1 }, (_, i) => { const t = i / hz; return [t, t < turn ? 0.8 - 6 * t : 0.8 - 6 * turn + v * (t - turn)] }))
  }
}

// a finger that went on by `more` after the last drawn frame, and left there
for (let i = 0; i < 24; i++) {
  const w = way(), root = r(0.6, 2.5), top = L.clamp(root - w * r(0, 0.6), 0, PI)
  call('late', [root, top, top, r(-1.1, 1.1), r(0, 1), r(-1.5, 1.5), w, r(-3, 3), r(-0.4, 0.4)], (a, b, c, x, row, eyeX, w, vx, more) => {
    const p = pose(a, b, c), eye = { x: eyeX, y: 0, h: T.eye }, g = L.grab(p, 0, x, row, eye, w as L.Way, T), f = L.release(p, g, x, x + more, vx, eye, w as L.Way, T)
    return [f.speed, f.to, f.time] })
}

type Event = [number, string, ...number[]]
/** Finger path from a to b over n frames, starting at frame f. */
const drag = (f: number, n: number, a: number, b: number): Event[] => Array.from({ length: n }, (_, i) => [f + i, 'move', round(a + ((b - a) * (i + 1)) / n)] as Event)
const H = 1.5
const plays: { name: string; start: number; end: number; dt: number; frames: number; events: Event[] }[] = [
  { name: 'corner pulled across and let go', start: 5, end: 2, dt: 1 / 60, frames: 90, events: [[2, 'pull', 1, 0.93, -0.68], ...drag(3, 30, 0.93, -0.3), [33, 'lift', -1.5]] },
  { name: 'pulled a little and let fall back', start: 5, end: 2, dt: 1 / 60, frames: 60, events: [[2, 'pull', 1, 0.6, 0.2], ...drag(3, 14, 0.6, 0.35), [17, 'lift', -0.2]] },
  { name: 'three quick flicks', start: 5, end: 2, dt: 1 / 120, frames: 150, events: [0, 26, 52].flatMap(f => [[f, 'pull', 1, 0.75, -0.3], ...drag(f + 1, 12, 0.75, 0.1), [f + 13, 'lift', -6.5]] as Event[]) },
  { name: 'tapped, caught in the air, pulled back, let go', start: 5, end: 2, dt: 1 / 90, frames: 110, events: [[0, 'turn', 1, T.settle], [15, 'touch', 0.15, 0.3], ...drag(20, 20, 0.15, 0.55), [40, 'lift', 1.8]] },
  { name: 'tapped, touched in the air, dropped', start: 5, end: 2, dt: 1 / 60, frames: 70, events: [[0, 'turn', 1, T.settle], [10, 'touch', 0.15, 0], [14, 'drop']] },
  { name: 'riffle of six', start: 9, end: 0, dt: 1 / 60, frames: 60, events: [0, 3, 6, 9, 12, 15].map(f => [f, 'turn', 1, T.riffle] as Event) },
  { name: 'forward, then back while it flies', start: 5, end: 2, dt: 1 / 60, frames: 80, events: [[0, 'turn', 1, T.settle], [4, 'turn', 1, T.settle], [12, 'turn', -1, T.settle], [15, 'turn', -1, T.settle], [18, 'turn', -1, T.settle]] },
  { name: 'back page grabbed near the spine and swept back', start: 2, end: 5, dt: 1 / 60, frames: 70, events: [[1, 'pull', -1, -0.1, 0.5], ...drag(2, 18, -0.1, 0.7), [20, 'lift', 2.5]] },
  { name: 'swipe that starts beside the page', start: 5, end: 2, dt: 1 / 60, frames: 70, events: [[1, 'pull', 1, 1.4, 0], ...drag(2, 15, 1.4, 0.5), [17, 'lift', -4]] },
]
const played = plays.map(p => {
  let b = B.book(p.start, p.end, T), x = 0
  const states: any[] = []
  for (let f = 0; f < p.frames; f++) {
    for (const [at, what, ...v] of p.events) if (at === f) {
      if (what === 'touch') { x = v[0]; const i = B.touched(b, v[0], v[1], H); if (i !== null) b = B.hold(b, i, v[0], v[1], H, T) }
      if (what === 'pull') { x = v[1]; const m = B.meant(b, v[0] as L.Way); if (m) b = B.hold(m.book, m.i, v[1], v[2], H, T) }
      if (what === 'move') x = v[0]
      if (what === 'lift') b = B.letGo(b, x, v[0], T)
      if (what === 'drop') b = B.drop(b, T)
      if (what === 'turn') b = B.turn(b, v[0] as L.Way, v[1], T)
    }
    b = B.step(b, x, p.dt, T)
    if (f % 5 === 4 || f === p.frames - 1) states.push([f, b.start, b.end, round(b.eye.x), round(b.eye.y), ...b.air.flatMap(l => list(l.pose).map(round))])
  }
  return { ...p, dt: undefined, hz: Math.round(1 / p.dt), height: H, states }
})
const lines = (a: any[]) => a.map(x => '    ' + JSON.stringify(x)).join(',\n')
writeFileSync(new URL('../vectors.json', import.meta.url), `{\n  "about": "Inputs and outputs of leaf.ts and book.ts. Angles in radians, lengths in page widths, time in seconds.",\n  "close": 1e-9,\n  "tuning": ${JSON.stringify(T)},\n  "light": ${JSON.stringify(L.LIGHT)},\n  "calls": [\n${lines(calls)}\n  ],\n  "plays": [\n${lines(played)}\n  ]\n}\n`)
console.log(calls.length, 'calls,', played.length, 'plays,', played.reduce((a, p) => a + p.states.length, 0), 'states;', 'ends:', played.map(p => { const s = p.states[p.states.length - 1]; return `${p.name}: ${s[1]}+${s[2]}${s.length > 5 ? ' still ' + (s.length - 5) / 3 + ' up' : ''}` }).join(' | '))
