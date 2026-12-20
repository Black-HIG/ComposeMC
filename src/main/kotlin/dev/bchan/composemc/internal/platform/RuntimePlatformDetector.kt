package dev.bchan.composemc.internal.platform

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import dev.bchan.composemc.PlatformProfile
import dev.bchan.composemc.PlatformProfiles
import dev.bchan.composemc.RuntimePlatform

enum class RuntimeArchitecture {
    X86_64,
    ARM64,
    X86,
    ARM32,
    UNKNOWN,
}

data class RuntimeIdentity(
    val platform: RuntimePlatform,
    val architecture: RuntimeArchitecture,
)

object RuntimePlatformDetector {
    private val getprop = Path.of("/system/bin/getprop")
    private val androidApex = Path.of("/apex/com.android.runtime")
    private val systemLibcCandidates =
        listOf(Path.of("/system/lib/libc.so"), Path.of("/system/lib64/libc.so"))

    fun detect(): RuntimeIdentity {
        val environment = System.getenv()
        val getpropPresent = Files.isRegularFile(getprop)
        val apexPresent = Files.isDirectory(androidApex)
        val androidRootPresent = !environment["ANDROID_ROOT"].isNullOrBlank()
        val androidDataPresent = !environment["ANDROID_DATA"].isNullOrBlank()
        val bionicMapping = findBionicMapping()
        val systemLibcPresent = systemLibcCandidates.any(Files::exists)
        val isAndroid =
            bionicMapping != null ||
                (getpropPresent && apexPresent) ||
                (getpropPresent && androidRootPresent && androidDataPresent && systemLibcPresent)
        val platform = classify(System.getProperty("os.name", ""), isAndroid)
        return RuntimeIdentity(
            platform = platform,
            architecture = normalizeArchitecture(System.getProperty("os.arch", "")),
        )
    }

    fun currentProfile(): PlatformProfile = PlatformProfiles.forRuntime(detect().platform)

    /** Kept pure so capability semantics can be tested without a graphical runtime. */
    fun classify(osName: String, androidRuntimeDetected: Boolean): RuntimePlatform =
        when {
            androidRuntimeDetected -> RuntimePlatform.ANDROID
            osName.lowercase(Locale.ROOT).contains("mac") ||
                osName.lowercase(Locale.ROOT).contains("darwin") -> RuntimePlatform.MACOS
            osName.lowercase(Locale.ROOT).contains("win") -> RuntimePlatform.WINDOWS
            else -> RuntimePlatform.LINUX
        }

    fun normalizeArchitecture(value: String): RuntimeArchitecture =
        when (value.lowercase(Locale.ROOT)) {
            "amd64",
            "x86_64",
            "x64" -> RuntimeArchitecture.X86_64
            "aarch64",
            "arm64",
            "arm64-v8a" -> RuntimeArchitecture.ARM64
            "x86",
            "i386",
            "i486",
            "i586",
            "i686" -> RuntimeArchitecture.X86
            "arm",
            "arm32",
            "armeabi-v7a" -> RuntimeArchitecture.ARM32
            else -> RuntimeArchitecture.UNKNOWN
        }

    private fun relevantMappings(): List<String> = runCatching {
        Files.readAllLines(Path.of("/proc/self/maps"), StandardCharsets.UTF_8)
            .filter(::isAndroidRuntimeMapping)
    }
        .getOrDefault(emptyList())

    private fun findBionicMapping(): String? = relevantMappings().firstOrNull()

    private fun isAndroidRuntimeMapping(line: String): Boolean {
        val lower = line.lowercase(Locale.ROOT)
        return lower.contains("/apex/com.android.runtime/") ||
            lower.contains("/bionic/") ||
            lower.contains("/system/lib/libc.so") ||
            lower.contains("/system/lib64/libc.so")
    }
}
