# Tsundoku

A manga reader for one person, made for a [Daylight DC1](https://daylightcomputer.com). Tap a cover and the book lifts off the shelf, swings open, riffles to the page where you stopped and fills the screen. Close it and it folds back into its place.

- **Pages follow your finger.** They bend while you drag them, can be caught in the air, and a few quick flicks put several in the air at once. A tap near an edge turns one page.
- **A shelf with search, filters and an order**, and how many pages you have read so far, per book and in total.
- **CBZ files that are on the device, and nothing else.** No accounts and no network: the release build isn't even allowed to use one.
- Right to left or left to right, set per book. With "Reduce motion" on, nothing flies.

| | |
| --- | --- |
| Android | Reading works on a real DC1 (Android 13, 90 Hz). Search, filters and pages read have only been tried on an emulator so far |
| iPad | Being written in Swift and Metal, not here yet |

## Build it

You need Node 22.13 or newer, JDK 17, the Android SDK with NDK 27.1, and [Blood](https://blood-lang.org) 0.0.22 in `~/.blood`. The two scripts for books also need Python 3 and `brew install librsvg imagemagick webp poppler`, and the second one `adb` on the `PATH`.

```sh
npm install
scripts/android.sh release [adb serial]     # builds, installs, and compiles it for speed
scripts/make-books.py                       # makes books to test with, no real manga involved
scripts/pdf2cbz.py --tablet *.pdf           # turns scanned PDFs into CBZ files on the tablet
```

With several devices connected, always name the one you mean.

## Where things are

| Where | What |
| --- | --- |
| [`app/`](app/README.md) | The app: how to test it, how to measure it, and what each part does |
| `app/src/` | The shelf, the menus and everything that is saved, in Blood |
| `app/modules/book/` | The book itself: a native view in Kotlin and OpenGL ES |
| `vendor/blood-native/` | Our copy of blood-native. The first commit has it unchanged, and each of our changes is a commit of its own |
| [`PROMPT.md`](PROMPT.md) | The brief: what it must do, what is decided, and the rules |

## Thanks

The motion follows [a video by nsjunxiu](https://x.com/nsjunxiu/status/2135633047928328284) of a reader called Honbako. Nothing else of that app is in here. The shelf and menus stand on [blood-native](https://github.com/erkamyaman/blood-native) by Erkam Yaman, under the MIT licence.
