# 26.3 Performance (singleplayer)

Minecraft: Java Edition 26.3 in the browser, **singleplayer only**, with the performance work and
nothing else. It's a stripped-down copy of [Incari Client](https://github.com/incari-client/incari-client)
(GPL-3.0): the game compiles to WebAssembly with TeaVM and runs on WebGL2 under Mojang's own
renderer.

This repository contains **no Minecraft code or assets**. The build tool downloads the official game
from Mojang, decompiles it on your machine and applies the patches in `patches/`. You need to own
Minecraft: Java Edition to play.

## What's in it

- **Singleplayer.** The world's server runs in a Web Worker, and worlds are saved in the browser's
  storage. Worlds can be dropped on the world list to import them.
- **Fast on weak hardware.** Terrain is meshed in workers and drawn in a few batched calls, entities,
  items and particles are drawn instanced, memory use is trimmed, and there's a Potato graphics
  preset below Fast.
- **The game's own look.** Vanilla menus, fonts, HUD and loading screen.

## The Unstable SMP menu

In the browser the title screen is the Unstable SMP menu (`app-web/src/main/ts/unstable.ts`, its
pictures in `app-web/src/main/web/unstable/`), drawn over the game while the game shows
`incari.client.unstable.UnstableMenuScreen`. Start Your Journey opens the one story world, or makes
it the first time (`StoryWorld`, which also has the hook for a campaign system). Settings has the
sound and motion toggles, Game Options, and Remove Skin. Game Options and every page under it (skin
customization, music and sounds, video, controls, mouse, key binds, language, chat, resource packs,
accessibility, fonts, credits) are drawn by the menu in the design's style, each page in its place's
colours, from the game's own options, key binds, languages and packs (`MenuModel`): every change
goes through the game's own setters and is saved by the game. Upload Skin takes a 64x64 or
legacy 64x32 PNG, works out classic or slim arms, and puts it on the menu's player and on your
player in the game (`LocalSkin`). The skin and the toggles stay in the browser's storage. The
desktop build keeps the vanilla title screen.

CI plays each build in headless Chrome (`app-web/ci-steps.txt`) and pushes the screenshots to the
`ci-results` branch.

## What was removed

Compared with Incari Client:

- **All multiplayer:** joining servers (WebSocket, Eagler, Wisp, Microsoft sign-in, ViaVersion for
  other versions), the server list and Realms, Open to LAN, worlds shared through relays, voice chat,
  1.8 combat rules, server resource packs. The title screen has no Multiplayer, Realms or Friends
  buttons; the pause menu has no Friends or Player Reporting buttons.
- **Incari accounts and cosmetics:** sign-in, friends, chat, the Wardrobe, emotes, badges.
- **Every Incari module and the module framework** (minimap, waypoints, zoom, freelook, keystrokes,
  replay, schematics and the rest), the HUD editor and Incari Settings.
- **Incari's look:** its fonts, GUI skin, menu photo, title screen, loading screen and icon, Edit
  Profile, the credits screen, the profiler overlay and the screen recorder.
- **The experimental Rust build**, the benchmark, the screenshot diffs, the desktop smoke tests, CI
  and the design docs.

## Don't share builds

Every build contains Minecraft's code and files. Build it yourself and keep it for your own use.
Please buy the game.

## Getting started

You need JDK 25 or newer, git, Node 24 or newer, and network access to Mojang's download servers and
Maven Central. Compiling the browser build needs about 20 GB of free memory.

```sh
./incari setup                    # download 26.3, decompile it, apply the patches into work/client
npm ci                            # the TypeScript tooling

./incari assets                   # once: the game's sounds and languages (~480 MB)
./gradlew :app-desktop:run        # play on the desktop runtime, for debugging

./gradlew :app-web:teavm          # compile the browser build (about ten minutes)
./gradlew :app-web:serve          # serve it on http://localhost:8080/

./incari build                    # both release builds as one folder for your own web server
```

The page takes `?name=<name>` for the player's name (default `Player`).

## Changing game code

```sh
cd work/client
# edit, then commit one change per commit; the subject prefix becomes the folder under patches/
git commit -am "render: Route section compile to the mesher"
cd ../..
./incari rebuild    # writes patches/render/NNNN-route-section-compile-to-the-mesher.patch
```

Then commit the changed `patches/` files. Never edit patch files by hand. Keep patches to one- or
two-line hooks marked `// Incari start: <reason>` … `// Incari end`, with the logic in `client/`.
Deleting or replacing a whole class goes in `patches/classes.txt`.

## Layout

| Path | What it is |
| --- | --- |
| `incari`, `incari.cmd`, `incari.properties` | The build CLI's launcher and the pinned Minecraft version |
| `patches/` | The changes to the game, as patch files plus a class manifest |
| `client/` | Builds the game from `work/client`, plus the code its patches call |
| `platform-api/`, `platform-desktop/`, `platform-web/` | The platform layer the game runs on: window, input, audio, files, threads |
| `render-webgl2/` | The WebGL2 graphics backend |
| `mesher/` | The terrain mesher that runs in Web Workers |
| `web-classlib/` | JDK classes TeaVM lacks, for the browser build |
| `app-desktop/`, `app-web/` | The desktop dev runtime and the browser build (loader page) |
| `tools/` | The build CLI, TeaVM compile and fixes, shader and sprite translation, copy check |
| `work/` | Generated and git-ignored: downloads, decompiled source, the patched tree |

[`ARCHITECTURE.md`](ARCHITECTURE.md) says how the pieces fit.

## License

GNU GPL version 3 or later, with an additional permission for combining it with Minecraft (see
[`LICENSE`](LICENSE) and [`LICENSE-EXCEPTION.txt`](LICENSE-EXCEPTION.txt)), as Incari Client is.
This is a modified version of Incari Client. Third-party code keeps its own licence
([`NOTICE.md`](NOTICE.md)). Minecraft is a trademark of Mojang Studios; this project is not
affiliated with or endorsed by Mojang or Microsoft.
