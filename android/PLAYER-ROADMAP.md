# Android player feature pipeline

## User workflow and UX

The Android branch is a general GBA/ROM-hack player, not just an Opal launcher.
The original user screenshots show a native-hybrid GBA-Recomp session and
examples of established emulator controls/menu organization: quick access to
speed and rewind, skins in portrait and landscape, recent ROMs, reset, restore/
save game, advanced functions and per-ROM settings. Implement original UI/art
rather than copying another app's assets.

### First player pass
- ROM picker, persistent recent ROM access, reset, pause, fullscreen, mute,
  native screen capture/export; clear status and no hidden dependency on PC.
- Separate cartridge .sav import/export: validate backup size, preserve existing
  private backup, restore by reset, verify cold reload; no ROM copies transmitted.
- Fast forward 1/2/3/4/unlimited; muted beyond 1x until audio time stretching is
  tested. Keep full emulation/native execution, render latest frame at 60Hz.
- Touch and physical controls: multi-touch D-pad including diagonals, analog
  stick and hat, per-button mapping, deadzone, reset.
- Original procedural skins, custom tint/opacity, per-button drag/resize,
  independent portrait/landscape profiles, reset.

### Save states and rewind
Exact cartridge SHA and version, bounded decode, validation before replacing
machine; reject unsupported active external/arcade state. State slots remain
separate from normal .sav. Rewind bounded in time and memory; provide explicit
3/5/10/15 second options based on available capture data, never promise an
unavailable interval. Preserve normal cartridge backup on state reload or
rewind until guest actually writes a changed save. Cold state restore, corrupt
or wrong ROM rejection, native/interpreter frame equivalence, normal save
safety. No external snapshot import until format is reviewed.

### Subsequent compatibility/player features
- Game library and per-ROM preferences; ZIP import, IPS/UPS/BPS patch applied
  locally with known target identity; BIOS choice, backup type/size overrides,
  RTC toggle/time/date and safe per-game real clock controls.
- Macro C/C2 controls, turbo/toggle, D-pad vs joystick and disable diagonals,
  gamepad vibration/rumble, gyro/tilt with invert/sensitivity for supported carts.
- Display controls (LCD filter, colour, pixel-perfect/fill aspect, brightness),
  quick save/load and rewind toolbar, adjustable speed and volume.
- Backup/restore all saves with manifests, export state slots, user-readable logs.
- Cheat codes scoped to the loaded ROM; link cable/multiplayer requires real
  protocol support and separate testing. RetroAchievements integration can be
  evaluated independently, not promised to work with arbitrary ROM hacks.
- XGBA sidecar bundle loading and HD textures, native map/actor coverage,
  profiling and translation caching. ROM-derived generated code stays on device.

Acceptance: Android source/ABI compilation, host deterministic regression,
actual device/SAF flows and persistent cold saves. Distinguish source-only,
emulator synthetic, physical device and real game evidence. User asks for a
functional, readable, intuitive player; hide unsupported features rather than
show misleading enabled controls.
