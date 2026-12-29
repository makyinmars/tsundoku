# TSUNDOKU — Launch Film Creative Treatment & Shot Plan

## 1. Title & Concept

**Title:** *Tsundoku* (working subtitle: *Eleven Books, Ten Unread*)  
**Runtime:** 32.5 seconds (1,950 frames @ 1920×1080, 60 fps; 13 bars at 96 BPM)

**Logline:** Structured as a quiet Japanese monograph colophon rather than a startup ad, the film opens on the dictionary confession of *tsundoku* (積読 — buying books and leaving them unread), proves it on a real shelf showing ten untouched volumes, and then lets one book physically lift, riffle, bend, reverse mid-air, and fold back into its slot.

**Why it is unmistakably Tsundoku:** Every visual joke and proof point comes from the real app itself—the shelf literally reads `All 11 / Reading 1 / Not started 10`, the hero cover is stamped `積読`, and the counter ticks honestly from `41` to `67 pages read` when the book closes. Pure monochrome ink on warm paper stock, zero hype copy, and physical bookbinding rhythm make it feel built for one reader on a Daylight DC1.

---

## 2. Look & Feel

### Palette (strict monochrome + warm paper mat)
Matches `app/src/shelf.blood` directly, adding one warm unbleached-stock mat so the `#FFFFFF` tablet screen reads as a physical sheet without boxes or glow:
- **Paper Mat (stage ground):** `#F4F2EC` (warm reflective e-paper / book stock)
- **App Paper (footage white):** `#FFFFFF`
- **Primary Ink (ground on dark cards / primary type):** `#141414`
- **Secondary Ink (captions / body):** `#404040`
- **Faint Ink (folio numbers / rules on light):** `#8C8C8C`
- **Dark-Card Rule / Muted Type:** `#404040` (rules), `#A3A3A3` (secondary copy on `#141414`)
- **Zero accent colors, zero gradients, zero neon, zero glassmorphism, zero fake terminals.**

### Typography (verified macOS system faces)
- **Primary grotesque (UI, headlines, wordmark, manifesto):** Apple SF Pro via built-in `ui.FACE_BOLD` (headlines/wordmark, tracking `-0.03em`), `ui.FACE_SEMIBOLD` (subheads, `-0.02em`), `ui.FACE_MEDIUM` / `ui.FACE_REGULAR` (body, `0.0em`), `ui.FACE_TABULAR_MONO` (folio tags & counters, `+0.08em` uppercase).
- **Kanji display (`積読`):** Hiragino Mincho ProN via `register_font_face("/System/Library/Fonts/ヒラギノ明朝 ProN.ttc", "HiraMinProN-W6", 16u8)` (hero kanji) and `"HiraMinProN-W3"` in slot `17u8` (end-card mark). Both are already verified in Bloodshot's test suite.
- **Dictionary italic (`n.`):** `/System/Library/Fonts/Supplemental/Georgia Italic.ttf` in slot `18u8`.

### Grid & Recurring Graphic Device
- **Canvas:** 960×540 logical points (2× backing scale → 1920×1080 px). Outer safe margin: `48 pt` horizontal, `32 pt` vertical.
- **Recurring motif — The Gutter Spine:** A crisp `1 pt` vertical hairline at `x = 480 pt` (book-fold centerline) anchors typographic spreads (Shots 1, 4, 8), echoes the real manga center gutter in the footage (Shots 3, 5, 6), and divides specimen mats into an asymmetric editorial left rail (`x = 48..252 pt`) plus framed tablet sheet (`x = 280..912 pt`) in Shots 2 and 7.
- **Alternating spreads:** Paper (`#F4F2EC`) and Ink (`#141414`) acts alternate like turned manga spreads, kept to single hard cuts so luminance flashes never exceed 1/s.

