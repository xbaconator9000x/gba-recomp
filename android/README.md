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
