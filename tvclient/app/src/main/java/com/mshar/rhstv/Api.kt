package com.mshar.rhstv

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : Exception(message)

/**
 * Client for the RHS backend. Paths, headers and request bodies follow the original app
 * (see ANALYSIS.md next to this project).
 */
class RhsApi(private val session: Session, private val cacheDir: File) {
  private val http =
      OkHttpClient.Builder()
          .connectTimeout(15, TimeUnit.SECONDS)
          .readTimeout(30, TimeUnit.SECONDS)
          .build()

  fun qrUrl(): String =
      "${SITE}/auth/qr/${session.deviceUuid}?os=android&device=${Uri.encode(deviceName())}"

  suspend fun login(login: String, password: String): String {
    val body =
        JSONObject()
            .put("login", login)
            .put("password", password)
            .put("uuid", session.deviceUuid)
            .put("os", "android")
            .put("device", deviceName())
    val response = post("api/login", body) as? JSONObject
    val userObj = response?.optJSONObject("user")
    userObj?.optLong("id")?.takeIf { it > 0 }?.let { session.userId = it }
    return response?.str("token") ?: throw ApiException(0, "Сервер не вернул токен")
  }

  /** Token once the QR login has been confirmed on the phone, null while still waiting. */
  suspend fun checkQrLogin(): String? =
      try {
        (get("go/login/${session.deviceUuid}") as? JSONObject)?.str("token")
      } catch (e: ApiException) {
        if (e.code in 400..499) null else throw e
      }

  suspend fun logout() {
    runCatching { post("api/logout", JSONObject()) }
    clearMemoryCache()
  }

  fun clearMemoryCache() {
    favoriteChanges.clear()
    favoriteIds = null
    genreCache = null
    cache.clear()
  }

  /** The signed-in user with their subscription; remembers the id progress reports need. */
  suspend fun user(): UserInfo {
    val response = get("api/user") as? JSONObject ?: JSONObject()
    val user = response.optJSONObject("user") ?: response
    val sub = user.optJSONObject("subscription")
    val plan = sub?.optJSONObject("plan")
    val meta = user.optJSONObject("subscription_meta") ?: response.optJSONObject("subscription_meta")
    val info =
        UserInfo(
            id = user.optLong("id"),
            name =
                listOfNotNull(user.str("first_name"), user.str("last_name")).joinToString(" ").ifBlank {
                  user.str("nickname") ?: user.str("email") ?: "Профиль"
                },
            email = user.str("email"),
            subscription =
                sub?.let {
                  Subscription(
                      plan = plan?.str("name") ?: it.str("name"),
                      price = plan?.str("amount")?.let { a -> "$a ${plan.str("currency")?.let(::currencySign) ?: "₽"}" },
                      active = it.optBoolean("active") || it.str("status") == "active",
                      cancelled = it.optBoolean("is_cancelled"),
                      nextPayment = it.str("next_payment_date")?.take(10),
                      periodDays = it.optInt("period_days"),
                  )
                },
            remainingDays = meta?.optInt("remaining_days")?.takeIf { it > 0 },
            autoRenew = user.optBoolean("auto_renew"),
            hasCard = user.optBoolean("has_card"),
        )
    if (info.id > 0) session.userId = info.id
    return info
  }

  suspend fun setAutoRenew(on: Boolean) {
    post("api/subscription/auto-renew", JSONObject().put("auto_renew", on))
  }

  // List endpoints take `cached`: true answers from the copy saved on the device (or null),
  // so a screen paints at once and then refreshes from the slow server.

  suspend fun continueWatching(cached: Boolean = false): List<Video>? =
      fetch("api/video/history", cached = cached)?.let(Video::collect)

  suspend fun mainCarousel(cached: Boolean = false): List<Video>? =
      fetch("api/video/main", cached = cached)?.let(Video::collect)

  /** A home row of the original: news, expected_releases, releases_rhs, top_week, ... */
  suspend fun section(key: String, cached: Boolean = false): List<Video>? =
      fetch("api/video/main/$key", cached = cached)?.let(Video::collect)

  /** High-rated films and series (the original's "Рекомендации", rating 8.0+). */
  suspend fun recommendations(cached: Boolean = false): List<Video>? =
      fetch("api/recommendation", mapOf("page" to "1"), cached)?.let(Video::collect)

