# ROM hack experiments

So, a bit of context. I've been working on a handful of Pokémon ROM hack and development projects, and wanted to see how far I could push GBA-Recomp. In particular, I wanted to see whether the runtime could support data beyond the normal 32 MiB ROM limit, higher resolution graphics and, rather ambitiously, a game within a game.

This branch is an experiment based on GBA-Recomp v0.4 (`de4edf59b872d887046d6a3b005e2df551b6d44c`). It isn't intended to replace the stock runtime or claim compatibility with every ROM hack. The upstream project is [JRickey/gba-recomp](https://github.com/JRickey/gba-recomp). Credit for the recompiler and original runtime belongs to the upstream contributors. I used AI-assisted development for the experiments and tested them with my own local ROM images.

## Compatibility testing

| Game | What I tested | What still needs testing |
| --- | --- | --- |
| Pokémon Heart & Soul 2.0.6 | Rival battle, save and cold Continue, matching native/interpreter frame in the original render path | Whole campaign and Android |
| Pokémon Unbound 2.1.1.1 | Native/hybrid boot, Shadow Base, Save and cold Continue; same final frame as the interpreter | Later battles and areas |
| Pokémon Radical Red 4.1 | Character creation, bedroom movement, staircase and Mum's dialogue; pixel-identical interpreter/hybrid final frame | Save, battles and later gameplay |
| Emerald Seaglass 3.0 candidate | Boot, moving truck, exit to Littleroot; identical interpreter/hybrid frame | Save hangs in this candidate; mirror equivalence to the official patch hasn't been confirmed |

These are individual Linux x86-64 tests, not a compatibility certification. All the ROMs in these tests still used interpreter fallback. I haven't verified a performance advantage over mGBA across complete games.

## External resources

I added an opt-in XGBA resource bridge. An adapted 32 MiB Emerald ROM requested assets from a 34,083,376-byte sidecar, including a tileset starting at offset 33,617,556 (beyond the cartridge limit). With the same ROM and inputs, changing only the external tiles changed 24,627 of 38,400 pixels in the rendered screen. A deliberately corrupted sidecar was rejected before the game ran.

I subsequently travelled from Hoenn to Burned Tower with Fly. The game made 27 successful resource requests covering map data, tiles, palettes, NPC and dialogue. The original cold Continue path had an issue where the map location was retained but the external art wasn't reloaded. The separate guest patch in `tools/experiments/xgba-guest-cold-resolver.patch` addresses that omission in the XGBA fixture generator. Retesting the same route gave a pixel-identical screen after cold Continue, with all six Pokémon and the entire 128 KiB Flash unchanged. A save made with the old build also reopened correctly.

The bridge doesn't enlarge GBA working memory. It lets the game request bounded pages of data from storage controlled by the host. The guest explicitly requests the resource and the host validates the ROM, manifest, hashes and destination range. It isn't a generic way to play every 32 MiB+ ROM.

## Higher resolution assets

I created new procedural materials and independent test player/NPC sprites for the imported New Bark Town map. The 2x and 4x assets are rendered using the game's actual tilemap, position, scrolling, priority and OAM data. The original screen isn't simply enlarged.

| Renderer | Resolution | Median FPS | Median frame time |
| --- | ---: | ---: | ---: |
| Stock native render | 240 x 160 | 346 | 2.9 ms |
| 2x width and height | 480 x 320 | 139 | 7.2 ms |
| 4x width and height | 960 x 640 | 51 | 19.7 ms |

Each result is the median of three 650-frame walking replays. The original game framebuffer and position sequence matched across all nine runs. Both HD modes rendered all 650 frames in every run without falling back to native map art. The 4x pass is currently a second CPU render alongside the original PPU, so it isn't a GPU optimisation or an Android performance result. For the ranges and per-run timings, see [new-bark-results.json](new-bark-results.json). The prototype doesn't yet have complete directional art or day/night tint integration.

## Playing a game within a game

I replaced the NES interaction in Heart & Soul's bedroom with an opt-in request to run another cartridge. In one running GBA-Recomp process, I walked to the console, pressed A, launched the actual Dragon Ball Z: The Legacy of Goku I & II cartridge, selected II and reached Outside Pepper Town.

Pressing L+R+Start+Select returned to the same bedroom with the same framebuffer and guest state. I then pressed A again and resumed Dragon Ball from the paused state, returned once more and walked away. The two cartridges have independent CPU, RAM and save contexts. Only the foreground game advances. The same-window graphical implementation compiled, but I have not yet tested it with a window or tested audio and persistent child saves. This is not full native recompilation of both games; the Dragon Ball selector compiled but most subsequent game code still used fallback.

## Reproducing the experiments

The tests and scripts are intended to be used with your own legally obtained ROM images and saves. I haven't included either game's ROM, saves, BIOS, sidecar asset data, screenshots or native compiled libraries.

1. Build the pinned experimental branch with `cargo build --release -p recomp`. The ROM-free core checks are `cargo test -p gba-core --lib`.
2. For the NES test, use [patch_console.py](../../tools/experiments/patch_console.py) on an exact Heart & Soul v2.0.6 image to make a new local copy. It validates the whole ROM identity and the exact event bytes. It won't change the original file.
3. Build local native translations for the patched H&S ROM and your own two-in-one cartridge using GBA-Recomp, and keep the resulting libraries out of Git. From that private directory, the headless replay command is `recomp arcade hns-arcade.gba goku.gba bedroom.sav arcade-session.input 10550`. The input fixture starts from a native bedroom save at the PC, not a new game. Copy the replay script into the private directory. The gameplay state and timing depend on using the matching revision and starting location.
4. The graphical option is `recomp play hns-arcade.gba --arcade-rom goku.gba --no-bios`, with both local translation libraries in `out/`. This is compiled, not yet play-tested.
5. XGBA and New Bark tests require a compatible XGBA six-world private test build and the matching manifest and sidecar data. See the separate [replay notes](REPLAY.md). Nothing is fetched or bundled automatically.

## What's next?

- Test more gameplay and investigate ROM-specific save failures.
- Run the graphical cartridge-switch path, including child saves and audio.
- Improve the HD render path and test Android. I'd like 4x to sustain 60 FPS without having to run two CPU rasterisers.
- Separate the more general resource and cartridge APIs from the individual Pokémon test fixtures before proposing changes upstream.

For now these are experiments and tests, not a new GBA hardware specification or a production release.

As of this branch's initial test pass, the ROM-free `gba-core` suite passed 77 tests, including the new page-copy bounds, invalid resource ID, DMA alias and opt-in arcade command checks.
