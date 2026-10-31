package com.mshar.rhstv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val releaseDate: String,
    val changelog: String,
    val apkUrl: String,
    val size: Long = 0,
)

sealed interface UpdateState {
  data object Idle : UpdateState
  data object Checking : UpdateState
  data class Available(val info: UpdateInfo) : UpdateState
  data class Downloading(val progress: Float, val info: UpdateInfo) : UpdateState
  data class ReadyToInstall(val file: File, val info: UpdateInfo) : UpdateState
  data class Error(val message: String) : UpdateState
}

class AppUpdater(private val context: Context) {
  private val http =
      OkHttpClient.Builder()
          .connectTimeout(10, TimeUnit.SECONDS)
          .readTimeout(60, TimeUnit.SECONDS)
          .build()

  /**
   * Checks for updates by querying version.json on GitHub or GitHub Releases API.
   * Returns UpdateInfo if an update with a higher versionCode is available, null otherwise.
   */
  suspend fun checkForUpdate(): UpdateInfo? = withContext(Dispatchers.IO) {
    val endpoints = listOf(VERSION_JSON_URL, RELEASES_API_URL)
    for (url in endpoints) {
      val info =
          runCatching {
            val request = Request.Builder().url(url).header("Accept", "application/json").build()
            http.newCall(request).execute().use { response ->
              if (!response.isSuccessful) return@use null
              val text = response.body?.string().orEmpty()
              parseUpdateInfo(url, text)
            }
          }.getOrNull()

      if (info != null && info.versionCode > BuildConfig.VERSION_CODE) {
        Log.i(TAG, "Update available: ${info.versionName} (${info.versionCode}) vs current ${BuildConfig.VERSION_CODE}")
        return@withContext info
      }
    }
    null
  }

  suspend fun downloadUpdate(info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
    val dir = File(context.cacheDir, "updates").apply { mkdirs() }
    val apkFile = File(dir, "update-${info.versionCode}.apk")
    if (apkFile.exists() && apkFile.length() > 0 && (info.size <= 0 || apkFile.length() == info.size)) {
      onProgress(1f)
      return@withContext apkFile
    }

    val request = Request.Builder().url(info.apkUrl).build()
    http.newCall(request).execute().use { response ->
      if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
      val body = response.body ?: throw IOException("Empty body")
      val total = if (info.size > 0) info.size else body.contentLength()
      var downloaded = 0L

      body.byteStream().use { input ->
        FileOutputStream(apkFile).use { output ->
          val buffer = ByteArray(32 * 1024)
          var read: Int
          while (input.read(buffer).also { read = it } != -1) {
            output.write(buffer, 0, read)
            downloaded += read
            if (total > 0) {
              onProgress((downloaded.toFloat() / total).coerceIn(0f, 1f))
            }
          }
        }
      }
    }
    onProgress(1f)
    apkFile
  }

  fun installUpdate(apkFile: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
    val intent =
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, "application/vnd.android.package-archive")
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    context.startActivity(intent)
  }

  private fun parseVersionCode(version: String): Int {
    val clean = version.removePrefix("v").trim()
    val parts = clean.split('.').mapNotNull { it.toIntOrNull() }
    return when (parts.size) {
      1 -> parts[0]
      2 -> parts[0] * 100 + parts[1]
      3 -> parts[0] * 10000 + parts[1] * 100 + parts[2]
      else -> 0
    }
  }

  private fun parseUpdateInfo(sourceUrl: String, jsonStr: String): UpdateInfo? {
    val o = JSONObject(jsonStr)
    return if (sourceUrl.contains("releases")) {
      val tag = o.optString("tag_name").removePrefix("v")
      val body = o.optString("body")
      val assets = o.optJSONArray("assets")
      var apkUrl = ""
      var size = 0L
      for (i in 0 until (assets?.length() ?: 0)) {
        val asset = assets?.optJSONObject(i) ?: continue
        val name = asset.optString("name")
        if (name.endsWith(".apk")) {
          apkUrl = asset.optString("browser_download_url")
          size = asset.optLong("size")
          break
        }
      }
      if (apkUrl.isEmpty()) return null
      val code = parseVersionCode(tag)
      if (code <= 0) return null
      UpdateInfo(
          versionCode = code,
          versionName = tag,
          releaseDate = o.optString("published_at").take(10),
          changelog = body,
          apkUrl = apkUrl,
          size = size,
      )
    } else {
      val code = o.optInt("versionCode")
      val name = o.optString("versionName")
      val date = o.optString("releaseDate")
      val changelog = o.optString("changelog")
      val apkUrl = o.optString("apkUrl")
      val size = o.optLong("size")
      if (apkUrl.isEmpty() || code <= 0) return null
      UpdateInfo(code, name, date, changelog, apkUrl, size)
    }
  }

  companion object {
    private const val TAG = "RhsUpdater"
    const val GITHUB_REPO = "sharginmikhail/rhs-mod"
    const val VERSION_JSON_URL = "https://raw.githubusercontent.com/$GITHUB_REPO/master/version.json"
    const val RELEASES_API_URL = "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
  }
}
