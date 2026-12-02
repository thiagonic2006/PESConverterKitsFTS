# PES 2021 → FTS 15 kit converter (Android, 64-bit)

Takes a PES 2021 kit texture (PNG, 2048×2048) and writes **three transparent PNGs** laid out on the
FTS 15 kit template: **512×512**, **1024×1024** and **2048×2048**.

- Slots 6, 7 and 8 (club badge, league badge, kit logo) are left empty on purpose.
- Slots 9 and 10 (the two little squares on the right side of the template) are the **number colours**:
  9 = shirt, 10 = shorts. They are chosen automatically (black on light kits, white on dark ones) and can be
  changed in the app (palette or any `#RRGGBB`).

## Get the APK from GitHub (no Android Studio needed)
1. Push this folder to a GitHub repository.
2. Open the **Actions** tab → workflow **Build APK** (runs on every push; or press *Run workflow*).
3. When it finishes, download the artifact **PES-to-FTS-kit-apk** (a zip with `app-debug.apk`) and install it.

The APK is built for `arm64-v8a` (64-bit ARM) and needs Android 10 or newer.
The three images are saved to `Pictures/FTS15Kits` as `fts15_kit_<time>_512.png`, `_1024.png`, `_2048.png`.

## Build locally
Android Studio (Ladybug or newer): open this folder → *Build > Build APK(s)*.
Or with Gradle 8.9+ and JDK 17: `gradle assembleDebug`.

## Python version (quick tests on a PC)
```
python3 tools/convert.py kit_pes.png app/src/main/assets/fts_template.png out
python3 tools/convert.py kit_pes.png app/src/main/assets/fts_template.png out --shirt #000000 --shorts #FFFFFF
```
(needs `pillow`, `numpy`, `scipy`). Same algorithm as the app; writes `out_512.png`, `out_1024.png`, `out_2048.png`.

## Tuning
Every piece is defined in the `slots` list in `KitConverter.kt` (and `MAP` in `tools/convert.py`):
source box in the PES texture, destination box in the FTS template (490 px grid), and rotation.

## Credits
The position of the number-colour slots was cross-checked against the
[Mobile Football Games Kit Converter](https://github.com/dantebatista52/mobile-football-games-kit-converter)
by dantebatista52 (MIT licence).
