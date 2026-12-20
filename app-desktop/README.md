# app-desktop: the desktop dev runtime

Runs the game on a normal JVM through `platform-desktop`, so game logic can be debugged with a real
debugger and profiler before browser problems get in the way. `DesktopMain` installs the platform
and graphics backends, then starts the game's own `Main`.

```sh
./incari assets                              # once (~480 MB)
./gradlew :app-desktop:run                   # play offline in run/; -Pincari.username=<name> names the player
```

`-Pincari.browserStartup` runs the browser build's start-up here (the data fixer built only when
needed, models loaded after the title screen), to try it with a debugger.
