# Tsundoku soundtrack — audio build report

**Status:** DONE — all audio QA checks pass (`passed=true`), `target/attsound.wav` mastered and verified.

## Files owned
- `src/examples/flagship/tsundoku/audio.blood` (295 lines, namespace `bloodshot.tsundoku`): exports
  `pub fn build_soundtrack() -> audio.Buffer` and
  `pub fn write_soundtrack(path: str) -> audio.Buffer needs { std.sys.Fs } fails { bloodshot.Error }`.
  Also exposes `build_score() -> audio.Score` (raw score). No `main`, no file writes inside `build_soundtrack`.
- `src/examples/studies/attsound.blood` (308 lines, namespace `bloodshot.attsound`): byte-identical audio
  code (everything between `priv const BPM` and `write_soundtrack`) plus `main` calling
  `write_soundtrack("target/attsound.wav")`.
- Output: `target/attsound.wav` (48 kHz, 16-bit stereo PCM, 32.500 s, 1,560,000 frames, 6,240,044 bytes).

No engine/pkg/scripts/tools or other files were modified.

## Build / verification commands
```sh
export BLOOD_CC=/usr/bin/clang
export SDKROOT="$(xcrun --show-sdk-path)"
./scripts/bloodshot build attsound
./target/attsound
./scripts/bloodshot qa --audio target/attsound.wav --json
ffprobe -v error -show_entries format=duration,size,bit_rate:stream=codec_name,sample_rate,channels,bits_per_sample,duration_ts -of json target/attsound.wav
ffmpeg -hide_banner -nostats -i target/attsound.wav -af ebur128=peak=true -f null -
ffmpeg -hide_banner -nostats -i target/attsound.wav -af volumedetect -f null -
```

## Composition & master chain
- **Grid:** 96 BPM, straight (`Groove.straight(96.0)`, humanize 0 ms, seed `0x5453554E`), 4/4,
  beat 0.625 s, bar 2.5 s, 13 bars = 32.50 s. Key `Key.pentatonic(2u8)` = D F G A C.
- **Score:** `Score.new`, `space(1.0, 14.0, 0.55, 0.85)`, `sidechain_pump_db(0.0)`,
  `master_target(-16.5, -1.6)` (unused by raw bounce). No `room_air`.
- **Instruments:** Karplus-Strong `PluckSpec.upright_bass` (D2/A1/C2/G1/F1 upright pizzicato),
  custom `PluckSpec` nylon guitar (damping 0.28 / bright 0.52 / pick 0.28 for ostinato; more resonant
  damping 0.16-0.22 for stripped/final chords), `Score.modal_hit` Wood ticks (MIDI 74/81 = D5/A5),
  `Rack.braun_kit()` Kick/Rim/ClosedHat (bars 4-8 only), `Rack.glass_fm_pluck()` (`Score.glass` soft
  detuned bloom on A4/D5 at the final chord).
- **Bounce:** `raw = build_score().bounce_raw(audio.KitBank.empty())`; `fade_tail` cosine breath-out
  pre-master 30.70 s -> 31.80 s and exact zeros from frame 1,526,400 (31.80 s); `MixGraph.new(32.5 s, 48000)`
  with `target_lufs=-16.5`, `max_dbtp=-2.0`, `room_tone_dbfs=.None`, `early_reflections_mix=0.10`;
  `mix.add_music(raw, 0, 0, 32.5 s, 0.0)`; foley on `mix.foley`; `mix.bounce_report()`; post-master guard
  zeros frames >= 1,526,400; `write_wav_i16` in `write_soundtrack`.
  (`MixGraph.add_music` mixes the music bus at original dynamics with 10 ms raised-cosine edge fades;
  `bounce_report` runs `master_clean` = BS.1770-4 integrated loudness targeting + 4x lookahead true-peak
  limiter; no fallback/room tone added when `room_tone_dbfs` is `.None`.)

## Final cue map (film seconds)

