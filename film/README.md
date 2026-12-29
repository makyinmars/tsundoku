# Tsundoku — launch film

A 32.5-second monochrome launch film for Tsundoku, authored and rendered in [Bloodshot](https://github.com/anomalyco/bloodshot) (Bloodshot 0.1.1 / Blood 0.0.23).

- **Watch:** `tsundoku.mp4` — 1920×1080, 60 fps, 32.50 s, H.264 High + AAC stereo 48 kHz
- **Read:** `storyboard.png` — 18-frame shot board; `poster.png` — end-card still
- **Listen:** `tsundoku.wav` — 48 kHz / 16-bit stereo master, −16.51 LUFS, −2.10 dBTP
- **Source:** `bloodshot/main.blood`, `bloodshot/shots.blood`, `bloodshot/audio.blood`
- **Proof:** `qa/qa-final.json`, `qa/verify-final.json`, `qa/audio-spectrogram.png`
- **Production record:** `production/TREATMENT.md`, `TIMING_V2.md`, and the two Neon review passes

## How it was made

**Orchestration and direction: Google Gemini 4 Neon (xhigh)**, run through the Antigravity CLI (`gemini-4-neon-xhigh --effort xhigh`).
Neon wrote the creative treatment and shot plan, then reviewed the first rendered stills (7.5/10, conditional GO with six concrete fixes), then reviewed the revised stills (9/10, GO, no blocking visual defects).

**Implementation: DeepSeek V4.1 workers** scouted and proved the Bloodshot authoring path, built the first-pass picture and original score, and analyzed the app footage. The lead DeepSeek agent integrated the edits, locked the corrected frame timings from `FOOTAGE.md`, folded in both Neon review passes, and ran the final verification/QA loop.

The film uses only the two true constant-60 fps iPad simulator recordings (`evidence/milestone-b/ipad-open-turn-close.mp4` and `3-turn.mp4`). It does not use the real Daylight DC1 footage or real manga.

## The film

Strict monochrome: paper `#F4F2EC`, ink `#141414`, secondary ink `#404040`, muted-on-dark `#C4C4C2`. No color, gradients, glass cards, or simulated terminals.

| Time | Shot | What happens | On-screen copy |
|---|---|---|---|
| 0.00–3.75 | Cold open | Center spine rules draw; 積読 rises in Hiragino Mincho W6; `tsundoku` + italic `(n.)` lock up; the gloss enters at 0.90 s and settles at 1.20 s. | 積読 · **tsundoku** *(n.)* · Buying books and leaving them unread. |
| 3.75–7.50 | Shelf | Framed, chrome-cropped shelf plate (src 0.20 s) with a slow 1.00→1.02 drift; eleven-spine mark on the left rail. | 01 / SHELF · Eleven books. · Ten not started. |
| 7.50–10.00 | Lift & flipbook riffle | The plate springs to centered hero. Live lift/cover tilt plays src 0.45→0.90 s, then four held riffle poses (src 0.90 → 1.36 → 1.48 → 1.60 → 1.88) land on clean spread 41\|40 from 9.50 s. Sound: lift 7.62, cover air 8.23, page clacks 8.35/8.725/9.10, settle 9.50. | *(none)* |
| 10.00–12.50 | Ink intertitle | Full ink plate with a thin center gutter; headline rolls up at 56 pt; subline in off-white. | **Pages follow your finger.** · Drag, catch, or flick. |
| 12.50–17.50 | Turn | `3-turn.mp4` src 8.20→11.95 s: page is dragged up, held folded mid-air showing 63\|62, then pulled back to 61\|60. Left rail state drum enters with the action. | 02 / TURN · DRAG (12.55) → CAUGHT (13.30) → REVERSED (14.20) |
| 17.50–20.00 | Flick | `3-turn.mp4` poses 61\|60 → 63\|62 → 65\|64 → 67\|66, stepped on the clack hits at 17.90 / 18.35 / 18.80 s, then held. | 03 / FLICK |
| 20.00–23.75 | Return | Center hero plays the fold from `ipad-open-turn-close.mp4` src 18.35→19.50 s (fold 20.73, cover lands 20.92). A declared hard cut at 21.15 s lands on the two-column callback layout holding the clean 67-page shelf (src 19.60 s); left copy rises in. | 04 / RETURN · 41 → 67 / pages read. · Ten still / waiting. |
| 23.75–28.75 | Colophon | Ink ground, 1 pt spine rule at x = 480; two balanced columns revealed by left-to-right ink sweeps, then held. | **One shelf.** / **Nothing else.** — Local CBZ only / No accounts · No network · No analytics / Daylight DC1 & iPad · Written in Blood |
| 28.75–32.50 | End card | Paper mat; icon settles to 108 pt; wordmark centered on the icon axis with 積読 hanging right; tagline settles. True read hold from 29.18 s. | **Tsundoku** 積読 · A manga reader for one. |

## Sound

Original score and foley, synthesized in Bloodshot's `audio.Score` + `MixGraph` and mastered once. No voiceover, no samples, no room tone/hiss. 96 BPM, D pentatonic, 13 bars = 32.5 s exactly.

- **Bars 1–3 (0–7.5 s):** wood modal ticks and upright-bass pizzicato (Karplus–Strong) establish the frame.
- **Bars 4–8 (7.5–20 s):** nylon-guitar 8th-note ostinato, understated Braun-kit kick/rim/hat, soft glass bloom; foley (felt lift, paper air, page clacks, drag/reverse friction, three flick clacks) sits frame-accurately on the footage reframes.
- **Bars 9–11 (20–27.5 s):** drums drop out for the fold and shelf payoff; one decisive hardcover snap at 20.92 s; upright bass and nylon chords carry the colophon.
- **Bars 12–13 (27.5–32.5 s):** final D–A open chord at 28.75 s, soft settle tap at 29.05 s, natural decay faded to digital silence by 31.80 s.

Measured master: **−16.51 LUFS**, **−2.10 dBTP**, LRA 10.38 LU, 0 clicks, 0 clipped samples, silent head/tail, all 11 audio checks pass. Audio was checked with BS.1770 meters, QA, and the spectrogram; it was not auditioned through speakers during this run.

## Flash safety and the final timing pass

The first full render exposed a real photosensitivity issue: the continuous 6-page riffle, the continuous 3-flick sequence, and the spring glide of the high-contrast shelf card produced large-area WCAG flash violations (peak 11/8/8 flashes per second in local windows). Bloodshot's post-process `image flash-limit` was tested and rejected because it left visible blotches on the manga art.

The film was re-timed instead:

- the opening riffle became a four-step held flipbook after a live lift;
- the multi-page flick became four held spreads stepped every 0.45 s;
- the shelf return uses a declared cut at 21.15 s instead of sliding the high-contrast card across the frame;
- copy/type-only holds are declared in `Scene.holds` so still reading beats are intentional.

Final QA result: **passed** (picture and audio), **0 flash violations**, **5 localized small-patch warnings** (peaks 4–6/s, covering 2.4–5.4% of a local window — below the 25% WCAG fail area; all in page-turn/shelf motion), **0 frozen spans** outside holds, 0 low-luma spans. `--strict-peak` and `--strict-small-patch` would still flag those localized patches; they are warnings, not area violations.

## Verification

Run from a Bloodshot checkout with the Tsundoku folder placed at `src/examples/flagship/tsundoku/` (the source paths inside `main.blood` / `shots.blood` are absolute to this machine):

```sh
export BLOOD_CC=/usr/bin/clang
export SDKROOT="$(xcrun --show-sdk-path)"

./scripts/bloodshot verify tsundoku --json
./target/tsundoku --lint --json          # clean: true, 1950 frames, 0 findings
./scripts/bloodshot render tsundoku target/tsundoku.mp4 --preset print
./target/tsundoku --audio-out target/tsundoku.wav --json
```

Final recorded results (`qa/`):

- **Verify/lint:** clean over all 1,950 frames; 0 motion, contrast, overflow, overlap, font, or audio findings; 0 warnings; min font 12.5 pt; peak quads 12.
- **Delivered MP4:** H.264 High, yuv420p, BT.709, 1920×1080, 60/1 fps, 1,950 frames, 5.26 Mbps video; AAC LC 48 kHz stereo, 257.6 kbps; 32.500 s; 22,477,966 bytes (5.53 Mbps overall).
- **QA command:** `./scripts/bloodshot qa --video tsundoku.mp4 --audio tsundoku.wav --strict-health --hold … --json` (the 14 holds are listed in `bloodshot/main.blood`).
- **QA:** `passed: true`; picture `passed: true` (0 flash violations, 5 small-patch warnings, 0 frozen outside holds); audio `passed: true` (all checks true).

## Known limits

- The film is built from iPad simulator test-book footage (synthetic cat manga), not real manga or the DC1. Re-capturing a real DC1 sequence would need its own edit.
- Bloodshot source paths are absolute under `/Users/franklin/Development/blood/tsundoku`; move the project and update `IPAD_VIDEO`, `TURN_VIDEO`, and `ICON_PNG`.
- Only `film/tsundoku.mp4` is let through the repo's `*.mp4` rule, by an explicit exception in `.gitignore`. The raw `evidence/` and `reference/` folders stay out of git.
- The score was verified by meters, spectrogram, and QA, not by ear in this run.
