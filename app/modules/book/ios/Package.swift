// swift-tools-version: 5.9
// The part of the book that needs neither UIKit nor Expo, so that its tests run on the Mac. New files join by themselves.
//   swift test --package-path app/modules/book/ios
import PackageDescription

let package = Package(
  name: "Book",
  platforms: [.macOS(.v14), .iOS(.v17)],
  targets: [
    .target(name: "Book", path: ".", exclude: ["Awake.swift", "Book.podspec", "BookModule.swift", "BookView.swift", "RenderLoop.swift", "files/LibraryModule.swift", "tests"]),
    .testTarget(name: "BookTests", dependencies: ["Book"], path: "tests"),
  ]
)