  /**
   * One page of the catalog as the original pages it: 60 at a time, by type ("movie",
   * "series") or by genre. Type and genre together: the genre's page filtered by type.
   */
  suspend fun catalogPage(type: String?, genreId: Long?, page: Int, cached: Boolean = false): CatalogPage? {
    val (path, query) = catalogRequest(type, genreId, page)
    val response = fetch(path, query, cached) ?: return null
    val items = Video.collect(response).filter { it.type !in NOT_TITLES && (type == null || it.type == type) }
    val more = (response as? JSONObject)?.takeIf { it.has("has_more") }?.optBoolean("has_more")
    return CatalogPage(items, more ?: (Video.collect(response).size >= PAGE_SIZE))
  }

  private fun catalogRequest(type: String?, genreId: Long?, page: Int): Pair<String, Map<String, String>> {
    val query = linkedMapOf("page" to "$page", "limit" to "$PAGE_SIZE")
    val path =
        when {
          genreId != null -> "api/videos".also { query["genres"] = "$genreId" }
          type != null -> "api/videos/types/$type"
          else -> "api/videos"
        }
    return path to query
  }

  /**
   * Fills the device copy of every tab in the background so each opens at once: films,
   * series, every genre, favorites, recommendations. Copies younger than [maxAgeMs] are left
   * alone, and at most two requests run at a time: the catalog takes RHS's server 8-10 s each.
   */
  suspend fun warmCache(maxAgeMs: Long = 3 * 60 * 60 * 1000L) = coroutineScope {
    val genres = runCatching { genres() }.getOrNull().orEmpty()
    val requests =
        buildList {
              add(catalogRequest("movie", null, 1))
              add(catalogRequest("series", null, 1))
              genres.forEach { add(catalogRequest(null, it.id, 1)) }
              add("api/user/favorites" to emptyMap())
              add("api/recommendation" to mapOf("page" to "1"))
            }
            .filter { (path, query) -> cacheAgeMs(path, query) > maxAgeMs }
    Log.d(TAG, "warming ${requests.size} tabs")
    val gate = Semaphore(2)
    requests.forEach { (path, query) -> launch { gate.withPermit { runCatching { get(path, query) } } } }
  }

  private fun cacheAgeMs(path: String, query: Map<String, String>): Long =
      cacheFile(url(path, query).toString()).let { if (it.exists()) System.currentTimeMillis() - it.lastModified() else Long.MAX_VALUE }

  suspend fun favorites(cached: Boolean = false): List<Video>? =
      fetch("api/user/favorites", cached = cached)?.let(Video::collect)?.also { list ->
        favoriteIds = list.mapTo(HashSet()) { it.id }
      }

  /** Genres as the server lists them, in its order. */
  suspend fun genres(cached: Boolean = false): List<Genre>? {
    genreCache?.let { return it }
    val response = fetch("api/genres", cached = cached) ?: return null
    val out = mutableListOf<Genre>()
    fun walk(node: Any?) {
      when (node) {
        is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
        is JSONObject -> {
          val name = node.str("name")
          if (name != null && node.has("id")) {
            val previews = node.optJSONArray("preview_urls")
            out += Genre(node.optLong("id"), name, (0 until (previews?.length() ?: 0)).mapNotNull { previews?.optString(it)?.takeIf(String::isNotBlank) })
          } else node.keys().forEach { walk(node.opt(it)) }
        }
      }
    }
    walk(response)
    return out.distinctBy { it.id }.also { if (!cached) genreCache = it }
  }

  private var genreCache: List<Genre>? = null

  /** Films and series of one genre, first page. */
  suspend fun byGenre(id: Long): List<Video> = catalogPage(null, id, 1)?.items.orEmpty()

  suspend fun setFavorite(id: Long, favorite: Boolean) {
    if (favorite) post("api/videos/$id/favorite", JSONObject()) else delete("api/videos/$id/favorite")
    favoriteChanges[id] = favorite
    cache[id]?.let { (time, v) -> cache[id] = time to v.copy(isFavorite = favorite) }
  }

  /** What "В избранное" stores for [v]: the series for one of its episodes ("Продолжить просмотр"). */
  fun favoriteId(v: Video): Long = if (v.type == "episode" && v.seriesId > 0) v.seriesId else v.id

  /**
   * [v] with its real favorite state: one set here wins (lists saved on the device still carry
   * the old one); an episode takes its series' state from the favorites list.
   */
  fun withFavorite(v: Video): Video {
    val id = favoriteId(v)
    val state = favoriteChanges[id] ?: if (id != v.id) favoriteIds?.let { id in it } else null
    return if (state == null || state == v.isFavorite) v else v.copy(isFavorite = state)
  }

  private val favoriteChanges = java.util.concurrent.ConcurrentHashMap<Long, Boolean>()

  @Volatile private var favoriteIds: Set<Long>? = null

