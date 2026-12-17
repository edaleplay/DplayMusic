package com.maxrave.simpmusic.access

import com.maxrave.logger.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.time.Clock

/** Small key/value store kept by each platform (Preferences on Desktop, SharedPreferences on Android). */
internal expect object AccessStore {
    fun get(key: String): String?

    fun put(
        key: String,
        value: String,
    )

    fun remove(key: String)
}

/** Stable id of this device, sent to the panel so it can count devices per code. */
internal expect fun accessDeviceId(): String

/** POSTs an already form-encoded body and returns (HTTP status, body). Blocking; called on IO. */
internal expect fun accessPost(
    url: String,
    formBody: String,
    userAgent: String,
): Pair<Int, String>

internal expect val accessUserAgent: String

/**
 * DplayMusic access control against the panel API.
 *
 * Request: `POST code=<code>&device_id=<id>` (form-urlencoded).
 * Response: `{ "ok": bool, "reason": "not_found|expired|max_devices_reached|db_not_found|server_error",
 *              "expires_at": "yyyy-MM-dd[ HH:mm:ss]", "days_left": int }`.
 */
object DplayAccess {
    private const val TAG = "DplayAccess"
    const val API_URL = "https://spotify.rebrandapps.xyz/login/api/spotube_api.php"

    private const val KEY_CODE = "saved_code"
    private const val KEY_EXPIRES = "expires_at"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    sealed interface Result {
        data class Granted(
            val expiresAt: String,
            val daysLeft: Int?,
        ) : Result

        data class Denied(
            val message: String,
            val clearCode: Boolean,
        ) : Result

        data class NetworkError(
            val message: String,
        ) : Result
    }

    val savedCode: String?
        get() = AccessStore.get(KEY_CODE)?.takeIf { it.isNotBlank() }

    /** Expiry date stored by the last successful validation, if any. */
    val savedExpiresAt: String?
        get() = AccessStore.get(KEY_EXPIRES)?.takeIf { it.isNotBlank() }

    fun clear() {
        AccessStore.remove(KEY_CODE)
        AccessStore.remove(KEY_EXPIRES)
    }

    /** True when [date] (yyyy-MM-dd…) is today or later. Unparseable dates count as valid. */
    fun isNotExpired(date: String?): Boolean {
        val day = date?.trim()?.take(10) ?: return true
        if (!Regex("""\d{4}-\d{2}-\d{2}""").matches(day)) return true
        val today =
            Clock.System
                .now()
                .toLocalDateTime(TimeZone.currentSystemDefault())
                .date
                .toString()
        return day >= today
    }

    suspend fun validate(code: String): Result =
        withContext(Dispatchers.IO) {
            val trimmed = code.trim()
            try {
                val body = "code=" + formEncode(trimmed) + "&device_id=" + formEncode(accessDeviceId())
                val (status, text) = accessPost(API_URL, body, accessUserAgent)
                Logger.i(TAG, "HTTP $status")
                val obj: JsonObject =
                    runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
                        ?: return@withContext Result.Denied("Respuesta inválida del servidor.", clearCode = false)
                val ok = obj["ok"].asBoolean()
                val reason = obj["reason"].asString().orEmpty()
                val expiresAt = obj["expires_at"].asString().orEmpty()
                val daysLeft = obj["days_left"].asString()?.toIntOrNull()
                Logger.i(TAG, "ok=$ok reason=$reason expires=$expiresAt daysLeft=$daysLeft")
                if (ok && isNotExpired(expiresAt)) {
                    AccessStore.put(KEY_CODE, trimmed)
                    AccessStore.put(KEY_EXPIRES, expiresAt)
                    Result.Granted(expiresAt, daysLeft)
                } else {
                    when (reason) {
                        "max_devices_reached" -> Result.Denied("❌ Límite de dispositivos alcanzado.", clearCode = true)
                        "not_found" -> Result.Denied("Código inválido ❌", clearCode = true)
                        "expired" -> Result.Denied("Código expirado ❌\nExpiró: $expiresAt", clearCode = true)
                        "db_not_found" -> Result.Denied("Error de configuración del servidor.", clearCode = false)
                        "server_error" -> Result.Denied("Error del servidor.", clearCode = false)
                        else ->
                            if (ok) {
                                Result.Denied("Código expirado ❌\nExpiró: $expiresAt", clearCode = true)
                            } else {
                                Result.Denied("Acceso denegado ❌", clearCode = true)
                            }
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Logger.w(TAG, "Connection error: ${e::class.simpleName}")
                Result.NetworkError("Error de conexión con el servidor.\nRevisa tu internet e inténtalo de nuevo.")
            }
        }

    /** application/x-www-form-urlencoded encoding of one value (UTF-8). */
    private fun formEncode(value: String): String {
        val sb = StringBuilder()
        for (b in value.encodeToByteArray()) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            when {
                ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '*' -> sb.append(ch)
                ch == ' ' -> sb.append('+')
                else -> sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0xF])
            }
        }
        return sb.toString()
    }

    private fun JsonElement?.asString(): String? = (this as? JsonPrimitive)?.content

    private fun JsonElement?.asBoolean(): Boolean {
        val p = this as? JsonPrimitive ?: return false
        return when (p.content.lowercase()) {
            "true", "1", "yes" -> true
            else -> false
        }
    }
}
