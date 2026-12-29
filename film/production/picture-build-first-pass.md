# Tsundoku launch film — picture build report

Status: **DONE** — 32.50 s / 1,950 frames, 1920x1080 @ 60 fps, 960x540 pt, CanvasSpec { deep: true, ..hd1080p60() }, auto_glide true. Build, stills, picture lint and CPU verify are clean.

## Files (all under /private/var/folders/sy/9v7vv_hn7_zcchvtllb6ny0r0000gn/T/opencode/bloodshot/src/examples/flagship/tsundoku/)

- `main.blood` (111 lines) — namespace `bloodshot.tsundoku`, asset/font constants, `build_scene` (Seq beats for the 9 shots, cuts, holds, fonts, images, audio clip), `run` (FilmParams, font registration via `register_font_face` for HiraMinProN-W6/W3 and `register_font_file` for Georgia Italic, both VideoSources opened once in `run()` with `defer close()`, audio written/attached only when `opts.uses_audio()`), `main`.
- `shots.blood` (475 lines) — palette, timing/crop constants, measured metrics, `@derive(Copy) Rig` (two `VideoPlate`s, 48 bytes), `Painter` impl, framed-plate helper (layer + `video_clipped` + `LayerEffect.frame` + `LayerEffect.grade` sat 0.0 / contrast 1.03), clipped-rise text helpers, per-shot draw routines for Shots 1–9.
- `audio.blood` — NOT touched by picture work. The audio worker replaced the stub during this task; `run()` calls `write_soundtrack("target/tsundoku_score.wav")` only for audio-using commands. Verified integration with a `--audio-out` smoke test (32.50 s, 1,560,000 frames @ 48 kHz stereo).

Only these files were modified; engine/pkg/scripts/tools untouched.

## What works (mapped to TREATMENT.md / TIMING.md)

