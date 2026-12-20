import net.fabricmc.loom.build.nesting.NestableJarGenerationTask
import net.fabricmc.loom.task.RemapJarTask

plugins {
    id("net.fabricmc.fabric-loom-remap") version "1.17.11"
    kotlin("jvm") version "2.4.0"
    kotlin("plugin.compose") version "2.4.0"
}

group = "dev.bchan.composemc"
version = "1.0.0"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    withSourcesJar()
}
kotlin { jvmToolchain(21) }

repositories {
    maven("https://maven.aliyun.com/repository/google")
    mavenCentral()
    maven("https://maven.aliyun.com/repository/public") { name = "AliyunPublic" }
}

val targets = mapOf(
    "windows-x64" to "skiko-awt-runtime-windows-x64",
    "linux-x64" to "skiko-awt-runtime-linux-x64",
    "macos-x64" to "skiko-awt-runtime-macos-x64",
    "macos-arm64" to "skiko-awt-runtime-macos-arm64",
    "android-x64" to "skiko-android-runtime-x64",
    "android-arm64" to "skiko-android-runtime-arm64",
)
val hostOs = System.getProperty("os.name").lowercase().let {
    when {
        it.startsWith("windows") -> "windows"
        it.contains("mac") || it.contains("darwin") -> "macos"
        else -> "linux"
    }
}
val hostArch = when (val arch = System.getProperty("os.arch").lowercase()) {
    "amd64", "x86_64", "x64" -> "x64"
    "aarch64", "arm64" -> "arm64"
    else -> arch
}
val target = providers.gradleProperty("composemcTarget").getOrElse("$hostOs-$hostArch")
val nativeArtifact = targets[target] ?: error("Unsupported composemcTarget $target. Choose from ${targets.keys}")
base.archivesName.set("composemc-$target")

// Only the Compose dependency graph belongs in the Fabric JAR.
val bundled = configurations.create("bundled") { isCanBeConsumed = false }
configurations.implementation { extendsFrom(bundled) }

dependencies {
    minecraft("com.mojang:minecraft:1.21.11")
    mappings("net.fabricmc:yarn:1.21.11+build.6:v2")
    modImplementation("net.fabricmc:fabric-loader:0.19.5")
    modImplementation("net.fabricmc.fabric-api:fabric-api:0.141.6+1.21.11")
    bundled("org.jetbrains.kotlin:kotlin-stdlib:2.4.0")
    bundled("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    bundled("org.jetbrains.compose.desktop:desktop-jvm:1.10.3")
    bundled("net.java.dev.jna:jna-platform:5.17.0")
    bundled("org.jetbrains.skiko:$nativeArtifact:0.9.37.4") { isTransitive = false }
}

loom {
    mixin {
        useLegacyMixinAp = true
        defaultRefmapName.set("composemc-refmap.json")
    }
    mods { create("composemc") { sourceSet(sourceSets.main.get()) } }
}

val nestedRuntime = tasks.register<NestableJarGenerationTask>("nestComposeRuntime") {
    from(bundled)
    uncompressNestedJars.set(false)
    outputDirectory.set(layout.buildDirectory.dir("nested/$target"))
}
tasks.named<RemapJarTask>("remapJar") {
    addNestedDependencies.set(true)
    nestedJars.from(nestedRuntime.map { it.outputDirectory.get().asFileTree.matching { include("*.jar") } })
}
tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") { expand("version" to project.version) }
}
