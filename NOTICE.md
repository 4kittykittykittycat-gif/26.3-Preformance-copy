# Third-party notices

Incari Client's own code is licensed under the GNU GPL version 3 or later, with the additional
permission in [`LICENSE-EXCEPTION.txt`](LICENSE-EXCEPTION.txt). That permission covers only
Incari's code. Everything below keeps its own licence.

Minecraft is a trademark of Mojang Studios. Incari is not affiliated with or endorsed by Mojang or
Microsoft. This repository contains no Minecraft code or assets: the build tool downloads the game
from Mojang on your machine.

## In this repository

| What | Where | Licence |
| --- | --- | --- |
| Fixes to [TeaVM](https://github.com/konsoletyper/teavm) 0.17.0, © Alexey Andreev and contributors: TeaVM's own source files with Incari's changes, original headers kept | `tools/teavm-patches/src/main/java/org/teavm/` | Apache-2.0 |
| The Gradle wrapper | `gradlew`, `gradlew.bat`, `gradle/wrapper/` | Apache-2.0 |

## In a build

A build (`./incari build`) also contains, fetched at build time:

| What | Licence |
| --- | --- |
| [TeaVM](https://github.com/konsoletyper/teavm)'s runtime and class library | Apache-2.0 |
| [ThreeTen Backport](https://github.com/ThreeTen/threetenbp) | BSD-3-Clause |
| [JZlib](https://github.com/ymnk/jzlib) | BSD-3-Clause |
| Minecraft: Java Edition and the libraries Mojang ships with it, from your own download | Mojang's terms and each library's own |

Mojang's terms don't allow redistributing a build that contains the game: that is why the project
distributes no builds, and why you should never share one.

Development tools (Vineflower, Error Prone, NullAway, ESLint, Prettier, TypeScript and the other
Gradle and npm dependencies) are used to build and check the code and aren't part of a build.

## Capital City

The city in Mission 02 was built by cosmic_gamerYT; nine of its houses are refitted as shops, and a wall that was
missing is built again (`tools/city`).

## The Law's prison and the northern council

The maps of Missions 03 and 04 were built by abfielder; the land round them, the snow taken off the council and a few
doors and stairs are ours (`tools/maps`).

## Skins

The people of the missions wear skins from the collection at https://github.com/shivajiva101/skin_db, each under the
Creative Commons licence its author chose; every one is listed, with its author and licence, in `tools/skins/CREDITS.md`.
Wemmbu's, FlameFrags' and LettuceK's are their own.

## Orbital strike

The orbital strike in Mission 04 is drawn from scratch, with ring sizes and speeds measured from the Orbital Strike
Cannon datapack by Shanahan_7. Nothing of the datapack is included.

## Music

The Last Crossing score is the project's own. The final battle's songs are by AZALI (https://azali.bandcamp.com):
Altered Obsidian, Chaos Construct, Playful Massacre and Battle Under a Broken Sky, cut into parts in
`app-web/src/main/web/unstable/mission/battle` and used with AZALI's permission, with credit in the game. All rights
in them are AZALI's: this repository's licence doesn't cover them.
