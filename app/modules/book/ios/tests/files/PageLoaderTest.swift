import Foundation
import Testing

@testable import Book

/// What other threads have handed over, in order. Taking waits for the next one, but not for ever.
final class Post<T>: @unchecked Sendable {
  private var came: [T] = []
  private let lock = NSLock(), count = DispatchSemaphore(value: 0)

  func put(_ x: T) {
    lock.withLock { came.append(x) }
    count.signal()
  }

  func take(_ many: Int) throws -> [T] {
    for _ in 0..<many { try #require(count.wait(timeout: .now() + 10) == .success, "nothing more came") }
    return lock.withLock { defer { came.removeFirst(many) }; return Array(came.prefix(many)) }
  }
}

/// Tells when nobody holds it any more.
final class Life: Sendable {
  private let end: @Sendable () -> Void
  init(_ end: @escaping @Sendable () -> Void) { self.end = end }
  deinit { end() }
}

struct PageLoaderTest {
  private let gate = DispatchSemaphore(value: 0)
  private let started = Post<Int>(), got = Post<Int>()
  private let one = [DispatchQueue(label: "one")], two = [DispatchQueue(label: "one"), DispatchQueue(label: "two")]

  private func open(_ times: Int) { for _ in 0..<times { gate.signal() } }

  @Test func `the newest list goes first`() throws {
    let loader = PageLoader(workers: one, load: { started.put($0); gate.wait() }) { page, _ in got.put(page) }
    loader.want([1, 2, 3])
    #expect(try started.take(1) == [1])
    loader.want([7, 8])  // page 1 is on its way, but nobody waits for it now
    loader.want([8, 7])
    open(3)
    #expect(try got.take(2) == [8, 7])
    loader.want([7, 1])  // page 7 is there, and page 1 was dropped
    open(1)
    #expect(try got.take(1) == [1])
  }

  @Test func `two pages at once, and none twice`() throws {
    let loader = PageLoader(workers: two, load: { started.put($0); gate.wait() }) { page, _ in got.put(page) }
    loader.want([1, 1, 2, 3, 3, 4, 5])  // both halves of a wide page ask for it
    #expect(try started.take(2).sorted() == [1, 2])
    open(5)
    #expect(try got.take(5).sorted() == [1, 2, 3, 4, 5])
    loader.want([1, 1, 2, 3, 3, 4, 5, 6])
    open(1)
    #expect(try got.take(1) == [6], "a page came twice")
  }

  @Test func `a page that comes back is loaded again`() throws {
    let loader = PageLoader(workers: two, load: { _ in }) { page, _ in got.put(page) }
    for page in [1, 2, 1] {
      loader.want([page])
      #expect(try got.take(1) == [page])
    }
  }

  @Test func `every worker wakes up for a new list, and one that finds nothing in it waits on`() throws {
    let loader = PageLoader(workers: two, load: { started.put($0); gate.wait() }) { _, _ in }
    for round in 0..<20 {
      let pages = round % 2 == 0 ? [round] : [round, round + 100]
      loader.want(pages)
      #expect(try started.take(pages.count).sorted() == pages)
      open(pages.count)
    }
  }

  @Test func `after it is closed no page comes, and nobody holds it`() throws {
    let ended = Post<Void>()
    var loader: PageLoader<Void>? = PageLoader(workers: two, load: { [life = Life { ended.put(()) }] page in
      withExtendedLifetime(life) { started.put(page); gate.wait() }
    }) { page, _ in got.put(page) }
    loader?.want([1, 2])
    #expect(try started.take(2).sorted() == [1, 2])
    open(1)
    _ = try got.take(1)  // the other worker is still at it
    loader?.close()
    loader = nil
    open(1)
    _ = try ended.take(1)
    got.put(0)
    #expect(try got.take(1) == [0], "a page came after the end")
  }
}