### Footage Framing, Grade & Texture
- **Use only the two constant-60 fps upright recordings:** `evidence/milestone-b/ipad-open-turn-close.mp4` (`1180×820`, 60 fps) and `evidence/milestone-b/3-turn.mp4` (`2360×1640`, 60 fps). **Do not** use `2-open.mp4` or `4-close.mp4` (variable ~13–15 fps, 90° rotated) or DC1 captures (copyrighted commercial manga).
- **Clean chrome crop:** On `ipad-open-turn-close.mp4`, clip out the iPad status bar (top `3.6%`) and home indicator (bottom `2.8%`) via `Stage.video_clipped`, keeping 100% of the `Tsundoku` header and shelf grid.
- **Physical sheet framing:** Wrap every video plate in a pre-comp layer with `LayerEffect.frame(LayerFrame { radius_px: 24.0, border_width_px: 2.0, border: #141414, shadow_alpha: 0.14, shadow_dy_px: 14.0, shadow_softness_px: 32.0 })`.
- **Monochrome unifying grade on video layers:** Apply `LayerEffect.grade(LayerGrade { saturation: 0.0, contrast: 1.03 })` to every video plate. This harmonizes contrast with `#141414` ink and cleanly turns the orange iOS simulator touch dot in `3-turn.mp4` into a subtle neutral-grey thumb shadow.
- **Finishing pass:** `CinemaGrade { print_tooth: 0.32, grain: 0.012, vignette: 0.07, bloom_intensity: 0.0, halation_intensity: 0.0, ca_px: 0.0 }.with_grain_frame(sample.frame, 0)` on a `deep: true` canvas—giving real paper fiber and subtle monochrome stock grain with zero electronic bloom.

### Motion Principles
- **Paper inertia, never rubber:** `Ease.snap()` for text rises and editorial reveals; `spring_camera()` for tablet frame expansions/shifts; `spring_settle()` for the closing book icon; `Ease.whip()` only on fast clean wipes. Never use `Smoothstep`/`smoother` on spatial motion.
- **Motion blur:** Keep default `ShutterMode.Auto` (180°, Hann). Add `LayerEffect.directional_blur(DirectionalBlur.bridge_taps(...))` on any layer traveling `> 24 px/frame`.
- **Let real animation breathe:** Zero overlaid copy during the 3D book lift/riffle (Shot 3).

---

## 3. Sound Direction

**No voiceover.** The picture, concise copy, and tactile paper sound carry the film completely.

- **Tempo & Harmonic World:** **96 BPM** (`0.625 s`/beat, `2.50 s`/bar; 13 bars = `32.50 s`, exact integer 150 frames/bar). Key of **D pentatonic / D minor** (`audio.Key.pentatonic(2u8)`). Mood: quiet Japanese studio minimalism—close-mic'd wooden resonators, muted nylon/upright-bass plucks, and genuine acoustic air between notes.
- **Score (`audio.Score` DSL):**
  - *Bars 1–3 (`0.0–7.5 s`):* Sparse pulse—single dry wood modal ticks (`Score.modal_hit`, `ModalMaterial.Wood`) on beats 1 and 3.5, plus soft Karplus-Strong upright-bass pizzicato (`PluckSpec.upright_bass`) anchoring the bar downbeats.
  - *Bars 4–8 (`7.5–20.0 s`):* Warm momentum as the book opens and pages fly—gentle `PluckSpec.nylon_guitar` 8th-note ostinato alternating L/R, understated `Rack.braun_kit()` muted kick (`vel: 0.45`) on 1 & 3, and soft brushed rim clicks.
  - *Bars 9–11 (`20.0–27.5 s`):* Strip percussion back out on the close (`20.0 s`), leaving resonant nylon fifths and bass root through the colophon.
  - *Bars 12–13 (`27.5–32.5 s`):* Final D-A open harmonic chord at `28.75 s` (`Score.string_pluck` pair + soft `glass_fm_pluck` fifth), decaying naturally to **true digital silence** by `31.8 s`.
