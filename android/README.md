# GBA-Recomp Android-first branch

Independent branch of GBA-Recomp, based on the tested community compatibility
candidate (162056caf0790f30eef905ec4691a6358638eb09). The primary goal is to play
ordinary GBA ROMs and supported ROM hacks on Android, eventually with XGBA
external resources, independently authored HD graphics, and the same-process
arcade experiments. It is not an official upstream release.

## Current engineering build

- Android 8+ (API 26), ARM64 phones; x86_64 build for emulator testing.
- Open a ROM through Android's document picker; inputs are bounded to 32 MiB.
- Landscape native-size aspect-ratio display, touch buttons and digital
  controller buttons; audio uses Android AudioTrack when available.
- SHA-256-isolated cartridge saves in app-private storage; atomic file replacement,
  refuse mismatched save sizes. Uninstalling the app deletes its saved files.
- First launch analyses a bounded set of blocks, emits C from the user's own
  cartridge, and can compile it in-process using the bundled dynamically loaded
  TinyCC. The screen displays the translated block count and observed native
  calls. Missing blocks use the interpreter; if the compiler fails it displays
  "Interpreter fallback." It does not import a host executable from the user.
- No ROM, BIOS, proprietary art, cartridge save or ROM-derived native output is
  distributed. Source build uses the public upstream TinyCC LGPL library at the
  commit in build-mobile-tcc.sh. Its license and source link travel in the APK;
  it remains a separate shared library.

## Verified and pending

Host Linux: 123/123 tests (including native synthetic frame equivalence and
Flash save/reopen). H&S 2.0.6 private input, 24,728 blocks compiled in-memory,
180 consecutive frame matches (17 visually changed), 13,699 native calls and
4,467,863 interpreter fallback steps. This is a host test, not a mobile
performance claim. Android arm64 and x86_64 libraries and APK built and signed,
with 16 KiB ELF segment alignment; actual device acceptance remains a gate.

Pending: on-device native compile/launch, full interactive gameplay & save
reopen, audio and touch performance, persistent catalog/ROM and save import/
export, native block coverage profiling/cache, integrated XGBA sidecar and HD
rendering, optional BIOS, archive import, dedicated APK release/signing.
Do not describe the current app as fully native, or compatible with all ROMs.

## Player feature preview 0.4.2

This preview adds portrait and landscape skins with independent positions,
original tintable controls, drag/resize, eight-direction multi-touch D-pad,
a controller binding/deadzone menu, recent ROMs, pause/reset, screenshot
export, fullscreen/mute, 1x/2x/3x/4x/unlimited speed (muted above 1x), and
SAF .sav import/export. Saves are checked against the detected cartridge
backup size and the previous private .sav is preserved before replacement.
An exact compatible ROM is still required; no save conversion or automatic
storage override is implied. Import resets the game.

