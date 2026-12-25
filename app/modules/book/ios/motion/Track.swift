/// One finger's recent path from side to side. Times are seconds on the clock that frames use, positions are pixels.
final class Track {
  private struct Sample {
    let time: Double
    var x: Double
  }

  private var path: [Sample] = []
  /// Where the newest sample was.
  var last: Double { path[path.count - 1].x }

  func add(_ time: Double, _ x: Double) {
    // Two samples at the same moment: keep the later one.
    if path.isEmpty || time > path[path.count - 1].time { path.append(Sample(time: time, x: x)) } else { path[path.count - 1].x = x }
    if path.count > SIZE { path.removeFirst() }
  }

  /// Where the finger was at `time`. A little past the newest sample it runs on, as Android's own resampler does.
  /// A finger at rest sends nothing, so after `REST` the newest sample is the answer.
  func at(_ time: Double) -> Double {
    var i = path.count - 1
    while i > 0 && path[i - 1].time >= time { i -= 1 }
    let b = path[i]
    if i == 0 { return b.x }
    let a = path[i - 1]
    let gap = b.time - a.time
    let past = time - b.time
    if past > REST || past > 0 && (gap < 0.002 || gap > REST) { return b.x }
    let to = past > 0 ? b.time + min(past, min(gap / 2, 0.008)) : time
    return a.x + (b.x - a.x) * (to - a.time) / gap
  }

  /// The finger has sent nothing for so long that `at` says where it rests, now and until it moves again.
  func rests(_ time: Double) -> Bool { time - path[path.count - 1].time > REST }

  /// Pixels per second when the finger lifts at `time`: the slope of a parabola through the last 100 ms, as in Android's
  /// VelocityTracker. After a sudden stop that parabola points backwards, so the answer is one of the speeds just seen.
  func speed(_ time: Double) -> Double {
    let last = path[path.count - 1]
    if path.count < 2 || time - last.time > 0.04 { return 0 }
    var n = 0.0
    var sx = 0.0, sy = 0.0, sxx = 0.0, sxy = 0.0, sx3 = 0.0, sx2y = 0.0, sx4 = 0.0
    var slowest = Double.infinity, fastest = -Double.infinity
    for i in stride(from: path.count - 1, through: max(0, path.count - 20), by: -1) {
      let at = path[i]
      let x = at.time - last.time
      if x < -0.1 { break }
      let y = at.x - last.x
      if n > 0 && last.time - path[i + 1].time < 0.04 {
        let step = (path[i + 1].x - at.x) / (path[i + 1].time - at.time)
        slowest = min(slowest, step)
        fastest = max(fastest, step)
      }
      n += 1
      sx += x
      sy += y
      sxx += x * x
      sxy += x * y
      sx3 += x * x * x
      sx2y += x * x * y
      sx4 += x * x * x * x
    }
    if n < 2 { return 0 }
    let a = sxx - sx * sx / n
    let b = sxy - sx * sy / n
    if n == 2 { return b / a }
    let d = sx3 - sx * sxx / n
    let e = sx2y - sxx * sy / n
    let f = sx4 - sxx * sxx / n
    let under = a * f - d * d
    return under == 0 ? 0 : min(fastest, max(slowest, (b * f - e * d) / under))
  }
}

private let REST = 0.02
private let SIZE = 64
