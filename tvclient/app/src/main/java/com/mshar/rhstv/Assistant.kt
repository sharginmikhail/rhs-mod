package com.mshar.rhstv

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Understands free phrases with Gemini: "комедию на вечер, не длинную" becomes genres, a kind
 * and real titles to look up in RHS. Only phrases the voice rules missed and searches the
 * viewer runs on purpose (voice, the keyboard's search key) come here: the free tier allows
 * 15 requests a minute per model. Answers are kept on the device for [CACHE_MS].
 */
class Assistant(
    private val context: Context,
    private val cacheDir: File,
    private val genres: suspend () -> List<Genre>,
) {
  val enabled: Boolean = BuildConfig.GEMINI_KEY.isNotBlank()

  /** Why the last [understand] gave nothing, in a few Russian words; null after a success. */
  @Volatile
  var lastError: String? = null
    private set

  private val http =
      OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).callTimeout(9, TimeUnit.SECONDS).build()

  private val memory = java.util.concurrent.ConcurrentHashMap<String, Any>()

  /**
   * What [phrase] asks for; [screen] tells where the viewer is ([BROWSE] or a player line from
   * [playerScreen]). Null when Gemini is off, unreachable or out of quota ([lastError] says which).
   */
  suspend fun understand(phrase: String, screen: String = BROWSE): Understanding? {
    val key = "${Smart.VERSION}|${if (screen == BROWSE) "browse" else "player"}|${Smart.normalize(phrase)}"
    return ask(key, Smart::parse) {
      Smart.request(phrase, screen, runCatching { genres() }.getOrDefault(emptyList()), year(), player = screen != BROWSE).toString()
    }
  }

  /** Ids of the [pool] titles that fit [phrase], best first (the second request of a search). */
  suspend fun pick(phrase: String, find: Understanding.Find, pool: List<Video>): List<Long>? {
    if (pool.isEmpty()) return null
    val key = "${Smart.VERSION}|pick|${Smart.normalize(phrase)}|${pool.map { it.id }.hashCode()}"
    return ask(key, Smart::parsePick) { Smart.pickRequest(phrase, find.summary, pool).toString() }
  }

  /** The answer for [key]: from memory, from the device copy, or from the first model that gives one. */
  @Suppress("UNCHECKED_CAST")
  private suspend fun <T : Any> ask(key: String, parse: (String) -> T?, body: suspend () -> String): T? {
    if (!enabled) return null
    (memory[key] as? T)?.let { return it.also { lastError = null } }
    return withContext(Dispatchers.IO) {
      val file = File(cacheDir, "ai-${key.hashCode().toUInt().toString(16)}.json")
      if (file.exists() && System.currentTimeMillis() - file.lastModified() < CACHE_MS) {
        runCatching { parse(file.readText()) }.getOrNull()?.let {
          memory[key] = it
          lastError = null
          return@withContext it
        }
      }
      val request = body()
      for (model in MODELS) {
        val answer = runCatching { call(model, request) }
        val text = answer.getOrNull()
        val parsed = text?.let(parse)
        if (parsed != null) {
          runCatching { file.writeText(text) }
          memory[key] = parsed
          lastError = null
          return@withContext parsed
        }
        lastError = describe(answer.exceptionOrNull())
      }
      null
    }
  }

  /** The model's JSON answer, or an exception: [GeminiException] for HTTP errors. */
  private fun call(model: String, body: String): String {
    val request =
        Request.Builder()
            .url("$API$model:generateContent")
            .header("x-goog-api-key", BuildConfig.GEMINI_KEY)
            .apply {
              // Lets the key be restricted to this app in Google Cloud (package + signing cert).
              header("X-Android-Package", context.packageName)
              certSha1?.let { header("X-Android-Cert", it) }
            }
            .post(body.toRequestBody(JSON))
            .build()
    val started = System.currentTimeMillis()
    http.newCall(request).execute().use { response ->
      val text = response.body?.string().orEmpty()
      val ms = System.currentTimeMillis() - started
      if (!response.isSuccessful) {
        Log.w(TAG, "$model ${response.code} ${ms}ms ${text.take(300)}")
        throw GeminiException(response.code)
      }
      val answer =
          org.json.JSONObject(text)
              .optJSONArray("candidates")
              ?.optJSONObject(0)
              ?.optJSONObject("content")
              ?.optJSONArray("parts")
              ?.optJSONObject(0)
              ?.optString("text")
              .orEmpty()
      Log.d(TAG, "$model 200 ${ms}ms ${answer.replace(Regex("\\s+"), " ")}")
      return answer
    }
  }

  private fun describe(e: Throwable?): String =
      when {
        e is GeminiException && e.code == 429 -> "лимит запросов Gemini"
        e is GeminiException && e.code >= 500 -> "Gemini перегружен"
        e is GeminiException -> "ошибка Gemini ${e.code}"
        e is java.io.InterruptedIOException -> "Gemini не ответил вовремя"
        e is IOException -> "нет связи с Gemini"
        else -> "Gemini не понял ответ"
      }

  private val certSha1: String? by lazy {
    if (Build.VERSION.SDK_INT < 28) return@lazy null
    runCatching {
          val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
          val cert = info.signingInfo?.apkContentsSigners?.firstOrNull() ?: return@runCatching null
          MessageDigest.getInstance("SHA-1").digest(cert.toByteArray()).joinToString("") { "%02X".format(it) }
        }
        .getOrNull()
  }

  private fun year() = Calendar.getInstance().get(Calendar.YEAR)

  private class GeminiException(val code: Int) : IOException("HTTP $code")

  companion object {
    const val BROWSE = "Экран: просмотр каталога."

    fun playerScreen(title: String?, season: Int, episode: Int): String =
        buildString {
          append("Экран: плеер")
          title?.let { append(", идёт «$it»") }
          if (episode > 0) append(", сезон ${season.coerceAtLeast(1)}, серия $episode")
          append('.')
        }

    private const val TAG = "RhsAi"
    private const val API = "https://generativelanguage.googleapis.com/v1beta/models/"

    // 3.5 Flash-Lite answers in 1-2 s; 3.5 Flash (2-3 s) takes over when it is out of quota or
    // overloaded. 3.8 Flash allows only 20 requests a day on the free tier.
    private val MODELS = listOf("gemini-3.5-flash-lite", "gemini-3.5-flash")
    private const val CACHE_MS = 30L * 24 * 60 * 60 * 1000
    private val JSON = "application/json; charset=utf-8".toMediaType()
  }
}

/** The nav rail section an [Understanding.Open] names. */
fun navItemFor(section: String): NavItem? =
    when (section) {
      "home" -> NavItem.Home
      "search" -> NavItem.Search
      "catalog" -> NavItem.Catalog
      "movies" -> NavItem.Movies
      "series" -> NavItem.Series
      "recommendations" -> NavItem.Recommendations
      "favorites" -> NavItem.Favorites
      "profile" -> NavItem.Profile
      else -> null
    }
