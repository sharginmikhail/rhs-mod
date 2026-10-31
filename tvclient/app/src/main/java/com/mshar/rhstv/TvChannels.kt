package com.mshar.rhstv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Publishes "Continue Watching" items to the Android TV / Google TV home screen
 * ("Watch Next" / "Play Next" system channel).
 */
object TvChannels {
  private const val TAG = "RhsTvChannels"

  suspend fun syncContinueWatching(context: Context, videos: List<Video>) = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return@withContext
    runCatching {
      val cr = context.contentResolver
      val existing = mutableSetOf<Long>()

      val cursor = cr.query(
          TvContractCompat.WatchNextPrograms.CONTENT_URI,
          arrayOf(TvContractCompat.WatchNextPrograms._ID, TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID),
          null,
          null,
          null,
      )
      cursor?.use { c ->
        val provIdIdx = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID)
        while (c.moveToNext()) {
          val provId = c.getString(provIdIdx)?.toLongOrNull()
          if (provId != null) existing += provId
        }
      }

      for (v in videos.take(10)) {
        if (v.lastPositionSec <= 0 || v.isWatched) continue
        val playIntent =
            Intent(context, MainActivity::class.java).apply {
              action = Intent.ACTION_VIEW
              data = Uri.parse("rhs://play/${v.id}")
            }
        val builder =
            WatchNextProgram.Builder()
                .setType(if (v.isSeries) TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE else TvContractCompat.WatchNextPrograms.TYPE_MOVIE)
                .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                .setInternalProviderId(v.id.toString())
                .setTitle(v.title)
                .setDescription(v.description.orEmpty())
                .setLastPlaybackPositionMillis((v.lastPositionSec * 1000).toInt())
                .setDurationMillis((v.durationSec * 1000).toInt())
                .setIntent(playIntent)

        v.previewUrl?.let { builder.setPosterArtUri(Uri.parse(it)) }
        if (v.seasonNumber > 0) builder.setSeasonNumber(v.seasonNumber)
        if (v.episodeNumber > 0) builder.setEpisodeNumber(v.episodeNumber)

        val values = builder.build().toContentValues()

        if (v.id in existing) {
          cr.update(
              TvContractCompat.WatchNextPrograms.CONTENT_URI,
              values,
              "${TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID} = ?",
              arrayOf(v.id.toString()),
          )
        } else {
          cr.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, values)
        }
      }
      Log.d(TAG, "synced continue watching with Android TV Watch Next")
    }.onFailure {
      Log.w(TAG, "failed to sync TV channels: ${it.message}")
    }
  }
}
