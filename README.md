# Tsundoku

A manga reader for one person, made for a [Daylight DC1](https://daylightcomputer.com). Tap a cover and the book lifts off the shelf, swings open, riffles to the page where you stopped and fills the screen. Close it and it folds back into its place.

- **Pages follow your finger.** They bend while you drag them, can be caught in the air, and a few quick flicks put several in the air at once. A tap near an edge turns one page.
- **A shelf with search, filters, order and saved settings**, and how many pages you have read so far, per book and in total.
- **CBZ files that are on the device, and nothing else.** No accounts and no network: on Android the release build isn't even allowed to use one.
- **Saved reading defaults and page-flip controls:** right to left or left to right and page pairing (default for every book, with per-book overrides), 3D bend or instant turn, straight opening or cover lift, edge taps on or off, and swapped tap direction. With "Reduce motion" on, nothing flies.

| | |
| --- | --- |
| Android | Verified on a real DC1 (Android 13, 90 Hz): reading, search, filters, pages read, saved settings, and the new icon |
| iPad | Works on a simulator (iPad Air, iPadOS 18.5 and 27), including saved settings and the new icon. It has never run on a real iPad |

## Watch the film

[![Tsundoku launch film — a 32.5 second monochrome film](film/poster.png)](film/tsundoku.mp4)

A 32.5-second monochrome launch film, made in [Bloodshot](https://github.com/anomalyco/bloodshot). It opens on 積読, shows the shelf of eleven books with ten still unread, then follows one book as it lifts, riffles, bends, gets caught mid-air, flicked through, and folds back into its slot.

[Watch the film](film/tsundoku.mp4) · [Storyboard](film/storyboard.png) · [How it was made, the score and the QA](film/README.md)

## Build it

You need Node 22.13 or newer, JDK 17, the Android SDK with NDK 27.1, and [Blood](https://blood-lang.org) 0.0.22 in `~/.blood`. The two scripts for books also need Python 3 and `brew install librsvg imagemagick webp poppler`, and the second one `adb` on the `PATH`.

```sh
npm install
scripts/android.sh release [adb serial]     # builds, installs, and compiles it for speed
scripts/ios.sh release <simulator's id>     # builds and installs it, for an iPad simulator only
scripts/make-books.py                       # makes books to test with, no real manga involved
scripts/pdf2cbz.py --tablet *.pdf           # turns scanned PDFs into CBZ files on the tablet
```

With several devices connected, always name the one you mean. The iPad app needs Xcode 27 and CocoaPods, and `xcrun simctl list devices` names the simulators. The way onto a real iPad is in [`app/README.md`](app/README.md#on-a-real-ipad).

## Where things are

| Where | What |
| --- | --- |
| [`app/`](app/README.md) | The app: how to test it, how to measure it, and what each part does |
| `app/src/` | The shelf, the menus and everything that is saved, in Blood |
| `app/modules/book/` | The book itself: a native view, in Kotlin and OpenGL ES for Android, and in Swift and Metal for the iPad |
| `vendor/blood-native/` | Our copy of blood-native. The first commit has it unchanged, and each of our changes is a commit of its own |
| [`film/`](film/README.md) | The launch film, its storyboard and poster, the score, the Bloodshot source and the QA |
| [`PROMPT.md`](PROMPT.md) | The brief: what it must do, what is decided, and the rules |

## Thanks

The motion follows [a video by nsjunxiu](https://x.com/nsjunxiu/status/2135633047928328284) of a reader called Honbako. Nothing else of that app is in here. The shelf and menus stand on [blood-native](https://github.com/erkamyaman/blood-native) by Erkam Yaman, under the MIT licence.