### Music — bars 1-3 intro (0.00-7.50)
| Time / bar.beat | Instrument | Detail |
|---|---|---|
| 0.625 (b1 beat 2) | Upright bass | D2 (MIDI 38) vel 0.58 — first bass root; Wood tick A5 vel 0.34 |
| 1.875 (b1 beat 4) | Wood modal tick | D5 vel 0.29 |
| 2.500 | Upright bass | D2 vel 0.52 |
| 3.750 (b2 beat 3) | Foley low wood | soft low wood downbeat (see foley) |
| 4.0625 (b2 beat 3.5) | Wood tick | A5 vel 0.34 |
| 4.375 | Upright bass | A1 vel 0.44 |
| 5.000 | Upright bass + Wood tick | D2 vel 0.54; A5 vel 0.31 |
| 5.625 / 6.250 / 6.875 | Upright bass | A1 (.44), C2 (.46), A1 (.42) walking pickup |
| 6.5625 (b3 beat 3.5) | Wood modal tick | D5 vel 0.34 |

### Music — bars 4-8 warm momentum (7.50-20.00)
| Bar (time) | Chord / bass | Nylon 8th ostinato (MIDI notes; L/R pan -0.30/+0.30, vels 0.28-0.66) |
|---|---|---|
| 4 (7.50-10.00) | D: D2 .66; A1 .48; C2 pickup .36 | 50 57 62 69 65 62 57 62 |
| 5 (10.00-12.50) | C: C2 .62; G1 .46; D2 pickup .38 | 48 55 60 67 62 60 55 60 |
| 6 (12.50-15.00) | D: D2 .66; A1 .46; C2 pickup .36 | 50 57 62 69 65 69 62 57 |
| 7 (15.00-17.50) | F: F1 .62; C2 .46; F1 pickup .38 | 53 60 65 72 67 65 60 65 |
| 8 (17.50-20.00) | G -> A: G1 .66; A1 .50; C2 push .44 | 55 62 67 74 57 62 69 74 |

- **Kick (braun_kit):** bars 4-6 `x.......x.......` vels `4.......4.......` (0.444 on beats 1 & 3);
  bars 7-8 same plus ghost `o` at step 14 vel 0.333.
- **Rim (braun_kit, pan +0.14):** bars 4-5 `....x.......x...` vels `....3.......3...`;
  bars 6-7 `....x.......x..x` vels `....4.......3..2`; bar 8 `....x...o...x.x.` vels `....4...2...4.3.`.
- **ClosedHat (braun_kit, pan -0.18):** bars 6-8 offbeat 8ths `..x...x...x...x.` vels `..2...2...2...2.` (0.222).
- **Wood accents:** 11.5625 A5 .30; 14.0625 D5 .28; 19.0625 A5 .32. No drums after 20.00.

### Music — bars 9-11 stripped colophon (20.00-27.50)
- **20.00 (b9 beat 1):** upright D2 vel 0.60 + nylon D3/A3/D4 (stagger 0/12/26 ms; vels .44/.36/.28).
- **21.25 (b9 beat 3):** nylon D4 + F4 (stagger 14 ms; .26/.22).
- **23.75 (b10 beat 3):** upright D2 vel 0.58 + nylon D3/A3/D4/F4 staggered 0/14/28/42 ms (.46/.38/.34/.24).
- **26.25 (b11 beat 3):** nylon harmonic pair A4 + D5 (stagger 18 ms, damping 0.16; .32/.26).

### Music — bars 12-13 final chord & tail (27.50-32.50)
- **28.75 (b12 beat 3):** upright D2 .56 + nylon D-A open stack D3/A3/D4/A4 (0/14/28/44 ms; .38/.32/.28/.25)
  + nylon D5 harmonic (+70 ms, .16); `Score.glass` A4 vel .19 (attack 12 ms, decay x1.6, detune 3.5 c)
  and D5 vel .12 (+40 ms, attack 16 ms, decay x1.5, detune 3.0 c).
- Natural decay through 30.70 -> cosine tail fade -> zero from **31.80 s** (frame 1,526,400).

