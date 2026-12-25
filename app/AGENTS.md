# AGENTS.md

Tsundoku is a manga reader for one person. Read [../PROMPT.md](../PROMPT.md) first: what the app must do, what is decided, and the rules. [README.md](README.md) says how to build, test and measure it, and where things are.

- The shelf, the menus and all that is saved are [Blood](https://blood-lang.org), in `src/`. The book is a native view of its own, in `modules/book`: Kotlin for Android and Swift for the iPad, with the same files and the same names in both. A change in one belongs in the other. This app needs no TypeScript, and Expo Go can't show it.
- Blood stays at 0.0.22. blood-native is our copy in `../vendor/blood-native`, and each change to it gets a commit of its own.
- What crosses between the two halves stands in `src/border.blood`. Its other half is `Desk.kt` for the open book and `LibraryModule.kt` for the files. Change both sides together. Blood says which book lies open and how its reader has it. The view says where the reader is.
- An open book flies back to the slot it left. So no cover may move while a book is out, and `Shelf.arrange` in `src/main.blood` is the only place that puts books in line.
- `Desk` decides and `motion/` moves the book. Neither knows Android or UIKit, so both are tested on the Mac.
- Tablets already hold a `library.json`. No field in `src/library.blood` may change its name, and a new one needs a default. None may be an enum: one unknown word makes the whole file unreadable for an older app. Saving goes through `Shelf.save`, never through `cmds.save`, which can lose its file when the app is killed.
- Nothing goes over the network. On Android the release build has no permission for it. No real manga in git. The repository on GitHub is private: only `main` goes there, and only when the owner has asked for it.

Run `npm test` after a change in `src/`, and the Kotlin and Swift tests after one in `modules/book`. Files in `.blood-native/`, `workspace.blood`, `android/` and `ios/` are written by the tools. The rest of this page is blood-native's own introduction to Blood. The [guide](../vendor/blood-native/docs/GUIDE.md) says more, `blood guide` explains the language, and `blood show native.Style` prints one definition from the library.

## The four parts

`State` is everything the app remembers, `Msg` everything that can happen, `on` changes the state, and `draw` describes the screen. `draw` runs after every message, and also to find out which message a typed text or an answer makes. So it only reads: no counting, no saving, no work that must happen once.

```blood
pub fn on(mut s: State, move msg: Msg, mut cmds: native.Cmds<Msg>) {
    match move msg {
        .Name(text) => { s.name = move text }
        .Save => {
            s.notes.push(Note { id: cmds.time().to_u64(), text: s.name.trim().clone() })
            s.name = ""
            cmds.save("notes", std.json.encode(s.notes))
            cmds.haptic(.Success)
        }
        .Open(id) => cmds.open_url("https://example.com/$id")
        .Loaded(ok, body) => {
            if !ok { return }
            s.notes = std.json.decode<Vec<Note>>(body) catch { _ => return }
        }
    }
}
```

- **Views have keys.** The first argument is a key, different from its neighbours' keys. In a loop, make it from an id: `"${note.id}"`. A changed key makes a new native view and loses focus and scroll position.
- **Text needs a text view.** `v.text`, `v.lines`, `v.rich` with `v.raw` and `v.span`, and `v.button` draw text. There is nothing like a string child.
- **Requests and timers are declared in `draw`** with `v.fetch`, `v.call`, `v.after` and `v.every`. They stop when they are no longer drawn. Guard them with state, such as `if s.loading { v.fetch(..) }`.
- **A screen is open because it is drawn.** Give every pushed screen `v.on_back(..)`, and let `on` change the state that draws it.
- **Safe edges are yours on a page without a bar:** add `v.env.top` and `v.env.bottom` to the padding.

## Blood, where it surprises

- Names from the library always carry the package name: `native.Style`, `native.View<Msg>`, `native.rgb(..)`. There are no imports. Files in `src/` share the namespace `app` and see each other.
- Floats need a point: `font_size: 17.0`. Convert with `.to_f32()`, `.to_u64()`, `.to_i64()`.
- Struct updates put the base last: `native.Style { color: INK, ..TITLE }`.
- Text goes into text with `"$name"` and `"${s.notes.len()}"`. A slice is `text[0..5]`, and `.clone()` makes it yours.
- A closure is `{ v => .. }`. One that is given an owned value says so: `{ move text => .Name(move text) }`.
- `move` hands a value over, `mut` lets a function change it, and both are written at the parameter and at `match move msg`.
- `let` values can change. There is no `let mut`.
- A function that draws takes `mut v: native.View<Msg>` and is called with `mut v`.
- Helpers for one file are `priv fn`. A method is `priv fn State.total(s: State) -> u64`.

```blood
const TITLE: native.Style = native.Style { font_size: 28.0, line_height: 34.0, weight: .Bold }

priv fn State.total(s: State) -> u64 { s.notes.len() }

priv fn list(s: State, mut v: native.View<Msg>) {
    let ink = if v.env.dark { native.WHITE } else { INK }
    v.text("total", "${s.total()} notes", native.Style { color: ink, ..TITLE })
    for note in s.notes {
        v.row("${note.id}", native.Style { padding_y: 12.0, press_opacity: 0.5 }) { v =>
            v.on_press(.Open(note.id))
            v.text("text", note.text, native.Style { font_size: 17.0, color: ink })
        }
    }
}

priv fn page(s: State, mut v: native.View<Msg>) {
    v.col("page", native.Style { flex: 1.0, padding: 20.0 }) { v => list(s, mut v) }
}
```

## Style

Flexbox as in React Native: numbers are points, and a view is a column unless it is a `v.row`. Style is a value, so share it as a `const`. `v.env.dark` is dark mode, and `v.ink()` and `v.paper()` are the text and page colors you get when you set none. `press_opacity`, `press_scale` and `press_background` show a press. Long lists are `v.list`, whose rows share one height.

## Tests

A test opens the app, uses it by path, and looks at it. Write one with each change.

```blood
test "the total counts notes" {
    let s = State { notes: [Note { id: 1, text: "milk" }] }
    assert s.total() == 1
}
```

`native.Test.open<State, Msg>(State {}, draw, on)` gives a phone you can `tap("page/save")`, `type_text(path, "milk")`, `wait(300.0)` and `reply("http", 200, body)`. Then read `t.text(path)`, `t.has(path)` and `t.app.state`. `t.sketch()` is the whole view tree as text: `assert t.sketch() == ""` fails and prints it.