  suspend fun search(query: String): List<Video> =
      Video.collect(get("api/search", mapOf("q" to query)))

  /** Popular queries; the server's exact shape is unknown, so take any strings it offers. */
  suspend fun popularSearches(): List<String> {
    val out = mutableListOf<String>()
    fun walk(node: Any?) {
      when (node) {
        is String -> if (node.isNotBlank() && node.length < 40) out += node
        is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
        is JSONObject ->
            (node.str("query") ?: node.str("title") ?: node.str("name"))?.let { out += it }
                ?: node.keys().forEach { walk(node.opt(it)) }
      }
    }
    walk(get("api/search/popular"))
    return out.distinct().take(8)
  }

  /**
   * A video with its seasons, episodes and actors. For a big series the server takes up to
   * ~20 s, so full answers are kept for a couple of minutes (card -> player reuses them).
   */
  suspend fun video(id: Long): Video {
    cache[id]?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.let { return it.second }
    val response =
        get("api/videos/$id", mapOf("expand" to "seasons,episodes,actors")) as? JSONObject
            ?: throw ApiException(0, "Неожиданный ответ сервера")
    return withFavorite(Video.from(response)).also { cache[id] = System.currentTimeMillis() to it }
  }

  /** The same video without episodes and actors: answers in a moment even for big series. */
  suspend fun videoBrief(id: Long): Video {
    cache[id]?.takeIf { System.currentTimeMillis() - it.first < CACHE_MS }?.let { return it.second }
    val response = get("api/videos/$id") as? JSONObject ?: throw ApiException(0, "Неожиданный ответ сервера")
    return withFavorite(Video.from(response))
  }

  private val cache = java.util.concurrent.ConcurrentHashMap<Long, Pair<Long, Video>>()

  /** Requests in flight at once: the home screen alone starts 13, and the server refused 6 of them. */
  private val gate = Semaphore(MAX_PARALLEL)

  /** Off in tests on the debug build, so trying the player leaves the account's history alone. */
  @Volatile var reportViews = true

  /** Same report the original player sends every 5 s; drives "continue watching". */
  suspend fun sendView(videoId: Long, positionSec: Long) {
    if (!reportViews) return
    val userId = session.userId.takeIf { it > 0 } ?: user().id
    post(
        "go/batch-views",
        JSONObject()
            .put("user_id", userId)
            .put("video_id", videoId)
            .put("watched_seconds", positionSec)
            .put("timestamp", System.currentTimeMillis() / 1000),
    )
  }

  private suspend fun fetch(path: String, query: Map<String, String> = emptyMap(), cached: Boolean): Any? =
      if (cached) peek(path, query) else get(path, query)

  private fun url(path: String, query: Map<String, String>) =
      (BASE + path).toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()

  /** Every successful list answer is saved here, keyed by URL. */
  private fun cacheFile(url: String) = File(cacheDir, "api-${url.hashCode().toUInt().toString(16)}.json")

  private suspend fun peek(path: String, query: Map<String, String>): Any? =
      withContext(Dispatchers.IO) {
        runCatching { cacheFile(url(path, query).toString()).takeIf { it.exists() }?.readText()?.let(::parse) }.getOrNull()
      }

  private suspend fun get(path: String, query: Map<String, String> = emptyMap()): Any {
    val url = url(path, query)
    val result = execute(Request.Builder().url(url).get(), path)
    if (path.startsWith("api/video") || path.startsWith("api/genres") || path.startsWith("api/recommendation") ||
        path.startsWith("api/user/favorites")) {
      withContext(Dispatchers.IO) { runCatching { cacheFile(url.toString()).writeText(result.toString()) } }
    }
    return result
  }

  private suspend fun post(path: String, body: JSONObject): Any =
      execute(Request.Builder().url(BASE + path).post(body.toString().toRequestBody(JSON)), path)

  private suspend fun delete(path: String): Any =
      execute(Request.Builder().url(BASE + path).delete(), path)