### Foley — MixGraph foley bus (locked TIMING.md map)
| Film time | Cue | Call parameters |
|---|---|---|
| 0.25 | Wood modal tick (film opens) | `strike Wood 880 Hz, 70 ms, bright .62, pan -.05, gain .27` |
| 3.75 | Soft low wood downbeat | `strike Wood 146.83 Hz 300 ms .34 g .24` + `Felt 110 Hz 180 ms g .13` |
| 7.45 | Dry tap click | `key_press pan .08, FoleyLevel.Tactile` + `strike Wood 1200 Hz 26 ms .72 g .16` |
| 7.70 | Felt/board lift thump | `strike Felt 130 Hz 150 ms .30 g .62` + `Wood 165 Hz 90 ms g .20` |
| 7.95-8.15 | Paper swing friction L->R | `friction 200 ms, 480->1700 Hz, pan -.45->.38, g .62` |
| 8.25-8.65 | Six-page riffle (decelerating) | `clack at 8.25, count 6, span 400 ms, pan .12, g .44` + `friction 400 ms 1200->3400 Hz pan -.30->.42 g .34` |
| 8.70 | Matte book-open settle | `strike Felt 95 Hz 170 ms .28 pan .10 g .80` + `Wood 150 Hz 80 ms g .22` |
| 13.30-13.75 | Drag friction L->R | `friction 450 ms, 360->1500 Hz, pan -.50->.46, g .74` |
| 14.40-14.75 | Reverse friction R->L (softer) | `friction 350 ms, 1300->480 Hz, pan .46->-.46, g .54` |
| 16.50-16.90 | Release flick L->R | `friction 400 ms, 420->2100 Hz, pan -.42->.46, g .69` |
| 16.95 | Tiny wood clack | `strike Wood 520 Hz 42 ms .68 pan .16 g .31` |
| 17.75 / 18.05 / 18.30 | Rapid multi-page flicks | 3 x `clack count 1` at 17.75 (g .68), 18.05 (g .62), 18.30 (g .72), pan .10 |
| 17.75-18.65 | Airy friction L->R | `friction 900 ms, 1000->2900 Hz, pan -.40->.44, g .56` |
| 20.60-20.85 | Fold friction R->L | `friction 250 ms, 1400->420 Hz, pan .46->-.32, g .40` |
| 20.85 | Hardcover snap (payoff) | `proof_stamp FoleyLevel.Hero` + `Felt 100 Hz 230 ms .40 g .30` + `Wood 150 Hz 170 ms .48 g .21` + `Wood 262 Hz 80 ms .62 g .13` |
| 21.65 | Very soft tick (copy reveal) | `strike Wood 880 Hz 42 ms .50 pan .24 g .28` |
| 29.05 | Soft wood/felt settle tap | `strike Wood 220 Hz 150 ms .34 pan .08 g .24` + `Felt 108 Hz 130 ms pan .06 g .20` |

No foley or music after 29.15 decays except the final chord tail; silence from 31.80 s.

## Measured QA / loudness (final `target/attsound.wav`)
**`./scripts/bloodshot qa --audio target/attsound.wav --json`:** `passed: true`, `audio.passed: true`,
all checks true (`lufs, true_peak, clipping, dc, clicks, stereo_corr, sub_side, seam, sof_chop, eof_chop, hf_floor`).

| Metric | Value |
|---|---|
| Frames / duration / rate | 1,560,000 / 32,500 ms / 48,000 Hz |
| Integrated loudness | **-16.51 LUFS** |
| Max momentary | -11.52 LUFS |
| LRA | 10.55 LU |
| True peak (Blood BS.1770 4x) | **-2.10 dBTP** |
| Peak dBFS / RMS dBFS / crest | -2.10 / -21.21 / 19.11 dB |
| Sample peak (ffmpeg volumedetect) | max -2.1 dB, mean -21.2 dB |
| ffmpeg ebur128 | I **-16.5 LUFS**, LRA 10.5 LU, true peak **-1.8 dBFS** |
| Stereo correlation / sub-side | 0.9264 / -67.78 dB |
| DC offset L / R | 0.0004 / 0.0004 |
| Clicks / max step / clipped | 0 / 0.5548 / 0 |
| SOF (20 ms) | rms -96.57 dBFS, peak -90.31 dBFS, chop false |
| EOF (20 ms) | rms -96.13 dBFS, peak -90.31 dBFS, chop false |
| HF floor steps / max step | none / 0.0 dB |

