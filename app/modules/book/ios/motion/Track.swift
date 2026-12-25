/// One finger's recent path from side to side. Times are seconds on the clock that frames use, positions are pixels.
final class Track {
  private var times = [Double](repeating: 0, count: SIZE)
  private var places = [Double](repeating: 0, count: SIZE)
  private var count = 0

  private var newest: Double { times[(count - 1) % SIZE] }
  /// Where the newest sample was.
  var last: Double { places[(count - 1) % SIZE] }

  func add(_ time: Double, _ x: Double) {
    // Two samples at the same moment: keep the later one.
    if count == 0 || time > newest {
      times[count % SIZE] = time
      count += 1
    }
    places[(count - 1) % SIZE] = x
  }

  /// Where the finger was at `time`. A little past the newest sample it runs on, as Android's own resampler does.
  /// A finger at rest sends nothing, so after `REST` the newest sample is the answer.
  func at(_ time: Double) -> Double {
    let first = max(0, count - SIZE)
    var i = count - 1
    while i > first && times[(i - 1) % SIZE] >= time { i -= 1 }
    let b = i % SIZE
    if i <= first { return places[b] }
    let a = (i - 1) % SIZE
    let gap = times[b] - times[a]
    let past = time - times[b]
    if past > REST || past > 0 && (gap < 0.002 || gap > REST) { return places[b] }
    let to = past > 0 ? times[b] + min(past, min(gap / 2, 0.008)) : time
    return places[a] + (places[b] - places[a]) * (to - times[a]) / gap
  }

  /// The finger has sent nothing for so long that `at` says where it rests, now and until it moves again.
  func rests(_ time: Double) -> Bool { time - newest > REST }

  /// Pixels per second when the finger lifts at `time`: the slope of a parabola through the last 100 ms, as in Android's
  /// VelocityTracker. After a sudden stop that parabola points backwards, so the answer is one of the speeds just seen.
  func speed(_ time: Double) -> Double {
    if count < 2 || time - newest > 0.04 { return 0 }
    let last = (count - 1) % SIZE
    var n = 0.0
    var sx = 0.0, sy = 0.0, sxx = 0.0, sxy = 0.0, sx3 = 0.0, sx2y = 0.0, sx4 = 0.0
    var slowest = Double.infinity, fastest = -Double.infinity
    for i in stride(from: count - 1, through: max(0, count - 20), by: -1) {
      let x = times[i % SIZE] - times[last]
      if x < -0.1 { break }
      let y = places[i % SIZE] - places[last]
      if n > 0 && times[last] - times[(i + 1) % SIZE] < 0.04 {
        let step = (places[(i + 1) % SIZE] - places[i % SIZE]) / (times[(i + 1) % SIZE] - times[i % SIZE])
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
