/**
 * Motion core for one leaf of a book. Pure functions, no clock, no drawing.
 *
 * Units: page widths, radians, seconds.
 * Leaf space: the spine is the line x = 0. A leaf starts flat on +x (angle 0) and ends flat on -x (angle PI).
 * y runs up along the spine, z points at the reader. Mirror screen x once, at the edge of the system, for the
 * other reading direction.
 *
 * Cut a leaf across the spine and you see a circular arc. Two angles describe it:
 *   root  the sheet's angle where it leaves the spine
 *   edge  the sheet's angle at its free edge
 * Both stay in 0..PI, so every angle between them does too, so the sheet can never dip below the page.
 */

export const TUNING = {
  lag: 0.04, //     s       the free edge follows the root this late
  rest: 0.35, //    rad     bend of a leaf held still at vertical
  twist: 0.25, //   rad     how far the opposite corner trails when a corner is pulled; 0 is a straight bend. rest + twist < 1
  eye: 6, //        widths  how high the eye is above the page: the lower, the more a raised page swells
  gaze: 1.75, //    -       how far the eye goes along with the finger: 1 is straight above it. 1 + eye/8 keeps the feel at any height
  look: 20, //      1/s     how fast the eye drifts to its place while leaves are in the air
  lift: 0.12, //    widths  only while the eye is not there yet: travel over which a flat page peels off
  hold: 0.2, //     widths  nothing nearer the spine than this can be the handle
  give: 70, //      1/s     how fast a caught leaf settles under the finger
  glide: 0.3, //    s       how far ahead a release looks
  settle: 0.36, //  s       root time for a whole turn after a tap or a release
  riffle: 0.23, //  s       root time for a whole turn while riffling
  top: 30, //       rad/s   nothing turns faster, neither a held leaf nor a released one
}
export type Tuning = typeof TUNING

/** One cut across the spine. */
export type Arc = { root: number; edge: number }
/**
 * A whole leaf: three angles. The free edge has one angle at the top corner and one at the bottom corner, and runs in
 * a straight line between them. Equal means a plain bend, different means one corner leads.
 */
export type Pose = { root: number; top: number; bottom: number }
/** +1 for a leaf turning 0 -> PI, -1 for one turning PI -> 0. Fixed while the leaf is in the air. */
export type Way = 1 | -1

const { PI, sin, cos, asin, acos, atan2, sqrt, abs, min, max, exp } = Math
export const clamp = (x: number, lo: number, hi: number) => min(hi, max(lo, x))
export const smooth = (p: number) => p * p * (3 - 2 * p)
/** sin(x) / x */
export const sinc = (x: number) => (abs(x) < 1e-3 ? 1 - (x * x) / 6 : sin(x) / x)
const wrap = (x: number) => x - 2 * PI * Math.floor(x / (2 * PI) + 0.5)

/** A value on its way to a goal. */
export type Ease = { at: number; speed: number }
/** Critically damped, exact for any dt, so one long step equals many short ones. */
export function ease(v: Ease, goal: number, rate: number, dt: number): Ease {
  const a = v.at - goal
  const b = v.speed + rate * a
  const e = exp(-rate * dt)
  const left = (a + b * dt) * e
  return { at: goal + left, speed: b * e - rate * left }
}

// ---------------------------------------------------------------- the sheet

/** The leaf cut at a row, 0 at the top .. 1 at the bottom. */
export const cut = (p: Pose, row: number): Arc => ({ root: p.root, edge: p.top + (p.bottom - p.top) * row })
export const flat = (way: Way): Pose => (way > 0 ? { root: 0, top: 0, bottom: 0 } : { root: PI, top: PI, bottom: PI })

/** Point of the sheet at distance s from the spine, measured along the paper. */
export function point(a: Arc, s: number): { x: number; z: number } {
  const half = ((a.root - a.edge) * s) / 2
  const r = s * sinc(half)
  return { x: r * cos(a.root - half), z: r * sin(a.root - half) }
}
/** Angle of the sheet at s. Tangent is (cos, sin), the normal of the face that starts upward is (-sin, cos). */
export const angle = (a: Arc, s: number) => a.root + (a.edge - a.root) * s
/** Angle of the straight line from the spine to the point at s. */
export const bearing = (a: Arc, s: number) => a.root - ((a.root - a.edge) * s) / 2
/** Length of that line. */
export const reach = (a: Arc, s: number) => s * sinc(((a.root - a.edge) * s) / 2)

// ---------------------------------------------------------------- the eye and the finger

/**
 * The eye looks straight down at the page plane from (x, y, h), and the screen is that plane. Whatever lies flat
 * stays put on screen when the eye moves, so the eye is free to go where it makes dragging exact.
 */
