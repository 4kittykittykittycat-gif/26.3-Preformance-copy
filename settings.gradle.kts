rootProject.name = "incari"

pluginManagement {
    repositories {
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

// Every module and what it may depend on is listed in gradle/module-boundaries.txt;
// `./gradlew checkModuleBoundaries` (part of `check`) fails on anything else.

// Tools: the build CLI and its helpers. Run on a normal JVM, never shipped.
include(":tools:build")
include(":tools:survey")
include(":tools:copycheck")
include(":tools:webbuild")
include(":tools:teavm-patches")
include(":tools:shaders")
include(":tools:sprites")

// The platform layer (ARCHITECTURE.md, layer 1).
include(":platform-api")
include(":platform-desktop")
include(":platform-web")
// The JDK pieces TeaVM lacks, for the browser build.
include(":web-classlib")

// The game: the patched vendor tree from work/client plus the Incari code it calls.
include(":client")

// The terrain mesher: no game types, so it also compiles alone for the page's workers.
include(":mesher")

// Graphics backends under the game's GpuDevice API (the desktop keeps Mojang's own).
include(":render-webgl2")

// Entry points: one game, one platform each.
include(":app-desktop")
include(":app-web")
