package com.maxrave.simpmusic.access

import com.maxrave.simpmusic.machineId
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID
import java.util.prefs.Preferences

private val prefs: Preferences by lazy { Preferences.userRoot().node("DplayMusic/Access") }

private val http: HttpClient by lazy {
    HttpClient
        .newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()
}

internal actual object AccessStore {
    actual fun get(key: String): String? = prefs.get(key, null)

    actual fun put(
        key: String,
        value: String,
    ) {
        prefs.put(key, value)
        runCatching { prefs.flush() }
    }

    actual fun remove(key: String) {
        prefs.remove(key)
        runCatching { prefs.flush() }
    }
}

/** A hash of the OS machine id when available, otherwise a random id persisted on first use. */
internal actual fun accessDeviceId(): String {
    AccessStore.get("device_id")?.takeIf { it.isNotBlank() }?.let { return it }
    val id = "pc-" + (machineId()?.take(24) ?: UUID.randomUUID().toString().replace("-", "").take(24))
    AccessStore.put("device_id", id)
    return id
}

internal actual val accessUserAgent: String = "DplayMusicDesktop"

internal actual fun accessPost(
    url: String,
    formBody: String,
    userAgent: String,
): Pair<Int, String> {
    val request =
        HttpRequest
            .newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .header("User-Agent", userAgent)
            .POST(HttpRequest.BodyPublishers.ofString(formBody))
            .build()
    val response = http.send(request, HttpResponse.BodyHandlers.ofString())
    return response.statusCode() to response.body()
}