export type Eye = { x: number; y: number; h: number }
/** Screen position of a point: seen(x, z, eye.x, eye.h) across, seen(y, z, eye.y, eye.h) along the spine. */
export const seen = (a: number, z: number, eye: number, h: number) => (a * h - eye * z) / (h - z)
/** The other way round: where on the paper is a point of known height that is seen at `on`? */
export const unseen = (on: number, z: number, eye: number, h: number) => (on * (h - z) + eye * z) / h
/** Where the eye belongs while a finger holds the spot seen at (x, y). */
export const gaze = (x: number, y: number, t: Tuning): Eye => ({ x: x * t.gaze, y, h: t.eye })

/**
 * Bearing at which a point `r` from the spine is seen at screen `x`. Exact, except when the finger is farther out
 * than the eye: then a lifted page first swings outward, the exact answer starts at 2d instead of 0, and that jump
 * is spread over the last `lift` of the page's reach. Past its reach the page is flat.
 */
export function fingerBearing(x: number, r: number, eye: Eye, t: Tuning): number {
  const side = x < 0 ? -1 : 1
  const far = abs(x)
  if (far >= r) return side > 0 ? 0 : PI
  const d = atan2((x - eye.x) * side, eye.h)
  const left = 1 - min(1, (r - far) / min(t.lift, r))
  const up = d + acos(clamp((far / r) * cos(d), -1, 1)) - 2 * max(0, d) * left * left
  return side > 0 ? up : PI - up
}

/** Which part of the sheet is under the finger: distance from the spine, or null if the finger misses it. */
export function under(a: Arc, x: number, eye: Eye): number | null {
  const d = atan2(x - eye.x, eye.h)
  const k = a.root - a.edge
  const c = a.root - d
  const inside = (s: number) => s >= -1e-9 && s <= 1 + 1e-9
  if (abs(k) < 1e-6) {
    const s = (x * cos(d)) / cos(c)
    return inside(s) ? clamp(s, 0, 1) : null
  }
  const q = k * x * cos(d) - sin(c)
  if (abs(q) > 1) return null
  const turn = asin(q)
  let best: number | null = null
  for (const ks of [wrap(c + turn), wrap(c + PI - turn)]) {
    const s = ks / k
    if (inside(s) && (best === null || point(a, s).z > point(a, best).z)) best = clamp(s, 0, 1)
  }
  return best
}

// ---------------------------------------------------------------- how the free edge follows

/** Where the free edge wants to be for a given root angle. Leans back by `rest`, flat at both ends. */
export const follow = (root: number, way: Way, t: Tuning) => root - t.rest * way * sin(root)
/** The twist at one row while the finger holds another: 0 at the held row, trailing toward the opposite corner. */
const trailing = (root: number, row: number, held: number | null, way: Way, t: Tuning) =>
  held === null ? 0 : way * t.twist * (2 * held - 1) * (row - held) * sin(root)

/** Exact first-order lag over `dt` while the goal moves in a straight line from `from` to `to`. */
export function lagged(now: number, from: number, to: number, dt: number, lag: number): number {
  if (dt <= 0) return now
  const e = exp(-dt / lag)
  const q = (lag / dt) * (1 - e)
  return to * (1 - q) + from * (q - e) + now * e
}
/** The leaf after its root went to `root` in dt: both corners lag. `held` is the row in the finger's grip, or null. */
function trail(p: Pose, root: number, held: number | null, dt: number, way: Way, t: Tuning): Pose {
  const corner = (now: number, row: number) =>
    lagged(now, follow(p.root, way, t) + trailing(p.root, row, held, way, t), follow(root, way, t) + trailing(root, row, held, way, t), dt, t.lag)
  return { root, top: corner(p.top, 0), bottom: corner(p.bottom, 1) }
}

// ---------------------------------------------------------------- held by a finger

export type Grip = {
  s: number //     the handle: distance from the spine, along the paper
  row: number //   and its height on the page, 0 top .. 1 bottom
  x0: number //    finger x at the grab
  slip: number //  how far the handle was from the finger at the grab (0 when the finger landed on the leaf)
  off: Ease //     what is left of the leaf's own motion after a catch, rad
}

/** Finger x moved onto the handle. The gap closes as the finger travels, never faster than the finger itself. */
export function handleX(g: Grip, x: number): number {
  if (g.slip === 0) return x
  return x + g.slip * (1 - smooth(min(1, abs(x - g.x0) / (1.5 * abs(g.slip)))))
}

