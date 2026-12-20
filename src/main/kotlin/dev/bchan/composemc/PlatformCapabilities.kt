package dev.bchan.composemc

import dev.bchan.composemc.internal.platform.RuntimePlatformDetector

/** A runtime family with a measured ComposeMC capability profile. */
enum class RuntimePlatform {
    WINDOWS,
    MACOS,
    LINUX,
    ANDROID,
}

/** Evidence level for a runtime capability; false alone cannot represent this distinction. */
enum class CapabilityStatus {
    VERIFIED_SUPPORTED,
    UNAVAILABLE,
    UNVERIFIED,
}

/** Current, read-only support statement for the capabilities used by this host. */
data class PlatformCapabilities(
    val rendering: CapabilityStatus,
    val pointerInput: CapabilityStatus,
    val physicalKeyboard: CapabilityStatus,
    val clipboard: CapabilityStatus,
    val committedUnicode: CapabilityStatus,
    val structuredImeComposition: CapabilityStatus,
)

/** Immutable capability profile for the detected runtime. */
data class PlatformProfile(val runtime: RuntimePlatform, val capabilities: PlatformCapabilities)

/** Read-only capabilities detected for the running ComposeMC host. */
object ComposePlatform {
    /** The current runtime and its measured capability status. */
    val current: PlatformProfile
        get() = RuntimePlatformDetector.currentProfile()
}

/** Fixed measured profiles. This object intentionally has no mutation or override API. */
internal object PlatformProfiles {
    private val verified = CapabilityStatus.VERIFIED_SUPPORTED
    private val unverified = CapabilityStatus.UNVERIFIED

    fun forRuntime(runtime: RuntimePlatform): PlatformProfile =
        PlatformProfile(
            runtime,
            when (runtime) {
                RuntimePlatform.WINDOWS ->
                    PlatformCapabilities(verified, verified, verified, verified, verified, verified)
                RuntimePlatform.ANDROID ->
                    PlatformCapabilities(
                        verified,
                        verified,
                        verified,
                        verified,
                        verified,
                        CapabilityStatus
                            .UNAVAILABLE, // Composition is discarded before a pure Fabric mod can
                        // observe it.
                    )
                RuntimePlatform.LINUX,
                RuntimePlatform.MACOS ->
                    PlatformCapabilities(
                        unverified,
                        unverified,
                        unverified,
                        unverified,
                        unverified,
                        unverified,
                    )
            },
        )
}
