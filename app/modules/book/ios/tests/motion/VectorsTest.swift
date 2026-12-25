import Foundation
import Testing

@testable import Book

/// The answers of Leaf.kt, Leaves.kt and Track.kt in vectors.json, so that a page turns alike on Android and iOS. VectorsTest.kt says what is what.
struct VectorsTest {
  private let file: [String: Any]
  private let close: Double
  private let tuning: [String: Double]
  /// How far ahead a release looks in these answers. In the app that depends on the screen.
  private let glide: Double

  init() throws {
    let path = URL(filePath: #filePath).appending(path: "../../../../shared/vectors.json").standardized
    file = try JSONSerialization.jsonObject(with: Data(contentsOf: path)) as! [String: Any]
    close = file["close"] as! Double
    tuning = file["tuning"] as! [String: Double]
    glide = tuning["glide"]!
  }

  private func list(_ p: Pose) -> [Double] { [p.root, p.top, p.bottom] }
  private func eyeAt(_ x: Double) -> Eye { Eye(x: x, y: 0) }
  private func side(_ v: Double) -> Double { v > 0 ? .pi : 0 }

  private func check(_ what: String, _ want: [Double]?, _ got: [Double]?) {
    let same = want?.count == got?.count && zip(want ?? [], got ?? []).allSatisfy { abs($0 - $1) <= close }
    #expect(same, "\(what): \(got ?? []) instead of \(want ?? [])")
  }

  private func answer(_ name: String, _ v: [Double]) -> [Double]? {
    switch name {
    case "point":
      let spot = point(Arc(root: v[0], edge: v[1]), v[2])
      return [spot.x, spot.z]
    case "cut": return [cut(Pose(root: v[0], top: v[1], bottom: v[2]), v[3]).edge]
    case "under": return under(Arc(root: v[0], edge: v[1]), v[2], eyeAt(v[3])).map { [$0] }
    case "fingerBearing": return [fingerBearing(v[0], v[1], eyeAt(v[2]))]
    case "seen": return [seen(v[0], v[1], v[2]), unseen(v[0], v[1], v[2])]
    case "lagged": return [lagged(v[0], v[1], v[2], v[3], v[4])]
    case "ease":
      let next = ease(Ease(at: v[0], speed: v[1]), v[2], v[3], v[4])
      return [next.at, next.speed]
    case "flown":
      let f = launch(v[0], v[1], side(v[2])), turn = flown(f, f.time * v[3])
      return [f.time, turn.root, turn.speed]
    case "gap": return [gap(Pose(root: v[0], top: v[1], bottom: v[2]), Pose(root: v[3], top: v[4], bottom: v[5]))]
    case "apart": return apart([1, 4, 7].map { Pose(root: v[$0], top: v[$0 + 1], bottom: v[$0 + 2]) }, Int(v[0])).flatMap(list)
    case "hold":
      let p = Pose(root: v[0], top: v[1], bottom: v[2]), grip = grab(p, v[3], v[4], v[5], eyeAt(v[6]), v[7])
      let x = v[4] + v[8], eye = eyeAt(v[6] + gaze(v[8], 0).x)
      let next = hold(p, grip, x, eye, v[9], v[7])
      let f = release(next.pose, next.grip, x, x, v[10], eye, v[7], glide)
      return [grip.s, grip.slip, grip.off.at, grip.off.speed] + list(next.pose) + [next.grip.off.at, next.grip.off.speed, f.speed, f.to, f.time]
    case "late":
      let p = Pose(root: v[0], top: v[1], bottom: v[2]), eye = eyeAt(v[5])
      let f = release(p, grab(p, 0, v[3], v[4], eye, v[6]), v[3], v[3] + v[8], v[7], eye, v[6], glide)
      return [f.speed, f.to, f.time]
    case "fly": return list(fly(Pose(root: v[0], top: v[1], bottom: v[2]), launch(v[0], v[3], side(v[4])), v[6], v[7], v[5]))
    case "fingerSpeed":
      let path = Track()
      for i in stride(from: 1, to: v.count, by: 2) { path.add(v[i], v[i + 1]) }
      return [path.speed(v[0])]
    default:
      Issue.record("No test for \(name)")
      return nil
    }
  }

  /// The leaves after every frame of a gesture: the frame, how many lie on each side, the eye, and the ones in the air.
  private func played(_ play: [String: Any]) -> [[Double]] {
    func of(_ name: String) -> Double { play[name] as! Double }
    let height = of("height"), leaves = Leaves(Int(of("start")), Int(of("end")))
    let events = Dictionary(grouping: play["events"] as! [[Any]]) { $0[0] as! Int }
    var x = 0.0
    return (0..<Int(of("frames"))).map { frame in
      for event in events[frame] ?? [] {
        let v = event.dropFirst(2).map { $0 as! Double }
        switch event[1] as! String {
        case "touch":
          x = v[0]
          if let i = leaves.touched(x, v[1], height) { leaves.hold(i, x, v[1], height) }
        case "pull":
          x = v[1]
          if let i = leaves.meant(v[0]) { leaves.hold(i, x, v[2], height) }
        case "move": x = v[0]
        case "lift": leaves.letGo(x, v[0], glide)
        case "drop": leaves.drop()
        case "turn": leaves.turn(v[0])
        default: Issue.record("No such touch: \(event)")
        }
      }
      leaves.step(x, 1 / of("hz"))
      return [Double(frame), Double(leaves.start), Double(leaves.end), leaves.eye.x, leaves.eye.y] + leaves.air.flatMap { list($0.pose) }
    }
  }

  @Test func `every function and every gesture gives the shared answer`() {
    let paper = [
      "lag": Paper.LAG, "rest": Paper.REST, "twist": Paper.TWIST, "eye": Paper.EYE, "gaze": Paper.GAZE, "look": Paper.LOOK, "lift": Paper.LIFT,
      "hold": Paper.HOLD, "give": Paper.GIVE, "glide": glide, "settle": Paper.SETTLE, "top": Paper.TOP,
    ]
    #expect(paper == tuning)
    for call in file["calls"] as! [[Any]] {
      let name = call[0] as! String, inputs = call[1] as! [Double]
      check("\(name)\(inputs)", call[2] as? [Double], answer(name, inputs))
    }
    for play in file["plays"] as! [[String: Any]] {
      let got = played(play)
      for want in play["states"] as! [[Double]] { check("\(play["name"]!), frame \(want[0])", want, got[Int(want[0])]) }
    }
  }
}
