package com.maxrave.simpmusic.access

// DplayMusic does not ship an iOS build; these keep the shared code compiling there.
private val memory = mutableMapOf<String, String>()

internal actual object AccessStore {
    actual fun get(key: String): String? = memory[key]

    actual fun put(
        key: String,
        value: String,
    ) {
        memory[key] = value
    }

    actual fun remove(key: String) {
        memory.remove(key)
    }
}

internal actual fun accessDeviceId(): String = "ios"

internal actual val accessUserAgent: String = "DplayMusicIOS"

internal actual fun accessPost(
    url: String,
    formBody: String,
    userAgent: String,
): Pair<Int, String> = throw UnsupportedOperationException("Not available on iOS")