- **Tactile Foley (`audio.sfx.Track`, mixed in `MixGraph` with `room_tone_dbfs: .None`):**
  - **Cover lift (`7.60 s`):** Soft felt/board thump (`Track.strike(ModalMaterial.Felt, 130.0)`).
  - **Cover swing (`8.10 s`):** Short paper-air sweep (`Track.friction(..., 180.0, 420.0, 1400.0, -0.25, 0.35)`).
  - **6-page riffle (`8.35–8.85 s`):** Decelerating 6-hit wood/paper flutter (`Track.clack(..., 6u32, 460.0)` layered with light `Track.friction` L→R).
  - **Spread land (`8.90 s`):** Gentle matte book-open settle (`Track.strike(ModalMaterial.Felt, 95.0)`).
  - **Drag / catch / reverse (`13.30–16.80 s`):** Two directional `Track.friction` sweeps tracking exact page motion—L→R on the drag (`13.30 s`), R→L softer pull on the mid-air reverse (`14.25 s`), crisp L→R flick on the release (`15.80 s`).
  - **Multi-page flick (`17.75–18.75 s`):** Rapid 3-step `Track.clack(..., 3u32, 260.0)` + airy triple `Track.friction` L→R.
  - **Book close into slot (`20.50–20.95 s`):** Quick fold `Track.friction` R→L into a decisive hardcover wood-and-felt snap (`Track.proof_stamp(..., FoleyLevel.Accent)` at `20.95 s`—the emotional button of the film).
- **Master:** Single BS.1770-4 bounce via `MixGraph` targeting **`-16.5 LUFS`**, **`-1.6 dBTP`** ceiling, strictly **zero** synthetic hiss or room-tone bed.

---

## 4. Shot-by-Shot Timeline (32.50 s · 1,950 frames @ 60 fps)

