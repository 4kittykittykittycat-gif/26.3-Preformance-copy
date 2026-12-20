import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    application
}

// The desktop dev runtime: the game on a normal JVM, through platform-desktop.
// `./gradlew :app-desktop:run` starts it offline, with its game directory in run/ (git-ignored).

dependencies {
    implementation(project(":client"))
    implementation(project(":platform-desktop"))

}

val repoRoot = rootProject.layout.projectDirectory
val minecraftVersion: String = Properties().run {
    repoRoot.file("incari.properties").asFile.reader().use { load(it) }
    getProperty("minecraft.version")
}
val versionDir = repoRoot.dir("work/cache/versions/$minecraftVersion")

/** This machine's LWJGL natives, as `incari fetch` downloaded them. */
val nativeJars = run {
    val root = repoRoot.asFile
    providers.fileContents(versionDir.file("natives.txt")).asText.map { text ->
        text.lines().filter { it.isNotBlank() }.map { root.resolve(it.trim()) }
    }.orElse(emptyList())
}

/** The asset index id from the version JSON; `./incari assets` downloads it. */
val assetIndex = providers.fileContents(versionDir.file("$minecraftVersion.json")).asText.map { text ->
    @Suppress("UNCHECKED_CAST")
    ((JsonSlurper().parseText(text) as Map<String, Any>)["assetIndex"] as Map<String, Any>)["id"] as String
}

application {
    applicationName = "incari-desktop"
    mainClass = "incari.app.desktop.DesktopMain"
}

/** The launcher's JVM arguments for this version, with this machine's natives. */
val gameJvmArgs = repoRoot.dir("work/natives").asFile.let { natives ->
    listOf(
        "-Xms2G", "-Xmx4G", "-XX:+UseCompactObjectHeaders", "-XX:+UseZGC",
        "-XX:StackShadowPages=32",
        "--enable-native-access=ALL-UNNAMED",
        "--add-exports", "java.base/jdk.internal.misc=ALL-UNNAMED",
        "-Dorg.lwjgl.system.SharedLibraryExtractPath=${natives.resolve("lwjgl")}",
        "-Dio.netty.native.workdir=${natives.resolve("netty")}",
        "-Dminecraft.launcher.brand=incari-dev",
    ) + if (System.getProperty("os.name").lowercase().startsWith("mac")) {
        listOf("-XstartOnFirstThread")
    } else emptyList()
}

/**
 * Runs the game offline in `gameDir`, the way the launcher would: this machine's natives, the
 * launcher's JVM arguments for this version (the version JSON's "jvm" and "default-user-jvm"
 * lists, minus other operating systems'), and the downloaded assets.
 */
fun JavaExec.runsGame(gameDir: File, username: Provider<String>) {
    val assetsDir = repoRoot.dir("work/cache/assets").asFile
    val version = minecraftVersion
    val index = assetIndex
    classpath = sourceSets.main.get().runtimeClasspath + files(nativeJars)
    mainClass = "incari.app.desktop.DesktopMain"
    workingDir = gameDir
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    jvmArgs(gameJvmArgs)
    // `-Pincari.browserStartup`: the browser build's start-up on the desktop, to try it with a
    // debugger: the data fixer built only when needed, and models loaded after the title.
    if (providers.gradleProperty("incari.browserStartup").isPresent) {
        systemProperty("incari.browserStartup", "true")
    }
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "--version", version,
            "--versionType", "incari-dev",
            "--gameDir", gameDir.path,
            "--assetsDir", assetsDir.path,
            "--assetIndex", index.get(),
            "--accessToken", "0",
            "--username", username.get(),
        )
    })
    doFirst {
        gameDir.mkdirs()
        if (!assetsDir.resolve("indexes/${index.get()}.json").isFile) {
            throw GradleException("The game's assets aren't downloaded yet. Run: ./incari assets")
        }
    }
}

tasks.named<JavaExec>("run") {
    description = "Runs the game on the desktop platform, offline, in run/."
    runsGame(repoRoot.dir("run").asFile, providers.gradleProperty("incari.username").orElse("Dev"))
}