/** Take hold of a leaf at finger x, in a row. `speed` is how fast its root is turning now. */
export function grab(p: Pose, speed: number, x: number, row: number, eye: Eye, way: Way, t: Tuning): Grip {
  const a = cut(p, row)
  const s = max(t.hold, under(a, x, eye) ?? 1)
  const at = point(a, s)
  const slip = seen(at.x, at.z, eye.x, eye.h) - x
  const edgeSpeed = (follow(p.root, way, t) - a.edge) / t.lag
  return {
    s,
    row,
    x0: x,
    slip: abs(slip) < 1e-9 ? 0 : slip,
    off: {
      at: bearing(a, s) - fingerBearing(x + slip, reach(a, s), eye, t),
      speed: speed * (1 - s / 2) + (edgeSpeed * s) / 2,
    },
  }
}

/** One step of a held leaf: the handle ends under finger `x` as seen from `eye`, the free edge lags. */
export function hold(p: Pose, g: Grip, x: number, eye: Eye, dt: number, way: Way, t: Tuning): { pose: Pose; grip: Grip } {
  const off = ease(g.off, 0, t.give, dt)
  const on = handleX(g, x)
  const h = g.s / 2
  const now = cut(p, g.row)
  const e = exp(-dt / t.lag)
  const q = dt > 0 ? (t.lag / dt) * (1 - e) : 1
  const kept = follow(p.root, way, t) * (q - e) + now.edge * e
  const was = bearing(now, g.s)
  const most = t.top * dt
  let { root, edge } = now
  let free = edge
  for (let i = 0; i < 5; i++) {
    // the bend shortens the handle's distance from the spine a little, so go round a few times
    const want = clamp(clamp(fingerBearing(on, g.s * sinc((root - edge) * h), eye, t) + off.at, was - most, was + most), 0, PI)
    for (let j = 0; j < 3; j++) {
      const miss = root * (1 - h) + h * (follow(root, way, t) * (1 - q) + kept) - want
      root -= miss / (1 - h + h * (1 - q) * (1 - t.rest * way * cos(root)))
    }
    root = clamp(root, 0, PI)
    free = follow(root, way, t) * (1 - q) + kept
    // when the root has met the page the finger moves the free edge instead, but near the spine it has little say
    edge = clamp(free + ((want - root * (1 - h)) / h - free) * min(1, 4 * g.s * g.s), 0, PI)
  }
  const pose = trail(p, root, g.row, dt, way, t)
  const push = edge - free
  return { pose: { root, top: clamp(pose.top + push, 0, PI), bottom: clamp(pose.bottom + push, 0, PI) }, grip: { ...g, off } }
}

// ---------------------------------------------------------------- let go

export type Flight = { from: number; speed: number; to: 0 | typeof PI; time: number }

/** Send the root from where it is, at the speed it has, to flat. Never overshoots. `whole` is the time for a full turn. */
export function launch(from: number, speed: number, to: 0 | typeof PI, whole: number): Flight {
  const left = abs(to - from)
  const closing = to > from ? speed : -speed
  let time = whole * sqrt(left / PI)
  if (closing > 0) time = min(time, (3 * left) / closing)
  return { from, speed, to, time }
}
/** Root angle and speed `at` seconds after launch. */
export function flown(f: Flight, at: number): { root: number; speed: number } {
  if (at >= f.time) return { root: f.to, speed: 0 }
  const p = at / f.time
  const run = f.from - f.to
  return {
    root: clamp(f.to + run * (1 - p * p * (3 - 2 * p)) + f.speed * f.time * p * (1 - p) * (1 - p), 0, PI),
    speed: (-6 * p * (1 - p) * run) / f.time + f.speed * (1 - p) * (1 - 3 * p),
  }
}
/**
 * Let go of a held leaf. The finger left at `x` with the speed `vx`, in page widths per second. The leaf and the eye are
 * those of the last frame, when the finger was at `drawn`.
 */
export function release(p: Pose, g: Grip, drawn: number, x: number, vx: number, eye: Eye, way: Way, t: Tuning): Flight {
  const a = cut(p, g.row)
  const r = reach(a, g.s)
  const on = handleX(g, drawn)
  // the eye rides along with the finger, so it is part of how fast the finger turns the page
  const turned = (x: number) => { const to = handleX(g, x); return fingerBearing(to, r, { ...eye, x: eye.x + gaze(to - on, 0, t).x }, t) }
  const rate = (of: (x: number) => number) => ((of(x + 1e-4) - of(x - 1e-4)) / 2e-4) * vx
  const turning = rate(turned) + g.off.speed
  // the finger alone decides the side: as if the sheet were flat and the eye where it belongs, whatever the last frame showed
  const meant = (x: number) => { const to = handleX(g, x); return fingerBearing(to, g.s, gaze(to, 0, t), t) }
  const to = meant(x) + rate(meant) * t.glide > PI / 2 ? PI : 0
  const edgeSpeed = (follow(p.root, way, t) - a.edge) / t.lag
  const speed = clamp((turning - (edgeSpeed * g.s) / 2) / (1 - g.s / 2), -t.top, t.top)
  return launch(p.root, speed, to, t.settle)
}
/** One step of a free leaf, from `at` to `at + dt` seconds after launch. */
export const fly = (p: Pose, f: Flight, at: number, dt: number, way: Way, t: Tuning): Pose => trail(p, flown(f, at + dt).root, null, dt, way, t)
/** Flat enough to become part of the stack: the free edge is within 0.002 widths of the page. */
export const landed = (p: Pose, f: Flight, at: number) => at >= f.time && max(abs(p.top - f.to), abs(p.bottom - f.to)) < 0.004

