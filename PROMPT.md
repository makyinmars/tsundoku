# Build Tsundoku

Build a manga reader for my own use, written in Blood, where opening a book looks and feels like picking up a real one. It runs on my Daylight DC1 first and on iOS second. I won't publish it.

Work in this folder, `~/Development/blood/tsundoku`. Use the `pstack` skill for the whole job, with the skills listed under "How to work".

## Done

**Milestone A, DC1.** All of these hold on the real DC1, in a release build:

1. I import a CBZ from the tablet's storage, and its cover appears on the shelf.
2. I tap the cover and it opens as described under "The motion": it lifts off its own shelf slot, opens, riffles, and lands full screen on the page where I stopped.
3. I turn pages by dragging. The page bends and follows my finger, and I can catch it or reverse it mid-turn.
4. I close the book, and it folds back into its shelf slot.
5. I kill and reopen the app, and the shelf and my place in each book are still there.
6. Over 10 openings and 50 page turns, 95% of frames fit in one refresh interval and no frame takes longer than two. Measure the DC1's real refresh rate first.

**Milestone B, iOS.** Items 1 to 5 hold on an iPad simulator with iOS 17 or later. Installing on my own device needs my signing, so leave that to me.

## How to work

Frame this with pstack's long-run playbook. Use its prototype playbook for gates 1 to 3 and its feature playbook after that. Keep a decision trail.

| Skill | Use it for |
| --- | --- |
| `pstack` | The process: `architect`, `verify` and its benchmark checklist, `decision-trail`, and `interrogate` on the book view's design |
| `api-design` | The rubric when you design the book view's props and events, and Blood's `State` and `Msg`. Design each twice |
| `first-principles` | Gate 2, and any other time something "can't" be done |
| `simplify` | A pass after each milestone passes, before you call it finished |
| `decisions` | Any choice that is mine: one per message, with your pick |
| `catch-up` | Status updates |

- Read `~/.blood/toolchains/v0.0.22/share/skill/SKILL.md` before you write any Blood. The language is new, so don't rely on memory.
- The `effect` skill is for TypeScript apps. This app should need almost no TypeScript, so skip it unless that changes.
- The `swarm` skill needs a Code Mode runtime. If you don't have one, use pstack's `delegate` reference.

## Already decided

- **blood-native draws the app:** shelf, menus and settings, all in Blood. Source: https://github.com/erkamyaman/blood-native, commit `ae35e592947457aa647692a765197819393699c8`.
- **One custom native view draws the book.** Kotlin and OpenGL ES on Android, Swift and Metal on iOS. It owns touch, page textures and every frame of motion.
- **Blood owns what lasts:** the library, which book is open, the reading position, the reading direction, and whether the menus show. The book view reports finished events, never per-frame ones. In development Blood runs as JavaScript, which is too slow to drive frames.
- **Blood stays at 0.0.22.** Don't update it during this work.
- **Local files only.** No online manga sources, accounts, analytics or network calls.

Not in version 1: EPUB, CBR, PDF, vertical-scroll manhwa, portrait layout, page zoom.

## What I already know

Read in the source or measured on this Mac on 24 December 2026:

- blood-native was one day old, with 5 commits. Its author had only used a simulator and an emulator. Its 28 Blood tests pass on Blood 0.0.22, although its README asks for 0.0.20. Nobody has built one of its apps on this Mac yet.
- It has no drag gestures and no 3D transforms, and it can't show a custom native view without changes. To add one, `docs/ARCHITECTURE.md` says to add an entry in `scripts/names.mjs` and a function on `View`. `npm run names` then regenerates `names.blood`. Issues 10 and 11 in its repo cover the open questions.
- Expo Go can't load a custom native view, so use your own development build.
- `blood-native new <folder>` refuses a folder that isn't empty. Scaffold into `app/`, not into this folder.
- When `new` runs from a clone, it packs the library into a `.tgz` inside the app. Later edits to the clone don't reach the app until you repack or link it another way.
- Its build rewrites `workspace.blood` every time, so a `toolchain:` pin written there is lost. Set `BLOOD_TOOLCHAIN=0.0.22`, or change the code that writes the file (`syncProject` in `tools/project.mjs`).
- Its save file can be lost if the app is killed during a write (issue 17). Item 5 above depends on that file.
- Installed: Node 26.15, JDK 17, NDK 27.1, Xcode 27.3, Homebrew LLVM 19 and lld. Blood is at `~/.blood/bin/blood` and may not be on the PATH. adb is at `~/Library/Android/sdk/platform-tools/adb`.

From the web, so check on the device: the DC1 has a 1600×1200 greyscale screen and refreshes at 60 Hz. Mine runs the new Sol beta, so its Android version is unknown until `scripts/device-facts.sh` reads it (the older system was Android 13). If the size is right, two manga pages of 2:3 fill the screen exactly, at 800×1200 each.

My guess, so verify it: a local Expo module in `app/modules/` is the cheapest way to add the view. Read the installed `expo-modules-core` to find the name that Fabric knows the view by. If that fails, use a plain React Native Fabric component.

## The motion

The reference is `reference/honbako.mp4` (60 fps, 8 seconds), from https://x.com/nsjunxiu/status/2135633047928328284. The PNG files beside it are frame sheets. Look at them before you design anything. Copy the motion, not the app's name, artwork or layout.