1. **0.00–3.75 Cold open on paper** — 1 pt spine rule segments draw in (0.05–0.45); 積読 (HiraMinProN-W6, slot 16, 88 pt, ink) rises through a line mask 0.25–0.80; `tsundoku` (SF Bold 42) + Georgia Italic `(n.)` (slot 18) baseline lockup 0.80–1.18; gloss `Buying books and leaving them unread.` (SF Regular 20, #404040) settles exactly at 1.30; holds.
2. **3.75–7.50 Shelf** — paper mat; framed `ipad-open-turn-close.mp4` plate held at src 0.20 s, chrome-cropped (top 3.6% / bottom 2.8%), aspect-correct 632x411.08 at x 280..912, y 64..475, r 12 pt / 1 pt ink border / shadow 0.14 dy 7 pt soft 16 pt (physical px = 2x), sequential 1.00→1.02 scale drift; left rail x=48: `01 / SHELF` (SF Mono 12.5, +0.08em), `Eleven books.` (#404040) and `Ten not started.` (ink) at 34 pt Bold, 11-spine progress mark (1 ink + 10 faint).
3. **7.50–10.00 Lift/Open** (no cut at 7.50) — left copy exits 7.50–7.70 upward through per-line masks (Ease.exit), bars collapse; plate expands from the drifted Shot-2 rect to centered hero 780x507.34 at (90, 16.33) via `spring01(..., spring_camera())`; video plays source 0.30 + (t − 7.50) s and holds src 2.40 from 9.60 to 10.00. No overlaid copy.
4. **10.00–12.50 Ink intertitle** — #141414 ground, #404040 gutter rule segments; headline `Pages follow your finger.` (SF Bold 44, paper) via `TextReveal.RollUp` at 10.05; sub `Drag, catch, or flick.` (SF Medium 18, #A3A3A3) via RollUp at 10.28, settled ~10.85; holds.
5. **12.50–17.50 Drag & reverse** — centered hero plate 704x474.27 (x 136..840, y 32.86..507.14; source-aspect crop of 3-turn.mp4 to the clean page spread x 88..2273, y 84..1556, aspect 95:64), playing src 4.30→9.30; saturation 0.0 turns the orange touch dot neutral grey; tag `02 / TURN`; bottom-left state drum: persistent masked words **DRAG** (13.30) → **REVERSE** (14.35) → **RELEASE** (16.30) with 1 pt hairline and 3 phase ticks (active tick ink). No opacity fades on text, no overlap with the plate.
6. **17.50–20.00 Multi-page flick** — hero plate 716x482.36 (x 148..864, y 28.82..511.18) with 1.06x source punch-in about crop centre (≈1.08x closer than Shot 5 overall), playing src 11.75→14.25; tag `03 / FLICK`; holds 67|66 from ~18.68.
7. **20.00–23.75 Fold back + payoff** — centered hero 780x507.34 playing src 18.40→20.55 (film 20.00→22.15) then holding 20.55; at 21.15 the plate glides to Shot 2's 2-col rect via `spring01(..., spring_smooth())`; left rail reveals `04 / RETURN`, `41 → 67 pages read.` (arrow glyph renders), `Ten still waiting.` staggered 21.38–21.78. Locked mapping puts clean spread at 20.70, fold 20.75, bright shelf "67 pages read" 20.80, clean shelf from 20.90 — the audio proof-stamp at 20.85 lands on the bright shelf.
8. **23.75–28.75 Colophon on ink** — 1 pt spine rule at x=480; left col x=80, SF Bold 34 paper: `One shelf.` (23.85) / `Nothing else.` (24.15); right col x=516: `Local CBZ only` (SF SemiBold 17 paper, 24.375), `No accounts · No network · No analytics` and `Daylight DC1 & iPad · Written in Blood` (SF Regular 16, #A3A3A3, 24.875 / 25.375). Middle dots render. All settled by 25.635; still hold 25.64–28.75.
9. **28.75–32.50 End card on paper** — app icon (`film/assets/icon.png` via Scene.images slot 1, 96x96 pt at y=150, r 22 pt, faint #D6D3CA edge, shadow 0.16 dy 8 pt soft 14 pt) settles 28.75→29.69 with `spring_settle()`; lockup `Tsundoku` (SF Bold 48, ink) + `積読` (HiraMinProN-W3, slot 17, 20 pt, #404040, baseline-aligned) 29.02–29.44; tagline `A manga reader for one.` (SF Regular 15, #404040) 29.34–29.62; true still from 29.70.

Scene finishing: `CinemaGrade { print_tooth: 0.32, grain: 0.012, vignette: 0.07, ..CinemaGrade.none() }.with_grain_frame(sample.frame, 0)` every frame. All motion is a pure function of `sample.t_ns`; scene switches on `t >= cut_ns`.

Cuts: 3.75, 10.00, 12.50, 17.50, 20.00, 23.75, 28.75 s (no cut at 7.50).
Holds: [1.30, 3.75), [9.60, 10.00), [10.90, 12.50), [18.68, 20.00), [22.35, 23.75), [25.64, 28.75), [29.70, 32.50).

## Stills inspected

- Hero stills (1920x1080, 16-bit PNG): `/private/var/folders/sy/9v7vv_hn7_zcchvtllb6ny0r0000gn/T/opencode/bloodshot/target/tsundoku-stills/` — f60, f150, f300, f350, f420, f500, f530, f650, f760, f880, f990, f1050, f1120, f1200, f1260, f1330, f1450, f1580, f1700, f1800, f1870, f1949 (22 stills).
- Transient QA stills (`target/tsundoku-qa/`) rendered at 130 frames across every reveal/exit/glide (f4–f1949) and inspected as contact sheets `…/tsundoku-film/scratch/picture/qa/s1.jpg` … `s9.jpg`.
- 1:1 crops inspected for kanji/type rendering, plate edge/shadow, state block, tags, colophon, and icon/wordmark: `…/scratch/picture/crop_f300_rail.png`, `crop_f300_plate.png`, `crop_f650.png`, `crop_f880_state.png`, `crop_f1120_tag.png`, `crop_f1800.png`.
- Visual findings: 積読 renders in Hiragino Mincho (no tofu) in Shot 1 and Shot 9 (W3 face visibly lighter); iPad status bar and home bar absent in every plate; 3-turn orange dot is neutral grey; borders/radii/shadow crisp; middle dots and `→` render; paper grain/texture subtle and type stays crisp; fixed a tag/plate overlap in Shots 5–6 by shifting plates right.

## Lint / verify output (final)

Commands (with `BLOOD_CC=/usr/bin/clang SDKROOT="$(xcrun --show-sdk-path)"` prefix for build/verify):

- `./scripts/bloodshot build tsundoku` → ok, `target/tsundoku`.
- `./target/tsundoku --lint --json` → `clean: true`, frames 1950, elapsed 226 ms, findings all 0 (motion, pad, dropped, gpu_cap, missing_scene_font, clip, clip_close_race, overflow, overlap, zero, contrast, text_jitter, blur_strobe_risk, blur_snap_ghost, oscillations, audio), warnings [], audit: word_collisions 0, pill_crowding 0, min_font_pt 12.5, peak_quads 12, peak_tris/strokes/shader_rects 0, max_shutter_step_px 1.95, max_frame_step_px 62.49 (≈31 pt/frame, Shot 2→3 rail exit at its last frames). Audio QA passes (-16.51 LUFS, -2.10 dBTP).
- `./scripts/bloodshot verify tsundoku --json` → `clean: true`, frames 1950, 0 findings, 0 warnings, same audit; audio_qa passed (48 kHz, 32.5 s, -16.51 LUFS, -2.10 dBTP, 0 clicks/clips, silent head/tail).
- `./scripts/bloodshot lint src/examples/flagship/tsundoku/main.blood src/examples/flagship/tsundoku/shots.blood` → zero findings for the tsundoku files (fixed earlier advices `unused_needs`, `large_copy_struct`, `lex_stutter_type` by moving measured metrics to constants and renaming `TsundokuRig` → `Rig`).
- `./target/tsundoku --audio-out target/tsundoku_score_test.wav --json` smoke test → wrote 32.50 s stereo WAV (1,560,000 frames @ 48 kHz); test file removed afterwards.

## Deviations, judgement calls, risks

- **Plate geometry**: source aspect ratios preserved. iPad crop aspect 0.65044 h/w; 3-turn crop aspect 64/95 = 0.67368 h/w. Shot 3/7 hero = 780x507.34 (y 16.33..523.67, only 16 pt top/bottom margin; shadow tail clips at frame bottom where its fade is already ~1% alpha). Shot 5 plate is 704x474.27 at x=136..840 (not 760x496) and Shot 6 is 716x482.36 at x=148..864 (not 790x510) so tags/state labels clear the plate; Shot 6 adds a 1.06x source punch-in to read as ~1.08x closer. The 3-turn plate crops out the pillarbox bars and simulator A/B/C/D + caption margins, showing only the clean page spread.
- **Exit/reveal technique**: text enters/exits by clipped vertical rises (Ease.snap) with tracked nodes kept alive for the whole shot (masked at ±lift) instead of opacity fades, so picture lint reports 0 pop-in/pop-out and contrast stays clean. Shot 5's state word uses three persistent masked words rather than `draw_slot_roll` for the same reason. Shot 4 uses `TextReveal.RollUp`; Shot 8 uses clipped rises so the hold starts at an exact 25.64 s.
- **Metrics as constants**: rig is only the two VideoPlates (Copy, 48 bytes) to satisfy the 64-byte copy-struct lint advice; exact advances/base spans for the system fonts were measured once (`exact_advance` / `TypeBox.measure`) and stored in `shots.blood` (W_*, BASE_*, TB_BOLD44, TB_MED18). Fonts are still registered in `run()` and declared in `Scene.fonts`; if a different machine ships different system faces, lockup centring could shift by fractions of a point.
- **Grade**: kept the requested print_tooth 0.32 / grain 0.012 / vignette 0.07. At 1:1 the paper fiber and dark-card grain are visible but do not hurt type clarity; corners darken subtly. If the integrator wants cleaner ink cards, lowering print_tooth to ~0.2 is the first knob.
- **Fastest move**: Shot 2→3 rail exit with Ease.exit reaches ≈31 pt/frame on its last masked frames (max_frame_step_px 62.5 physical px); lint raises no jump/teleport/strobe findings. Can be softened by lengthening the exit or lowering the lift if desired.
- **Not rendered**: no full 60 fps video (left to integrator). `./scripts/bloodshot check` (repo-wide gate) was not run; it also includes unrelated scratch files (e.g. `src/examples/studies/atsmoke.blood`), so only the film-scoped build/lint/verify and targeted `bloodshot lint` on our files were used as acceptance.
- **Asset dependency**: absolute media/font paths are macOS-local as specified (Hiragino Mincho TTC, Georgia Italic, milestone-b mp4s, film/assets/icon.png).
