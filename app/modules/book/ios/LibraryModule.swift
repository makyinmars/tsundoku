import ExpoModulesCore

// PROTOTYPE: an empty library with one book in it that has no file.
public final class LibraryModule: Module {
  public func definition() -> ModuleDefinition {
    Name("Library")

    AsyncFunction("load") { () -> [String: String] in
      ["root": "file:///", "library": #"{"books":[{"id":"one","title":"One","pages":10},{"id":"two","title":"Two","pages":20}]}"#]
    }
    AsyncFunction("save") { (text: String) in NSLog("tsundoku: saves \(text)") }
    AsyncFunction("pick") { () -> [String] in [] }
    AsyncFunction("add") { (_: String, _: Int) -> [String: String] in ["error": "Not yet."] }
    AsyncFunction("list") { () -> [[String: String]] in [] }
    AsyncFunction("remove") { (_: String) in }
  }
}
