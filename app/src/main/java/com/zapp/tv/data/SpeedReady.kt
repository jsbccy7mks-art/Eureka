package com.zapp.tv.data

import androidx.profileinstaller.ProfileVerifier
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Whether Android has compiled this version of Axon ahead of time (see [Updater.install]). */
enum class SpeedReady {
    Yes, NotYet, Unknown;

    companion object {
        suspend fun check(): SpeedReady = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { k ->
                try {
                    // Answers a few seconds after Axon has opened.
                    val asked = ProfileVerifier.getCompilationStatusAsync()
                    asked.addListener({
                        val s = runCatching { asked.get() }.getOrNull()
                        if (k.isActive) {
                            k.resume(
                                when {
                                    s == null -> Unknown
                                    s.isCompiledWithProfile -> Yes
                                    s.hasProfileEnqueuedForCompilation() -> NotYet
                                    else -> Unknown
                                },
                            )
                        }
                    }, { it.run() })
                } catch (e: Exception) {
                    if (k.isActive) k.resume(Unknown)
                }
            }
        } ?: Unknown
    }
}