**Section integrated loudness** (QA `--sections`): intro 0-7.5 s **-22.83 LUFS** (pk -7.24);
open 7.5-10 s **-16.81**; band 10-20 s **-15.28** (pk -2.10); close 20-23.75 s **-19.64** (pk -2.10);
colophon 23.75-28.75 s **-19.42** (pk -2.13); final 28.75-32.5 s **-17.03** (pk -2.10);
tail 31.8-32.5 s **-120.0 LUFS** (WAV dither floor pk -90.31 dBFS).

**ffprobe:** `pcm_s16le`, 48000 Hz, 2 channels, 16-bit, `duration_ts: 1560000`,
`duration: "32.500000"`, size 6,240,044 bytes, bit rate 1,536,010.

**Signal checks from WAV analysis:** first sample > 6 LSB at **0.25002 s** (0 - 0.25 s floor is only
+1 LSB dither); last sample > 6 LSB at **31.4171 s**. 0.25 s tick peaks -19.7 dBFS. 29.05 settle tap
peaks -6.2 dBFS vs -7.2 dBFS ringing chord (soft, ~1 dB peak lift). 20.85 snap window rms -18.3 dBFS /
peak ~-3 dBFS (clearly dominant over near-silent bar 9 music).

## Deviations from TREATMENT.md (and notes)
1. **Locked TIMING.md cues win** over TREATMENT: lift 7.70 (not 7.60), swing 7.95-8.15 (not 8.10),
   riffle 8.25-8.65 (not 8.35-8.85), settle 8.70 (not 8.90), reverse 14.40-14.75 (not 14.25),
   release 16.50-16.90 + clack 16.95 (not 15.80), multi-flick 17.75/18.05/18.30 + air 17.75-18.65
   (not 17.75-18.75), fold 20.60-20.85 and snap 20.85 (not 20.50-20.95), tick 21.65, settle tap 29.05.
2. **Master ceiling -2.0 dBTP internal** (instead of -1.6) so both meters clear the -1.6 dBTP requirement:
   Blood true peak -2.10 dBTP, ffmpeg ebur128 true peak -1.8 dBFS. Integrated target stayed -16.5
   (measured -16.51 LUFS Blood / -16.5 LUFS ffmpeg).
3. **Mastered in MixGraph**, not Score.bounce: `Score.bounce_raw(KitBank.empty())` is unmastered and has no
   edge/tail fades by design; the 10 ms add_music edge fades are on silence at both ends (first sound 0.25 s,
   tail silent), so no audible edge shaping. Tail fade (30.70 -> 31.80 s) is applied pre-master to raw music.
4. **Multi-page flick clacks:** three individual `clack(count=1)` hits at exact 17.75, 18.05, 18.30 s
   instead of one `clack(3, ~300 ms)`, because `Track.clack` spaces hits with `u^1.7` deceleration from
   its start time and would not land on the locked launch times. Riffle retains `clack(6, 400 ms)`.
5. **Nylon ostinato starts on bar 4 downbeat (7.50 s)** rather than 8.90 s, so the warm band grooves for
   the full bar under the book open; velocities are lowest in bar 4 so the 7.45-8.70 foley stays clear.
6. **Tempo/humanize:** `Groove.straight(96.0)` with 0 ms humanize (TREATMENT only specified Grid 96 BPM;
   chosen for locked frame-accurate beat grid). No swing.
7. **Early reflections:** `mix.early_reflections_mix = 0.10` (default 0.12) gives foley a subtle close room;
   `room_tone_dbfs` remains `.None` (no hiss / noise bed).
8. **16-bit tail dither:** pre-encode buffer is exactly 0.0 from frame 1,526,400 (31.80 s) through 1,560,000;
   the mandated `bloodshot.write_wav_i16` TPDF-dithers the PCM, so the WAV tail contains only ±1 LSB
   (-96.4 dBFS rms, -90.3 dBFS peak) instead of literal zero words. QA `eof_chop` passes (threshold -45 dBFS).
9. **`./scripts/bloodshot check`** currently stops at `examples layout: src/examples/flagship/tsundoku/ is
   missing main.blood` (owned by the film worker, not yet present). `audio.blood` is loaded and typechecked
   cleanly by the package load during `build attsound`, and `attsound` builds and runs clean.