Five local experimental save-state slots and bounded rewind (disabled by
default) use the opt-in snapshot codec adapted from [fanha99's upstream PR #6](https://github.com/JRickey/gba-recomp/pull/6).
Snapshots validate the exact ROM SHA-256, payload checksum and format;
decode is transactional. Rewind captures every 30 game frames, retaining
at most 32 entries or 24 MiB. Rewind may be shorter than the selected
interval; the UI reports retained history and actual restored samples.
Normal cartridge save files are not overwritten merely by loading a
snapshot or rewinding. Direct external/arcade/BIOS/enhanced-audio session
state is explicitly unsupported. The local codec is not a stable save-state
interchange format and is not exposed to arbitrary file import.

Host results: 129 tests pass (including native replay and save protection),
252 control-layout checks, Android API 35 Java compile. Private H&S
test: same 24,728 native blocks; 180 replay frames matched through state
slot and rewind operations, with ordinary save unchanged. Android runtime
acceptance: on x86_64 Android 9, the synthetic Flash ROM passed native
execution (3 compiled blocks, 61 native calls, 38,400 correct pixels),
131072-byte save export, wrong-size import rejection, state load and rewind
without overwriting cartridge save. See [instrumentation](tests/instrumentation/NativeSmoke.java).
Physical-device performance, touch and document-picker interaction remain
untested for this build. The screenshot-based remaining
compatibility and UX tasks are in [PLAYER-ROADMAP.md](PLAYER-ROADMAP.md).


## 0.4.3 preview: fullscreen play and layout editor

The launcher bar disappears after ROM selection. The game now fills the largest
complete 3:2 rectangle in the available display (1418 × 945 at a 2048 × 945
landscape viewport, subject to rounding). On wider phones, touch controls sit
in the side rails; on narrower displays they may overlay the game rather than
shrink it. Portrait uses an upper game area. No native GBA pixel is clipped.

* Tap **MENU** (or Android Back during gameplay) for cartridge, save and runtime
  options. Save, Load, Speed and Rewind shortcuts are movable separately.
* Choose **Skins and control layout → Edit layout**. Drag any control. Tap
  **SCREEN** to select the game viewport; drag its exposed image and resize
  using pinch or −/+ (25–100% of the maximum native-aspect rectangle).
* **SNAP ON/OFF** toggles a 5% grid in the editor. Choose a button, then
  **HIDE/SHOW**, or use the **Show / hide individual controls** checklist.
  MENU remains accessible as the recovery control. **DONE** saves the profile.
* Four original skin palettes, opacity, tint and reset remain available.
  Portrait and landscape store independent profiles. Existing 0.4.2 seven-button
  layouts intentionally start from the new larger defaults, while their skin
  settings and all cartridge saves/state slots remain separate and unchanged.
* Runtime diagnostics are under Menu → Runtime details, not a permanent
  status bar. Speed, rewind and save states retain their existing limitations.

This is a source and signature-verified engineering preview. Pure Java tests
cover the exact reported phone viewport, seven other screen sizes and input,
visibility, drag/resize and profile persistence. Physical-device validation of
these new UI interactions is still pending.


## 0.4.4 preview: classic handheld skin

The controller has three original console-inspired shells: Classic Indigo,
Classic Graphite and Classic Jade. These are drawn procedurally with recessed
cross-shaped D-pad, bevelled diagonal A/B buttons, slim shoulders, oval
Start/Select, contoured case rim and a decorative speaker grille. No third-party
skin assets or branding are included. The screen remains the largest complete
3:2 rectangle, with the shell behind it rather than reducing game area.

New layouts default to Classic Indigo with a classic arrangement. Existing
skin and layout preferences stay intact. From **MENU → Skins and control
layout**, choose **Skin** to change appearance without moving anything, or
**Apply classic handheld layout and skin** to set the classic positions for
the current orientation. **Restore layout before classic preset** recovers
those prior positions. All controls and the screen remain independently
positionable and resizable, and emulator shortcuts remain available.
The preset does not alter saves, state slots or native emulation.

Pure Java geometry/input coverage is expanded to 752 assertions, including
classic layouts at the reported 2048 × 945 viewport and seven additional sizes.
Android compilation and signed-package checks are verified; the new shell has
not yet been played on Wade’s physical device.


## 0.4.5 preview: live speed, rewind and colour collection

The movable SPEED shortcut is now a three-part live strip: −, current speed,
and +. Tap the middle to switch 1×/2× or return from faster rates to 1×; the
outer buttons step through 1×, 2×, 3×, 4× and unlimited. Playback audio is muted
above normal speed as before. No speed dialog is required.

Tap the REWIND strip to enable recording (if disabled) or go back up to three
seconds of guest time. Hold it to repeatedly restore one-second batches,
display the restored LCD immediately, and release to resume. The strip shows
the retained history (approximate guest time); no real-time smoothness or
capture depth is guaranteed on every ROM. Rewind is off by default and its
existing bounded history/storage rules still apply. The full timing menu
remains available from MENU. The strips can be dragged, resized or hidden
with the existing layout editor, and opacity is respected.

Nineteen classic colour choices plus the original four skins give 23 choices,
including ivory, silver, black, cobalt, red, orange, pink, green, teal, lime,
and translucent-inspired green/rose/smoke/glacier/violet. Two original themed
palettes use yellow/red and purple/plum. No handheld branding or source art
is included. Choose shell, button and accent colours independently by RGB sliders or
hex under Skins and control layout. The swatch previews the entered colour,
and each orientation stores its own overrides; resetting one part leaves
the other two alone. Previous positions and appearance preferences are
retained. Standard previous strip widths expand slightly; custom sizes remain.

Host regression checks cover transport routing, palette input, layout bounds,
snapshot LCD equivalence without advancing guest code, and cartridge-save
preservation. The synthetic Android instrumentation uses the actual movable
strip touch events; it never redistributes or loads a commercial cartridge.

The synthetic Android emulator test passed (direct speed plus/toggle, rewind
hold/release, exact restored LCD, Flash and state-save preservation) on a
pre-final 0.4.5 candidate. Its screen capture also exhibited a system UI
unresponsive prompt and a D-pad rendering artifact in the software GPU.
The 0.4.6 corrective preview renders the D-pad cross exclusively with
axis-aligned rectangles and lines, avoiding complex GPU path tessellation,
and improves strip labels and RGB sliders. The native runtime changes are
identical to the tested 0.4.5 candidate. No commercial ROM or user save was used.


## 0.4.7 preview: personal stickers

Choose **MENU → Skins and control layout → Personal stickers → Add transparent PNG**.
Android opens its document picker. The selected PNG is copied to app-private
storage and normalized to at most 512 pixels while retaining alpha. No network
request, source edit or original-file change occurs. PNG inputs are limited to
4 MiB, 4096 pixels per edge and 8 megapixels; at most eight stickers per
orientation and skin and 64 local PNG copies overall.

The sticker editor lets you drag or pinch the selected item, use −/+ to resize,
ROTATE by 90 degrees, HIDE/SHOW, NEXT to select an overlapping or hidden item,
and DELETE (confirmed) to remove only that local copy. DONE saves. New stickers
prefer unused shell space outside the game image and controls; if no suitable
space exists they start hidden, ready to place manually. Stickers are drawn
under the control layer and never participate in play-mode input hit tests.
Portrait and landscape store separate sticker collections for each skin.
The existing control editor, save states, rewind, and cartridge files are unchanged.

Host tests verify placement, bounds, rotation, visibility, persistence and
invalid path/PNG rejection. Android instrumentation includes generated
transparent PNG import through the same private store used by the document
picker, a deliberate sticker-over-control tap, and a two-process cold-reopen
test. The document picker itself is not automated.

## Experimental HD pack preview (source candidate)

This is a session-only, opt-in presentation layer; it does not increase guest
resolution or edit the ROM/save. Use Menu → Experimental HD → Import ROM-matched
HD pack. Native 240×160 remains the default; a newly opened ROM clears the pack.
Turn it off in the same menu. Rewind and state restoration redraw the restored
guest frame without advancing a new one.

Creators can package their own raw replacement records with
`tools/experiments/package_hd_assets.py`:

```sh
python3 tools/experiments/package_hd_assets.py --rom YOUR.gba --scale 2 \
  --tiles tiles2.bin --water water2.bin --actors actors2.bin --output your.gbhd
```

All texture sections are optional, but at least one record is required.
`tiles` records are 32 original 4bpp bytes + palette bank byte (0–15) + 16
RGBA variants of (8×scale)² pixels, in row-major 4×4 tile variant order.
`water` uses the same header and eight animation phases each containing
16 variants (6 guest frames per phase). `actors` records contain palette,
width, height (valid GBA OBJ geometry) and little-endian 32-bit FNV-1a of
live 4bpp character data, then width×height×scale² RGBA bytes.
These are exact matching keys, not pointers or executable code.
No ROM, pack or third-party game graphics are included.

The single file has magic GBHDv001, ROM SHA256, scale byte (2 or 4), three
zero reserved bytes, three little-endian u32 section lengths, payload SHA256,
and the three sections in order; hard 48 MiB total limit, at most 512 records
per section, no duplicates within a section, no invalid palette/geometry or
trailing data. A bad or wrong-ROM file leaves the previously active profile
unchanged. Unsupported display modes, active mosaic (size > 1), potentially visible affine or
OBJ-window objects, forced blank and frames without a matching texture fall
back to nearest-neighbour native LCD. This is not a universal HD remaster or
battle renderer; only the earlier reviewed desktop New Bark route has actual
gameplay performance evidence. Rendering remains CPU-based.

The Android JNI paths compile-check against both arm64 and x86-64 targets.
Host tests cover 2×/4× known Mode 0 replacement, mismatched/corrupt pack,
native fallback, exact guest state/audio and rewind parity. Actual host-side Android Player replay of unmodified user-supplied H&S 2.0.6
from a fresh, controller-recorded New Bark Town route matched native snapshots
at 25-frame intervals and the final frame, with exact audio for all 650
frames. The ROM-bound 4× diagnostic pack (245 tiles, 32 animated water keys,
15 actors) rendered 650/650 HD, zero fallback, 87.86 FPS vs 224.19 native on
Linux x86-64 CPU, excluding setup and file IO. This is not the earlier
photoreal art pack or handset performance. An initial conservative guard
fell back because H&S sets mosaic enable with a zero size register; the
guard now rejects only effective mosaic. Both Android target checks and
Java API 35 source compilation pass; the additional Android JNI smoke path
is prepared but unexecuted. No signed APK or Android device/emulator runtime
performance claim is made by this source-only checkpoint.

### HD 0.4.8 candidate, Android runtime acceptance

A disposable Android API 28 x86_64 AVD (software TCG, not handset performance) ran the actual dual-ABI APK and same-package instrumentation. `hdOnly` creates an independent synthetic Mode 0 BG1 cartridge with red native pixels, replaces exact tile identities at 2×/4× with alternating blue/white subpixels and checks every output pixel. Malformed import leaves the valid pack active; disabling HD restores exact native red. The full smoke also passed native recompilation calls, native Flash save export, invalid-size rejection, state restoration, HD fallback/rewind and actual inline speed/rewind touches. Existing preview signing key's unlock credential was unavailable, so a disposable local signer was used only for the AVD. The 0.4.7 user APK remains unchanged; no upgrade or physical-device performance claim. The app source and unsigned staging APK are checkpointed separately, without a key or ROM.
