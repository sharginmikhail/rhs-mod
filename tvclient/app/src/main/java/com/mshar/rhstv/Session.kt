package com.mshar.rhstv

import android.content.Context
import android.media.MediaDrm
import android.os.Build
import androidx.media3.common.C
import java.util.UUID

/** Login token and the per-install device id the server ties QR logins to. */
class Session(context: Context) {
  private val prefs = context.getSharedPreferences("rhs", Context.MODE_PRIVATE)

  var token: String?
    get() = prefs.getString("token", null)
    set(value) = prefs.edit().putString("token", value).apply()

  var userId: Long
    get() = prefs.getLong("user_id", 0)
    set(value) = prefs.edit().putLong("user_id", value).apply()

  var preferredAudio: String?
    get() = prefs.getString("preferred_audio", null)
    set(value) = prefs.edit().putString("preferred_audio", value).apply()

  var resizeMode: Int
    get() = prefs.getInt("resize_mode", 0)
    set(value) = prefs.edit().putInt("resize_mode", value).apply()

  fun signOut(cacheDir: java.io.File? = null) {
    prefs.edit().remove("token").remove("user_id").apply()
    cacheDir?.listFiles { f -> f.name.startsWith("api-") }?.forEach { runCatching { it.delete() } }
  }

  val deviceUuid: String =
      prefs.getString("device_uuid", null)
          ?: UUID.randomUUID().toString().also { prefs.edit().putString("device_uuid", it).apply() }
}

fun deviceName(): String = Build.MODEL

/** Widevine security level and HDCP of this device, e.g. "Widevine L1 · HDCP v2.3". */
fun widevineSummary(): String =
    try {
      val drm = MediaDrm(C.WIDEVINE_UUID)
      try {
        val level = drm.getPropertyString("securityLevel")
        val hdcp = runCatching { drm.getPropertyString("hdcpLevel") }.getOrDefault("?")
        "Widevine $level · HDCP $hdcp"
      } finally {
        if (Build.VERSION.SDK_INT >= 28) drm.close() else @Suppress("DEPRECATION") drm.release()
      }
    } catch (e: Exception) {
      "Widevine недоступен: ${e.message}"
    }
