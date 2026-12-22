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

The city in Mission 02 was built by cosmic_gamerYT; six of its houses are refitted as shops (`tools/city`).
