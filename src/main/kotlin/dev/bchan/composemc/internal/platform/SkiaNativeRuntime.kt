package dev.bchan.composemc.internal.platform

import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicReference
import dev.bchan.composemc.RuntimePlatform

/** Loads the distributed Bionic native on Android JVM launchers before desktop Skiko sees Linux. */
internal object SkiaNativeRuntime {
    private var initialized = false

    fun initialize() {
        if (initialized) return
        val runtime = RuntimePlatformDetector.detect()
        if (runtime.platform == RuntimePlatform.ANDROID) {
            val resource =
                when (runtime.architecture) {
                    RuntimeArchitecture.X86_64 -> "libskiko-android-x64.so"
                    RuntimeArchitecture.ARM64 -> "libskiko-android-arm64.so"
                    else -> error("Unsupported Android Skia architecture: ${runtime.architecture}")
                }
            // Dependency delivery/cache ownership stays with the Loader. This only extracts
            // the already-installed native resource to a loadable file, as Skiko does on desktop.
            val directory = Files.createTempDirectory("composemc-skiko-")
            val library = directory.resolve(resource)
            directory.toFile().deleteOnExit()
            library.toFile().deleteOnExit()
            requireNotNull(javaClass.classLoader.getResourceAsStream(resource)) {
                    "Android Skia native resource missing from runtime distribution: $resource"
                }
                .use { Files.copy(it, library, StandardCopyOption.REPLACE_EXISTING) }
            System.load(library.toAbsolutePath().toString())

            // Version-pinned Skiko 0.9.37.4: desktop JVM API and Android JNI share the ABI.
            // Mark it loaded before any Skia class tries to select a Linux/glibc native.
            val loader = Class.forName("org.jetbrains.skiko.Library")
            val lock = loader.getDeclaredField("loadingLock").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST") (lock.get(null) as AtomicReference<Any?>).set(null)
            Class.forName("org.jetbrains.skia.impl.Library").getMethod("_nAfterLoad").invoke(null)
        }
        initialized = true
    }
}