  private suspend fun execute(builder: Request.Builder, path: String): Any =
      withContext(Dispatchers.IO) {
        builder.header("Accept", "application/json").header("X-Platform", "android_tv")
        session.token?.let { builder.header("Authorization", "Bearer $it") }
        val started = System.currentTimeMillis()
        val call =
            try {
              // A few at a time, and a request the server refused unprocessed goes again.
              gate.withPermit {
                retryRefused(onRetry = { Log.w(TAG, "refused, try $it: $path") }) { http.newCall(builder.build()).execute() }
              }
            } catch (e: IOException) {
              Log.w(TAG, "failed ${System.currentTimeMillis() - started}ms $path: $e")
              throw e
            }
        call.use { response ->
          val text = response.body?.string().orEmpty()
          val ms = System.currentTimeMillis() - started
          // Login answers carry the token, so their bodies stay out of logcat; elsewhere
          // tokens and personal fields are blanked.
          val logged = if ("login" in path) "(тело скрыто)" else text.replace(PRIVATE, "\"$1\":\"…\"").take(LOG_LIMIT)
          Log.d(TAG, "${response.code} ${ms}ms $path $logged")
          val parsed = parse(text)
          if (!response.isSuccessful) {
            val obj = parsed as? JSONObject
            val message = obj?.str("message") ?: obj?.str("error") ?: "HTTP ${response.code}"
            throw ApiException(response.code, message)
          }
          parsed
        }
      }

  private fun parse(text: String): Any =
      if (text.isBlank()) JSONObject()
      else
          try {
            JSONTokener(text).nextValue()
          } catch (e: JSONException) {
            text
          }

  private fun currencySign(code: String): String =
      when (code.uppercase()) {
        "RUB", "RUR" -> "₽"
        "USD" -> "$"
        "EUR" -> "€"
        else -> code
      }

  companion object {
    const val SITE = "https://redheadsound.studio"
    const val BASE = "$SITE/"
    /** Where the subscription is paid for and changed: the site, opened on the phone by QR. */
    const val SUBSCRIPTION_URL = "$SITE/profile/subscription"
    private const val TAG = "RhsApi"
    private const val LOG_LIMIT = 4000
    private const val CACHE_MS = 2 * 60 * 1000L
    private const val PAGE_SIZE = 60
    private const val MAX_PARALLEL = 6
    private val NOT_TITLES = setOf("episode", "season", "trailer")
    private val PRIVATE =
        Regex("\"(token|access_token|refresh_token|email|phone|telegram_id|fcm_token|logged_ip|b_bay)\"\\s*:\\s*\"[^\"]*\"")
    private val JSON = "application/json; charset=utf-8".toMediaType()
  }
}

data class UserInfo(
    val id: Long,
    val name: String,
    val email: String?,
    val subscription: Subscription?,
    val remainingDays: Int?,
    val autoRenew: Boolean,
    val hasCard: Boolean,
)

data class Subscription(
    val plan: String?,
    val price: String?,
    val active: Boolean,
    val cancelled: Boolean,
    val nextPayment: String?,
    val periodDays: Int,
)

/** [previews]: posters the server picks for the genre (the original's genre buttons show them). */
data class Genre(val id: Long, val name: String, val previews: List<String> = emptyList())

data class CatalogPage(val items: List<Video>, val hasMore: Boolean)