| # | Film Time (Beats) | Visual & Source Footage | Verbatim On-Screen Copy | Transition | Sound Cue |
|---|---|---|---|---|---|
| **1** | `0.00–3.75 s` (B0–6) | **Cold Open — Lexicon.** `#F4F2EC` paper mat. `1 pt` vertical spine rule draws down center (`x=480`). Above center: large `積読` (`HiraMinProN-W6`, `88 pt`, `#141414`) rises cleanly through line mask (`0.25–0.80 s`). Below: phonetic & gloss settle by `1.30 s`, held `2.45 s`. | `積読`  <br> `tsundoku` *(n.)* <br> `Buying books and leaving them unread.` | Hard cut on `3.75 s` | Clean wood modal tick at `0.25 s`; upright-bass D2 root at `0.625 s`. |
| **2** | `3.75–7.50 s` (B6–12) | **The Confession — Shelf.** `#F4F2EC` mat, asymmetric 2-col spread. Right (`x=280..912, y=64..476`): `ipad-open-turn-close.mp4` **held at `t_src = 0.20 s`** (chrome-cropped, `LayerEffect.frame`), showing `41 pages read` & `Not started 10`. Gentle `1.00→1.02` scale drift. Left rail (`x=48..252`): folio tag + headline + hairline pointing to `Not started 10`. | `01 / SHELF` <br> `Eleven books.` <br> `Ten not started.` | Continuous into Shot 3 (no cut) | Soft wood pulse on `3.75 s`; crisp dry tap click (`Track.key_press`) at `7.45 s` motivating the lift. |
| **3** | `7.50–10.00 s` (B12–16) | **Lift, Swing & Riffle.** Left copy exits cleanly (`7.50–7.70 s`). Tablet frame expands (`spring_camera()`) to centered hero (`w=780, h=510`). **`ipad-open-turn-close.mp4` plays `t_src = 0.40 → 2.40 s`** (`7.50–9.50 s`, 1.0×): cover `積読` lifts off slot, shelf dims, swings open, riffles 6 pages, lands full spread `41\|40`. **Hold `t_src = 2.40 s`** (`9.50–10.00 s`, avoids `2.65 s` source splice). | *(None — let the motion hold the frame.)* | Hard cut on `10.00 s` | Felt lift (`7.60 s`), paper swing (`8.10 s`), 6-hit `clack` riffle (`8.35–8.85 s`), matte settle (`8.90 s`); nylon ostinato enters on `8.90 s`. |
| **4** | `10.00–12.50 s` (B16–20) | **Intertitle — Tactile Physics.** `#141414` ink plate, subtle `#404040` center gutter rule. Centered bold headline (`44 pt`, `#F4F2EC`) via `RollUp` (`10.05–10.45 s`), sub-line (`16 pt`, `#A3A3A3`) settled by `10.65 s`, held `1.85 s`. | `Pages follow your finger.` <br> `Drag, catch, or flick.` | Hard cut on `12.50 s` | Low wood downbeat + bass pulse at `10.00 s`; brief 200 ms breath before `12.50 s`. |
| **5** | `12.50–17.50 s` (B20–28) | **Drag & Mid-Air Reverse.** `#F4F2EC` mat, centered hero (`w=760, h=496`, monochrome `saturation: 0.0`). **`3-turn.mp4` plays `t_src = 4.30 → 9.30 s`** (`1.0×`): spread `61\|60` → page `61` dragged across spine (`~13.3 s`), **caught and pulled back** onto `61\|60` (`~14.3 s`), then released cleanly into `63\|62` (`~16.2 s`). Tiny bottom-left margin tag steps via `SlotRoll`. | `02 / TURN` <br> `DRAG` → *(14.25 s)* `REVERSE` → *(15.80 s)* `RELEASE` | Hard cut on `17.50 s` | Directional `Track.friction` sweeps L→R (`13.30 s`), R→L (`14.25 s`), crisp L→R (`15.80 s`) synced to exact page curve. |
| **6** | `17.50–20.00 s` (B28–32) | **Multi-Page Flick.** `#F4F2EC` mat, subtle `1.08×` closer punch-in centered on spine gutter (`w=790, h=510`, clipped cleanly). **`3-turn.mp4` plays `t_src = 11.75 → 14.25 s`** (`1.0×`): quick flicks launch multiple pages into the air at once (`67 \| 66 mid-curl \| 64`), landing cleanly on spread `67\|66`. | `03 / FLICK` | Hard cut on `20.00 s` | Triple rapid `Track.clack` + airy triple `Track.friction` (`17.75–18.75 s`); bass holds tension into Bar 9. |
| **7** | `20.00–23.75 s` (B32–38) | **Fold Back & Counter Payoff.** `#F4F2EC` mat, centered hero (`w=780, h=510`). **`ipad-open-turn-close.mp4` plays `t_src = 18.40 → 20.55 s`** (`20.00–22.15 s`, chrome-cropped): menus clear, spread folds right-to-left back into its exact shelf slot (`20.95 s`), shelf brightens showing **`67 pages read`**. At `21.35 s`, frame glides right (`spring_smooth()`, `0.55 s`) to Shot 2's 2-col layout while **holding `t_src = 20.55 s`** through `23.75 s`. Left rail reveals callback copy (`21.65 s`). | `04 / RETURN` <br> `41 → 67 pages read.` <br> `Ten still waiting.` | Hard cut on `23.75 s` | Drums drop out at `20.00 s`; reverse paper fold (`20.50 s`) into decisive hardcover `proof_stamp` snap at `20.95 s` (slot landing). |
| **8** | `23.75–28.75 s` (B38–46) | **Colophon — Quiet Manifesto.** `#141414` ink plate, `1 pt` vertical spine rule (`x=480`). Left col (`x=80..440`, `FACE_BOLD` `34 pt`, `#F4F2EC`): 2 stacked lines (`23.85 s`, `24.15 s`). Right col (`x=516..880`, `16 pt`, `#F4F2EC` / `#A3A3A3`): 3 crisp colophon specs staggered at `24.375 s`, `24.875 s`, `25.375 s`, leaving **`3.375 s`** of motionless reading time. | **Left:** <br> `One shelf.` <br> `Nothing else.` <br> **Right:** <br> `Local CBZ only` <br> `No accounts · No network · No analytics` <br> `Daylight DC1 & iPad · Written in Blood` | Hard cut on `28.75 s` | Warm sparse upright-bass root + single open nylon-guitar harmonics on `23.75 s` and `26.25 s`. |
| **9** | `28.75–32.50 s` (B46–52) | **End Card — Mark & Wordmark.** `#F4F2EC` paper mat. Centered stack: `app/assets/icon.png` (`96×96 pt`, rounded square `r=22 pt`, subtle shadow) settles via `spring_settle()` (`28.75–29.40 s`); below it, wordmark **`Tsundoku`** (`FACE_BOLD`, `48 pt`, `#141414`) + faint **`積読`** (`HiraMinProN-W3`, `18 pt`, `#8C8C8C`) and tagline (`15 pt`, `#404040`) settle by `29.95 s`. **True still hold `[30.00 s, 32.50 s)`.** | `Tsundoku` · `積読` <br> `A manga reader for one.` | Hold to end (`32.50 s`) | Final warm D–A open fifth chord (`28.75 s`) with soft wood settle tap (`29.05 s`), decaying cleanly to silence by `31.80 s`. |

