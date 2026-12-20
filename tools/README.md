# tools

Build-time and development tools. None of them ships in a build.

| Tool | What it does | Docs |
| --- | --- | --- |
| `build/` | The `./incari` CLI: fetch, decompile, apply, rebuild, build | [README](build/README.md) |
| `survey/` | The TeaVM compile survey and the rules the browser build compiles by | [README](survey/README.md) |
| `copycheck/` | Fails on Incari code copied from the decompiled game | [README](copycheck/README.md) |
| `webbuild/` | The TeaVM compile, dev server, browser checks | [README](webbuild/README.md) |
| `teavm-patches/` | Fixes to TeaVM 0.17.0's own sources (Apache-2.0) | [README](teavm-patches/README.md) |
| `shaders/` | Translates the game's shaders to GLSL ES at build time | [README](shaders/README.md) |
| `sprites/` | Decodes the game's sprites and their mip levels at build time | [README](sprites/README.md) |
