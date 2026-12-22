# GBA-Recomp community preview (candidate)

This is an independent fork of JRickey/gba-recomp, based on upstream v0.4
(de4edf59b872d887046d6a3b005e2df551b6d44c) and the ROM-hack expansion
experiment (a6f33dd96392cc869cc9099e9fbd2d49094f22e2). It is not an official
upstream release.

## Community compatibility changes

The following contributions were cherry-picked, retaining their original
author attribution:

- [PR #2](https://github.com/JRickey/gba-recomp/pull/2), DevVeda,
  8dbf054e94e880234eaec73496bf32e509e41ab7: allow privileged MSR to
  switch CPU state to Thumb. A regression test checks the subsequent fetch.
- [PR #3](https://github.com/JRickey/gba-recomp/pull/3), DevVeda,
  750810115fb78cfe242ed21fc2587ad67586d7c2: RTC data bits are LSB-first for
  either command order, including Pokémon Ruby, Sapphire and Emerald's RTC
  protocol. A deterministic regression compares both command orders.
- [PR #4](https://github.com/JRickey/gba-recomp/pull/4), Dean K Pearce,
  58d6eb0cbb2dbbe437e9343c941e2cc759a87d1f: store the original base
  on ARM STM without writeback in both interpreter and C emitter.

[PR #6](https://github.com/JRickey/gba-recomp/pull/6) (fanha99, whole-machine
snapshots) is **not** included in this candidate. Its format checks ROM length
rather than identity, assumes the old RTC bit-order field, and omits the
fork's external resource and arcade state. Before inclusion, it needs
identity validation, explicit external-resource/session handling, safe
malformed-state checks and cold replay. Normal cartridge saves are distinct
from whole-machine snapshots and remain supported as in v0.4.

The upstream tcc-fallback-compiler branch predates or overlaps the June
release. Main already contains Windows export and packaging fixes; no older
branch is blindly merged.

## Experimental expansion features

The separately documented opt-in external resources, HD map/actor rendering
and same-process arcade context experiment remain present. See
[README.md](README.md) and [REPLAY.md](REPLAY.md) for scope, private test inputs
and limitations. Do not interpret these as universal ROM-hack compatibility.

## Build and checks

```bash
cargo test --locked -p armv4t -p gba-core -p recomp-core --lib
cargo build --locked -p recomp --bin recomp
```

The tests use authored, ROM-free data. No ROM, BIOS, proprietary art,
save files, or ROM-derived native output is distributed. Test with a
copy of your own cartridge save. Android launcher, full GUI acceptance,
and Windows/macOS builds are separate release gates.