data class Video(
    val id: Long,
    val title: String,
    val type: String?,
    val description: String?,
    val previewUrl: String?,
    val year: Int,
    val genres: List<String>,
    val ratingKp: String?,
    val ratingImdb: String?,
    val actors: List<String>,
    val isFavorite: Boolean,
    val seriesId: Long,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val url: String?,
    val licenseUrl: String?,
    val hls: String?,
    val lastPositionSec: Long,
    val durationSec: Long,
    val skipIntroFrom: Long,
    val skipIntroTo: Long,
    val creditsFrom: Long,
    val forSubscribers: Boolean,
    val episodes: List<Video>,
    val contentId: String? = null,
) {
  val isPlayable: Boolean
    get() = !url.isNullOrBlank() || !hls.isNullOrBlank()

  val isSeries: Boolean
    get() = episodes.isNotEmpty() || type == "series"

  val progress: Float
    get() = if (durationSec > 0) (lastPositionSec.toFloat() / durationSec).coerceIn(0f, 1f) else 0f

  val isWatched: Boolean
    get() = durationSec > 0 && lastPositionSec >= durationSec - 120

  val kindLabel: String?
    get() =
        when (type) {
          "series" -> "Сериал"
          "movie" -> "Фильм"
          "episode" -> "Серия"
          "trailer" -> "Трейлер"
          else -> null
        }

  val subtitle: String
    get() =
        listOfNotNull(year.takeIf { it > 0 }?.toString(), genres.firstOrNull()).joinToString(" · ")

  val seasons: List<Int>
    get() = episodes.map { it.seasonNumber }.distinct().sorted()

  /** Episode to offer on "Продолжить": the last one started, or the next after a finished one. */
  fun episodeToResume(): Video? {
    if (episodes.isEmpty()) return null
    val started = episodes.lastOrNull { it.lastPositionSec > 0 } ?: return episodes.first()
    if (!started.isWatched) return started
    return episodes.getOrNull(episodes.indexOf(started) + 1) ?: started
  }

  fun episodeAfter(episode: Video): Video? = episodes.getOrNull(episodes.indexOfFirst { it.id == episode.id } + 1)

  fun episodeBefore(episode: Video): Video? =
      episodes.indexOfFirst { it.id == episode.id }.takeIf { it > 0 }?.let { episodes[it - 1] }

  companion object {
    fun from(json: JSONObject): Video {
      val o = if (!json.has("id") && json.optJSONObject("data") != null) json.getJSONObject("data") else json
      val episodes = buildList {
        addAll(collect(o.opt("episodes")))
        o.optJSONArray("seasons")?.let { seasons ->
          for (i in 0 until seasons.length()) {
            val season = seasons.optJSONObject(i) ?: continue
            val number = season.optInt("season_number", season.optInt("number"))
            collect(season.opt("episodes")).forEach {
              add(if (it.seasonNumber == 0 && number > 0) it.copy(seasonNumber = number) else it)
            }
          }
        }
      }
      val episodeNumber = o.optInt("episode_number")
      return Video(
          id = o.optLong("id"),
          title = o.str("title") ?: if (episodeNumber > 0) "Серия $episodeNumber" else "Без названия",
          type = o.str("type"),
          description = o.str("description"),
          previewUrl = o.str("preview_url"),
          year = o.optInt("year"),
          genres = names(o.opt("genres")).ifEmpty { names(o.opt("genre")) },
          ratingKp = rating(o.opt("rating_kp")),
          ratingImdb = rating(o.opt("rating_imdb")),
          actors = names(o.opt("actors")),
          isFavorite = o.optBoolean("is_favorite"),
          seriesId = o.optLong("series_id"),
          seasonNumber = o.optInt("season_number"),
          episodeNumber = episodeNumber,
          url = o.str("url"),
          licenseUrl = o.str("license_url"),
          contentId = o.str("content_id") ?: o.str("contentId"),
          hls = o.str("hls"),
          lastPositionSec = o.optLong("last_position"),
          durationSec = o.optLong("duration"),
          skipIntroFrom = o.optLong("skip_intro_appear"),
          skipIntroTo = o.optLong("skip_intro_disappear"),
          creditsFrom = o.optLong("credits_button_appear"),
          forSubscribers = o.optBoolean("is_for_subscribers"),
          episodes =
              episodes
                  .distinctBy { it.id }
                  .sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber })),
      )
    }

    /** Every video-like object anywhere in [node], in order, without duplicates. */
    fun collect(node: Any?): List<Video> {
      val out = mutableListOf<Video>()
      walk(node, out)
      return out.distinctBy { it.id }
    }

    private fun walk(node: Any?, out: MutableList<Video>) {
      when (node) {
        is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), out)
        is JSONObject ->
            if (looksLikeVideo(node)) out += from(node)
            else node.keys().forEach { walk(node.opt(it), out) }
      }
    }

    private fun looksLikeVideo(o: JSONObject): Boolean =
        o.has("id") &&
            o.has("title") &&
            (o.has("type") || o.has("preview_url") || o.has("url") || o.has("episode_number"))

    private fun names(node: Any?): List<String> =
        when (node) {
          is String -> listOf(node)
          is JSONObject ->
              listOfNotNull(
                  node.str("name") ?: node.str("title") ?: node.str("full_name")
                      ?: listOfNotNull(node.str("first_name"), node.str("last_name")).joinToString(" ").ifBlank { null })
          is JSONArray -> (0 until node.length()).flatMap { names(node.opt(it)) }
          else -> emptyList()
        }

    private fun rating(node: Any?): String? =
        when (node) {
          is Number -> node.toDouble().takeIf { it > 0 }?.let { "%.1f".format(it).replace('.', ',') }
          is String -> node.takeIf { it.isNotBlank() && it != "0" }?.replace('.', ',')
          else -> null
        }
  }
}

/** optString() turns JSON null into "null"; this returns a real null instead. */
fun JSONObject.str(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

fun errorText(e: Throwable): String =
    when (e) {
      is ApiException ->
          when (e.code) {
            401,
            422 -> "Неверный логин или пароль (${e.message})"
            else -> "Ошибка сервера ${e.code}: ${e.message}"
          }
      is java.net.UnknownHostException -> "Нет интернета (или сервер RHS недоступен)"
      is java.net.SocketTimeoutException -> "Сервер RHS не ответил вовремя"
      is IOException -> "Нет связи с сервером RHS"
      else -> e.message ?: e.toString()
    }


