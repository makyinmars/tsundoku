**Verdict: 7.5/10** — Fulfills the quiet Japanese-monograph treatment with real restraint, but heavy paper noise, timid secondary type, a visible reveal leak, and a mid-film framing plateau keep it short of master quality.

**Keep**
- Cold-open typography (`積読` / `tsundoku (n.)` + vertical hairlines) and the Shot 2→7 callback (`Eleven books` + 11 tally ticks in [f300.png](file:///private/var/folders/sy/9v7vv_hn7_zcchvtllb6ny0r0000gn/T/opencode/bloodshot/target/tsundoku-stills/f300.png) → `41 → 67 pages read`).
- Full-bleed dark lift/riffle (`f500–f530` in [hero-sheet.png](file:///private/var/folders/sy/9v7vv_hn7_zcchvtllb6ny0r0000gn/T/opencode/tsundoku-film/review/hero-sheet.png)) — strongest scale and tonal contrast in the cut.
- Two-column sumi-ink colophon architecture and crisp open-book icon mark.

**Fix (ranked)**
1. **Cut paper grain 60%** (all light shots): Current coarse stipple reads like drywall and will muddy 60 fps encodes. Drop amplitude to ~35–40% at finer pitch for subtle cotton stock.
2. **Re-center and tighten end card ([f1870.png](file:///private/var/folders/sy/9v7vv_hn7_zcchvtllb6ny0r0000gn/T/opencode/bloodshot/target/tsundoku-stills/f1870.png))**: Center `Tsundoku` on x = 50% under the icon spine and hang `積読` right (or center `積読` beneath the tagline). Scale icon +12% (~215 px), pull `A manga reader for one.` up 28 px, and bump tagline +20% (~34 px) at ~75% ink.
3. **Fix turn-state clearance & legibility ([f880.png](file:///private/var/folders/sy/9v7vv_hn7_zcchvtllb6ny0r0000gn/T/opencode/bloodshot/target/tsundoku-stills/f880.png))**: Shift spread +48 px right (16.5% left gutter) so V2's `REVERSED` keeps ≥48 px clearance. Match rule and 3-dash track (~120 px) to the label, bump label +15% in pure ink, and fade the whole block in with `DRAG` at 12.55 s.
4. **Rebalance colophon right column ([f1700.png](file:///private/var/folders/sy/9v7vv_hn7_zcchvtllb6ny0r0000gn/T/opencode/bloodshot/target/tsundoku-stills/f1700.png))**: Scale `Local CBZ only` +20% (~38 px), spec lines +18% (~30 px), and lift specs to ~78% off-white. Balance margins around the 50% rule (left at x ≈ 15%, right at x ≈ 56%) and align vertical optical centers.
5. **Break mid-film plateau & scale intertitle (`f650`, `f1120–f1200`)**: Scale `Pages follow your finger.` +25% and lift `Drag, catch, or flick.` to ~75% off-white. Push Shot 6 (`03 / FLICK`) spread +7% larger than Shot 5 (`02 / TURN`) so flicking escalates visually.
6. **Tighten cold open ([f60.png](file:///private/var/folders/sy/9v7vv_hn7_zcchvtllb6ny0r0000gn/T/opencode/bloodshot/target/tsundoku-stills/f60.png)–`f150`)**: Enter gloss at **0.90 s** (not 1.3 s), +15% larger/darker; raise lower hairline ~35 px (or draw it on the gloss beat) to remove the empty gap.

**Broken / Off-Brand**
- **`f1450`**: White ascender specks leak under `One shelf.` before `Nothing else.` reveals — fix clip-mask y-offset.
- **`f1870`**: Bounding-box centering of `Tsundoku 積読` shifts the heavy wordmark ~3% left of the icon axis.
- **`f760`**: Orphan rule + three dim dashes sit over blank space before state copy arrives.
- **`f880` / `f1330`**: `REVERSE` (~35 px gap; V2's `REVERSED` will collide) and `pages read.` crowd the frame; widen left gutter +20 px (or trim Shot 7 copy 5%).

**Go / No-Go: Conditional GO** — Apply V2 timing, the `f1450` mask fix, and Fixes 1–6; spot-check `f60`, `f760`, `f880`, `f1450`, `f1700`, and `f1870`, then render the 60 fps master.