This is a right-to-left book. The spine is on the right of the front cover, and pages turn from left to right.

**Opening**, about 1.6 seconds in the video:

1. **Lift, 0.4 s.** The cover leaves its slot, and the slot stays empty. It grows and moves to the centre while the shelf dims. It ends tilted back in perspective, with visible thickness and a shadow.
2. **Hold, 0.5 s.** It rests there. Use this time to decode pages. Make it shorter when they are ready sooner.
3. **Cover, 0.3 s.** The cover swings open on its right edge, past vertical, and lies flat on the right with its blank inside showing. The first page is visible underneath.
4. **Riffle, 0.4 s.** It starts just before the cover settles. About six pages turn, one starting every 70 ms or so, with up to three in the air at once. Each page bends: it is held at the spine, and its free edge trails behind.
5. **Land.** During the riffle, the camera moves from tilted to straight on and zooms in. The last page settles as the spread fills the screen. A soft shadow stays along the centre fold.

**Closing, 0.3 s.** The menus go first. The spread shrinks towards its slot while the right half folds over to become the front cover. The shelf brightens, and the cover lands exactly in its slot.

**Turning a page** isn't in the video. This is what I want:

- The page follows my finger from the point where I grabbed it.
- When I let go, position and speed decide whether it completes or falls back. It keeps the finger's speed.
- I can catch a page that is still moving. Quick flicks can put several pages in the air.
- A tap near the left or right edge turns one page. A tap in the middle shows or hides the menus.
- Support left-to-right books too, as a setting per book.
- With "Reduce motion" on, books and pages change without 3D motion.

**On the DC1** nothing may depend on colour. Check on the device that page shadows don't show bands and that fast pages don't smear.

## Order of work

Take the riskiest unknown first. Don't start a gate until the one before it passes. If a gate fails, stop and tell me what you found and what you would do instead.

1. **Gate 1: the base runs.** An unchanged blood-native app builds, installs and responds to touch on the DC1, in debug and in release. Record the Android version, CPU type, OpenGL ES version, screen size, density and measured refresh rate.
2. **Gate 2: a custom view appears.** Blood shows a native view that draws one textured triangle over the shelf, with the shelf visible around it. A prop reaches the view, and an event from the view reaches Blood as a `Msg`. Test this in a release build too.
3. **Gate 3: the flip feels right.** A throwaway prototype on the DC1 with the opening and a page I can drag, using generated pages. Measure its frame times. **Then stop and let me try it.** How it feels is my call.
4. **Milestone A.** Design the book view's contract, then build import, shelf, opening, page turning, closing and saved position.
5. **Milestone B.** Bring the book view to iOS.

Build these before the features that need them:

- **A test book.** A script that generates CBZ files with large page numbers, a clear left and right side, and mixed JPEG, PNG and WebP pages. Include a damaged file, a wide double page, an odd page count, and names that sort wrongly as text (`2.jpg`, `10.jpg`).
- **A pure motion core.** Page position, bend and release decisions are functions with no drawing and no clock of their own. Test them on the Mac. Save their inputs and outputs as a shared file, and make Kotlin and Swift both match it.
- **A frame-time log inside the renderer.** Android's standard frame statistics may not count an OpenGL surface.

Load pages off the main thread, at screen size, and keep only the pages near the current one at full size. A damaged page shows as a damaged page. It doesn't crash the book.

## Added on 24 December

"great we also need to add filter/search/sort, pages read so far! [...] make sure to use https://aiforui.dev/skills for the ui in that!"

- On the shelf I can search, filter and sort my books, and see how many pages I have read so far.
- Its interface follows Emil Kowalski's skills: look at how good apps solve it, build a few versions I can flip through, build the one I pick, then try to break it and review its motion.
- None of it may disturb the opening and closing. It belongs to both milestones, because the shelf is the same on Android and iOS.

## Added on 25 December

"great make sure to create a github project for it!"

- The project has a private repository on GitHub. Only `main` goes there, and only what is finished.
- What the rules keep out of git stays out of it: real manga, the reference video, evidence, generated projects.

## Rules

- Start a git repository here and make small commits. Push only to my own private repository (see "Added on 25 December"). Never open an issue or pull request, or publish anything, including to blood-native.
- Put the blood-native copy in `vendor/blood-native`, without its own `.git` folder, and commit it unchanged first. Make each change to it in its own commit, so our changes are easy to see.
- Keep `reference/`, generated native projects and any real manga out of git.
- You may install packages inside this project, let Gradle and CocoaPods download what the build needs, and install and run this app on the DC1. Ask before you install anything system-wide.
- On the DC1, don't change settings, remove other apps, or delete files you didn't create.
- If the DC1 isn't connected, use a regular Android emulator (Pixel 9) for the gates and don't wait for the DC1. Report those results as not yet confirmed on the DC1, and repeat them there when it is connected. Milestone A is only done on the real DC1.
- "It compiles" is not proof. For each check, show a screenshot, a recording or a measured number from the device.

## Report

At each gate and milestone, tell me in plain words: what works on the device, the evidence, the frame times, what you decided and why, and what is still open.
