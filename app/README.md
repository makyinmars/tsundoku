# Tsundoku

A manga reader for one person, made for a Daylight DC1. The shelf and the menus are written in [Blood](https://blood-lang.org) and drawn by [Blood Native](https://github.com/erkamyaman/blood-native). The book itself is a native view of its own, in Kotlin and OpenGL ES for Android, and in Swift and Metal for the iPad. Expo Go can't show that view, so the app always runs in a build of its own.

It opens CBZ files that are on the device, and nothing else. `../scripts/pdf2cbz.py --tablet *.pdf` turns PDFs of scanned manga into CBZ files and copies them to Download/Tsundoku on the tablet.

```sh
../scripts/android.sh release [adb serial]    # build, install, and compile it for speed
../scripts/android.sh debug [adb serial]      # then: npx expo start --port 8097
../scripts/ios.sh release|debug <simulator's id>      # the same for an iPad simulator
npm test                                      # the Blood tests, without a device
(cd android && ./gradlew :book:testDebugUnitTest)     # the Kotlin tests, without a device
(cd modules/book/ios && swift test)           # the Swift tests, without a device
../scripts/measure.py [adb serial] --book "a title on the shelf"     # how many frames come late
```

| Where | What |
| --- | --- |
| `src/library.blood`, `src/main.blood` | the books, what can happen, and what is saved |
| `src/reading.blood`, `src/find.blood` | which pages count as read, and what a search or a filter finds |
| `src/shelf.blood` | the shelf, its tools and the menus |
| `src/border.blood` | what Blood and the book view say to each other. Its other half is `Desk.kt`, and `Desk.swift` |
| `modules/book/android/…/motion` | how the book moves. Plain Kotlin, no Android |
| `modules/book/android/…/gl` | how it is drawn |
| `modules/book/android/…/files` | how CBZ files are read, and where books are kept |
| `modules/book/ios` | the same in Swift, under the same names. Only `gl` is `metal` there |
| `modules/book/shared` | what the tests of both languages read |

Books are copied into the app. Deleting the app deletes them, and your place in each.

## On a real iPad

Not tried yet. The build for a real iPad succeeds, but it has to be signed with an Apple ID, and that happens in Xcode.

1. Run `../scripts/ios.sh release <simulator's id>` once. It makes the Xcode project. Open `ios/Tsundoku.xcworkspace`.
2. Target Tsundoku, Signing & Capabilities: choose your Apple ID as the team. A free one will do. If the name `local.tsundoku` is taken, give the app another one there.
3. Product, Scheme, Edit Scheme, Run: set Build Configuration to Release. A debug build asks the Mac for its code, and it is slower.
4. Connect the iPad, choose it as the destination, and run. The first time, the iPad asks for Developer Mode (Settings, Privacy & Security) and, with a free Apple ID, for your trust (Settings, General, VPN & Device Management).

With a free Apple ID the app opens for seven days. After that, run it from Xcode again. The books stay. When `app.json`, the app's pictures or its plugin have changed, `ios.sh` makes the project anew, and steps 2 and 3 have to be done again.