// ---------------------------------------------------------------- several leaves at once

/** Smallest angle between two arcs, at equal distance from the spine. `ahead` is nearer PI. Negative: they cross. */
export function arcGap(ahead: Arc, behind: Arc): number {
  const ka = ahead.root - ahead.edge
  const kb = behind.root - behind.edge
  const r = min(sinc(ka / 2), sinc(kb / 2))
  const tilt = (k: number) => asin(clamp((k * r) / 2, -1, 1))
  return min(ahead.root - behind.root, ahead.root - tilt(ka) - (behind.root - tilt(kb)))
}
/** The same for whole leaves: the worse of the two corners, which bound every row between them. */
export const gap = (ahead: Pose, behind: Pose) => min(arcGap(cut(ahead, 0), cut(behind, 0)), arcGap(cut(ahead, 1), cut(behind, 1)))
/** Swing a leaf about the spine. What the root cannot take because it has met the page goes to the free edge, and back. */
function swing(p: Pose, by: number): Pose {
  const root = clamp(p.root + by, 0, PI)
  const rest = by + (p.root + by - root)
  const top = clamp(p.top + rest, 0, PI)
  const bottom = clamp(p.bottom + rest, 0, PI)
  const short = by > 0 ? min(p.top + rest - top, p.bottom + rest - bottom) : max(p.top + rest - top, p.bottom + rest - bottom)
  return { root: clamp(root + short, 0, PI), top, bottom }
}
/** Swing `p` forward (sign +1) or back (-1) until it is `air` clear of its neighbour. */
function clear(p: Pose, neighbour: Pose, sign: Way, air: number): Pose {
  for (let i = 0; i < 16; i++) {
    const short = air - (sign > 0 ? gap(p, neighbour) : gap(neighbour, p))
    if (short <= 1e-9) break
    p = swing(p, sign * short)
  }
  return p
}
/**
 * Keep leaves in order. Index 0 is nearest PI. `lead` is the leaf that wins, the one last touched:
 * the others are swung out of its way, outward from it.
 */
export function apart(leaves: Pose[], lead: number, air = 0): Pose[] {
  const out = leaves.slice()
  for (let i = lead - 1; i >= 0; i--) out[i] = clear(out[i], out[i + 1], 1, air)
  for (let i = lead + 1; i < out.length; i++) out[i] = clear(out[i], out[i - 1], -1, air)
  return out
}

// ---------------------------------------------------------------- light

/** How dark things get, as parts of paper white. Read from the reference video, except `shade`: the video's leaves cast no shadow at all, so that one is taste. */
export const LIGHT = {
  up: 0.39, //      the face that starts upward, when the sheet stands straight up
  down: 0.32, //    the other face
  fold: 0.28, //    at the spine
  wide: 0.035, //   widths  how far the fold reaches into the page
  shade: 0.15, //   under a closed leaf
}
export type Light = typeof LIGHT

/**
 * Share of the open sky that the sheet `over` hides from the point at s of the sheet `on`.
 * 1 under a closed sheet, 1/2 at the foot of an upright one, 0 when it lies the other way.
 */
export function shadow(on: Arc, s: number, over: Arc): number {
  const gap = abs(bearing(over, 1) - bearing(on, s))
  const far = reach(over, 1)
  const dx = far * cos(gap) - reach(on, s)
  const dz = far * sin(gap)
  const d = sqrt(dx * dx + dz * dz)
  return d < 1e-9 ? 0.5 : (1 + dx / d) / 2
}
/**
 * How bright white paper is at s: 1 for a flat page away from the spine. `up` is the face that starts upward.
 * `over` is the next sheet on that face's side: nearer PI for the `up` face, nearer 0 for the other. With no leaf there
 * it is the resting page itself, which hides nothing. Pages and leaves follow one rule, so nothing jumps when one lands.
 */
export function light(on: Arc, s: number, up: boolean, over: Arc, dark: Light): number {
  const lean = 1 - (up ? dark.up : dark.down) * sin(angle(on, s))
  const fold = 1 - dark.fold * exp(-s / dark.wide)
  const page = up ? PI : 0
  const hidden = max(0, shadow(on, s, over) - shadow(on, s, { root: page, edge: page }))
  return lean * fold * (1 - dark.shade * hidden)
}
