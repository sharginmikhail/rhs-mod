package com.mshar.rhstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIndexTest {
  private fun video(id: Long, title: String, description: String = "", genres: List<String> = emptyList(), actors: List<String> = emptyList()) =
      Video(
          id = id, title = title, type = "series", description = description, previewUrl = null, year = 2025,
          genres = genres, ratingKp = null, ratingImdb = null, actors = actors, isFavorite = false, seriesId = 0,
          seasonNumber = 0, episodeNumber = 0, url = null, licenseUrl = null, hls = null, lastPositionSec = 0,
          durationSec = 0, skipIntroFrom = 0, skipIntroTo = 0, creditsFrom = 0, forSubscribers = false,
          episodes = emptyList(),
      )

  private val catalog =
      SearchIndex(
          listOf(
              video(1, "Дом дракона", "Борьба за трон в мире, где правят драконы.", listOf("Фэнтези", "Драма")),
              video(2, "Тихая гавань", "Детектив в маленьком портовом городе.", listOf("Детектив")),
              video(3, "Ночь в музее", "Смешная история про оживших динозавров.", listOf("Комедия", "Семейный")),
              video(4, "Последний рейс", "Корабль теряет связь с Землёй где-то в открытом космосе.", listOf("Фантастика"), listOf("Иван Петров")),
          ))

  private fun ids(query: String) = catalog.search(query).map { it.id }

  @Test
  fun stems() {
    assertEquals("дракон", SearchIndex.stem("драконов"))
    assertEquals("дракон", SearchIndex.stem("драконы"))
    assertEquals("дракон", SearchIndex.stem("дракона"))
    assertEquals("комед", SearchIndex.stem("комедии"))
    assertEquals("комед", SearchIndex.stem("комедия"))
    assertEquals("ужас", SearchIndex.stem("ужасы"))
    assertEquals("космос", SearchIndex.stem("космос"))
    assertEquals("1080", SearchIndex.stem("1080"))
  }

  @Test
  fun findsByMeaningfulWords() {
    assertEquals(listOf(1L), ids("сериал про драконов"))
    assertEquals(listOf(3L), ids("покажи комедии"))
    assertEquals(listOf(2L), ids("детективы"))
    assertEquals(listOf(4L), ids("что-нибудь про космос"))
    assertEquals(listOf(4L), ids("с Петровым"))
    assertEquals(listOf(2L), ids("тихая гавань"))
  }

  @Test
  fun titleBeatsDescription() {
    val index =
        SearchIndex(listOf(video(1, "Город", "про драконов"), video(2, "Драконье небо")))
    assertEquals(listOf(2L, 1L), index.search("драконы").map { it.id })
  }

  @Test
  fun nothingForNoise() {
    assertTrue(ids("про").isEmpty())
    assertTrue(ids("абракадабра").isEmpty())
  }
}