---

## 5. Bloodshot Implementation Notes & Risks

### Exact Primitive Mapping
- **Canvas & Grade:** `CanvasSpec { deep: true, shutter_samples: SubSamples(8u8), ..CanvasSpec.hd1080p60() }`. Call `stage.set_cinema_grade(CinemaGrade { print_tooth: 0.32, grain: 0.012, vignette: 0.07, ..CinemaGrade.none() }.with_grain_frame(sample.frame, 0))` every frame.
- **Video Plates:** Open both MP4s once in `run()` via `VideoSource.open(path)?` with `defer source.close()`, pass `.plate()` (`VideoPlate`, `Copy`) into the rig struct so owners outlive `run_scene_cli`. Render via `Stage.video_clipped(plate, src_t_ns, dest_rect, clip_rect, alpha, false)` inside a pre-comp layer (`Stage.layer_begin` / `layer_end`) with `LayerEffect.frame(...)` and `LayerEffect.grade(LayerGrade { saturation: 0.0, contrast: 1.03 })`.
- **Fonts & Images:** Register custom slots in `run()` (`register_font_face` for slots `16`, `17`, `18`) **and** list matching `FontSpec { slot, spec }` entries in `Scene.fonts` (required to pass `missing_scene_font`). Load `app/assets/icon.png` via `Scene.images` (`ImageSpec { slot: 1u32, path: ... }`) and draw with `Stage.image`.
- **Typography:** Measure all headlines/kanji at build time with `exact_advance` / `FaceTable.measure` (avoid `draw_slot_roll`'s approximate width box on custom faces—use explicit clipped layers for kanji rises and `SlotRoll` only on built-in `FACE_TABULAR_MONO`). Set `auto_glide: true` on `Scene`.
- **Edits & Holds:** Declare exact `Scene.cuts` in ns (`3.75 s, 10.00 s, 12.50 s, 17.50 s, 20.00 s, 23.75 s, 28.75 s`) and switch on `sample.t_ns >= cut_ns`. Declare `Scene.holds` for `[30.00 s, 32.50 s)` (plus `[1.30 s, 3.75 s)` if Shot 1 settles fully still) so `--strict-health` does not flag intentional reading holds.
- **Audio:** Build `audio.Score.new(Groove.straight(96.0), Key.pentatonic(2u8), ms(32500))`, bounce unmastered with `score.bounce_raw(KitBank.empty())`, feed into `MixGraph.new(ms(32500), 48000u32)` (`room_tone_dbfs` stays `.None`), add all tactile foley directly onto `mix.foley` (`Track.friction`, `Track.clack`, `Track.strike`, `Track.key_press`, `Track.proof_stamp`), call `mix.bounce_report()`, and write via `bloodshot.write_wav_i16`.

### What to Test First (Iterative Order)
1. **Plate & font smoke test:** Render 4 key stills (`f60`, `f330`, `f510`, `f860`, `f1860`) to verify `VideoSource` crop math, `LayerEffect.frame` border/shadow, `saturation: 0.0` touch-dot removal, and Hiragino Mincho `積読` rendering.
2. **CPU verifier before animation polish:** Run `./scripts/bloodshot verify tsundoku --json` early to catch any `missing_scene_font`, edge overflow (use `Stage.video_clipped` / `bleed_begin`), or contrast errors.
3. **Sync check on Shots 3, 5, 6, 7:** Export `--audio-out` and check exact frame-to-foley alignment on the riffle (`8.35 s`), reverse (`14.25 s`), and close snap (`20.95 s`) before rendering 1080p60.

### Key Risks & Mitigations
- **`ipad-open-turn-close.mp4` source splice at `2.65 s`:** Never sample Shot 3 past `t_src = 2.40 s`.
- **`3-turn.mp4` home screen at `17.5 s`:** Our clips stop at `9.30 s` and `14.25 s`—safe margin.
- **VideoSource lifetime:** Closing a `VideoSource` before `run_scene_cli` returns causes a hard `closed video handle` error—keep `defer` in `run()`, never inside a helper returning `Scene`.
- **File size & DAG gate:** Split the film into a sibling folder (`src/examples/flagship/tsundoku/`) so every `.blood` file stays well under the 750-line limit and cleanly inside the `leaf` batch.
- **Monochrome banding / compression:** Enable `deep: true` and render final MP4 with `--preset print` (CRF 14) so subtle paper shadows and `print_tooth` stay crisp without H.264 mush.

---

## 6. Deliverables & QA Checklist for DeepSeek Workers

### Files to Produce (in Bloodshot repo)
1. `src/examples/flagship/tsundoku/main.blood` — `namespace bloodshot.tsundoku`, `FilmParams` CLI entry, `VideoSource` lifecycle, font/image registration, `Scene` assembly (`cuts`, `holds`, `fonts`, `images`).
2. `src/examples/flagship/tsundoku/shots.blood` — pure `Painter` draw routines for Shots 1–9, shared palette/grid helpers, framed video-plate helper.
3. `src/examples/flagship/tsundoku/audio.blood` — 96 BPM `Score` + `audio.sfx.Track` tactile paper foley + `MixGraph` bounce.
4. Rendered proofs (in `target/`, untracked):
   - `target/tsundoku-stills/` — 10 hero keyframe stills (one per shot + mid-riffle `f520` and mid-reverse `f860`).
   - `target/tsundoku.wav` — standalone 48 kHz mastered audio track.
   - `target/tsundoku.mp4` — final 1920×1080, 60 fps master (`--backend ffmpeg --preset print`).

### QA Checklist (All Must Pass Before Done)
- [ ] `./scripts/bloodshot verify tsundoku --json` reports `"clean": true` across all 1,950 frames (`0` defects, `0` dropped instances, `0` `missing_scene_font`, `0` word collisions).
- [ ] `./scripts/bloodshot check` exits `0` (clean lint, DAG, pure Blood, file-size limits).
- [ ] Hero stills visually inspected at 1:1: `積読` renders in Hiragino Mincho (not fallback), zero iPad status bar or home indicator visible, orange simulator dot fully desaturated, crisp `1 pt` borders and readable copy on every card.
- [ ] `ffprobe` confirms `1920×1080`, `60/1` fps, `1950` frames, `32.50 s`, BT.709 tags, `48000 Hz` stereo audio.
- [ ] `./scripts/bloodshot qa --video target/tsundoku.mp4 --audio target/tsundoku.wav --strict-peak --strict-health --hold 30..32.5 --json` passes: `≤ 2` flashes/s everywhere, `-17.5..-15.5 LUFS`, `≤ -1.5 dBTP`, `0` clicks, `0` clips, `0` `sof_chop`/`eof_chop`, silent tail clean.
- [ ] Watch full decoded `target/tsundoku.mp4` with sound: verify paper riffle (`8.35 s`), reverse (`14.25 s`), multi-flick (`17.75 s`), and slot close (`20.95 s`) hit dead on picture.
