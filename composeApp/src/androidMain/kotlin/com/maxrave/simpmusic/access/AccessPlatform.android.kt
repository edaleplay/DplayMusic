package com.maxrave.simpmusic.access

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import org.koin.mp.KoinPlatform.getKoin
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

private val context: Context get() = getKoin().get()

private val prefs: SharedPreferences by lazy {
    context.getSharedPreferences("dplay_access", Context.MODE_PRIVATE)
}

internal actual object AccessStore {
    actual fun get(key: String): String? = prefs.getString(key, null)

    actual fun put(
        key: String,
        value: String,
    ) {
        prefs.edit().putString(key, value).apply()
    }

    actual fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}

/** ANDROID_ID: stable per device and app signing key; a random id only if the system gives none. */
@SuppressLint("HardwareIds")
internal actual fun accessDeviceId(): String {
    val androidId =
        runCatching { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }
    if (androidId != null) return androidId
    AccessStore.get("device_id")?.takeIf { it.isNotBlank() }?.let { return it }
    val id = UUID.randomUUID().toString().replace("-", "").take(16)
    AccessStore.put("device_id", id)
    return id
}

internal actual val accessUserAgent: String = "DplayMusicAndroid"

internal actual fun accessPost(
    url: String,
    formBody: String,
    userAgent: String,
): Pair<Int, String> {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.requestMethod = "POST"
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        conn.doOutput = true
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Cache-Control", "no-cache")
        conn.setRequestProperty("User-Agent", userAgent)
        conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
        val status = conn.responseCode
        val stream = if (status in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        return status to text
    } finally {
        conn.disconnect()
    }
}
