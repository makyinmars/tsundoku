# LOCKED timing & sync map — V2 (verified against exact frame extractions + FOOTAGE.md; supersedes TIMING.md)

Film: 32.50 s, 1950 frames @ 60 fps, 1920x1080. 96 BPM (beat 0.625 s, bar 2.5 s).
Cuts (Scene.cuts): 3.75, 10.00, 12.50, 17.50, 20.00, 23.75, 28.75 s. No cut at 7.50.

## Video plate source mappings

### ipad-open-turn-close.mp4 (1180x820, CFR 60)
- Shot 2 (3.75-7.50): HOLD src 0.20 s (static shelf, 41 pages read, Reading 1, Not started 10).
- Shot 3 (7.50-10.00): src_s = 0.45 + (t - 7.50) while src_s < 2.40 (i.e. play film 7.50-9.45, src 0.45->2.40); then HOLD src 2.40 from 9.45 to 10.00.
  Exact source phases: 0.45 plain shelf; 0.567 shelf dims; 0.70-1.00 cover lifted/tilted hold; 1.05-1.30 cover swings open; 1.30-1.65 riffle (6 pages); 1.65-1.85 landing zoom; 1.85-2.68 clean full spread 41|40.
  Film cues: dim/lift 7.62; swing 8.10-8.35; riffle 8.35-8.70; landing 8.70-8.90; settled from 8.90; clean hold 9.45-10.00.
- Shot 7 (20.00-23.75): src_s = 18.35 + (t - 20.00) while src_s < 20.55 (play film 20.00-22.20, src 18.35->20.55); then HOLD src 20.55 from 22.20 to 23.75.
  Exact source phases: 18.35-19.07 spread 67|66 with menus; 19.08 menus gone / fold begins; 19.15-19.20 fold over dim shelf; 19.20-19.35 cover in slot, shelf dim (67 pages read); 19.40-19.55 shelf brightens; 19.55-20.58 clean shelf 67 pages read.
  Film cues: fold 20.73-20.92; cover lands in slot 20.92; shelf settles/bright 21.05-21.20; clean shelf 21.20 onward. Frame glides to 2-col layout ~21.25-21.85; left-rail copy reveals and settles by ~21.95.

### 3-turn.mp4 (2360x1640, CFR 60)
- Shot 5 (12.50-17.50): src_s = 8.20 + (t - 12.50) while src_s < 11.95 (play film 12.50-16.25, src 8.20->11.95); then HOLD src 11.95 (clean spread 61|60) from 16.25 to 17.50.
  Exact source phases: 8.20-8.35 clean 61|60; 8.35-8.90 page drags up (63 left / 60 right); 8.90-9.80 page held folded mid-air showing 63|62 (~0.9 s catch hold); 9.80-10.40 pulled back; 10.40-10.55 settles to clean 61|60; 10.55-11.95 clean 61|60 hold.
  Film cues: clean hold 12.50-12.70; DRAG 12.70-13.20; CATCH/hold 13.20-14.10; REVERSE 14.10-14.70; settled 14.75; clean/hold 14.90-17.50.
  Labels: DRAG (from 12.55), CAUGHT (from 13.30), REVERSED (from 14.20). (No RELEASE label in this shot.)
- Shot 6 (17.50-20.00): src_s = 11.75 + (t - 17.50) while src_s < 14.25 (play 17.50-20.00, src 11.75->14.25; source clean 67|66 from 13.00 onward).
  Exact source phases: 11.75-11.95 clean 61|60; 11.97-13.00 three quick flicks 61|60 -> 63|62 -> 65|64 -> 67|66; 13.00-14.25 clean 67|66.
  Film cues: flick launches 17.72-18.75; settled 67|66 at 18.75; clean hold 18.75-20.00. Tag "03 / FLICK".

## Sound cue map V2 (film seconds)
- 0.25 wood modal tick; 0.625 first bass D2; 3.75 soft low wood downbeat.
- 7.45 dry tap click (optional).
- 7.62 felt/board lift thump + shelf dim.
- 8.10-8.30 paper swing friction L->R (~200 ms).
- 8.35-8.70 six-page riffle: clack(6, span ~350 ms) + light airy friction L->R.
- 8.90 matte book-open settle low felt/wood thump.
- 10.00 low wood downbeat/bass pulse.
- 12.50 soft cut tick / breath.
- 12.70-13.20 paper drag friction L->R (~500 ms).
- 13.20-14.10 no foley (held page; music carries suspense).
- 14.10-14.65 paper reverse friction R->L (~550 ms, slightly softer), small settle tick at 14.75.
- 17.50 soft tick; 17.72, 18.00, 18.25 three rapid flicks: clack(3, span ~350 ms) + airy friction L->R 17.72-18.75; tiny settle tick 18.75.
- 20.00 drums drop out (cut).
- 20.73-20.92 fold friction R->L (~190 ms) into decisive hardcover wood/felt snap/stamp at 20.92 (payoff).
- 21.75 very soft tick for copy reveal (optional).
- 23.75 warm bass root + chord; 26.25 sparse harmonic; 28.75 final D-A open chord; 29.05 soft wood settle tap; decay to true silence by 31.80; silent through 32.50.

## Palette/copy
Unchanged from TREATMENT.md: #F4F2EC paper, #141414 ink, #404040 secondary ink, #A3A3A3 muted-on-dark. Only Shot 5 labels change from DRAG/REVERSE/RELEASE to DRAG/CAUGHT/REVERSED.
