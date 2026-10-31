package com.mshar.rhstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTest {
  private fun video(id: Long, title: String, type: String = "series", year: Int = 2020, genres: List<String> = emptyList(), kp: String? = null) =
      Video(
          id, title, type, null, null, year, genres, kp, null, emptyList(), false, 0, 0, 0, null, null, null,
          0, 0, 0, 0, 0, false, emptyList(),
      )

  @Test
  fun parsesSearchAnswer() {
    // A real gemini-3.5-flash-lite answer from the prototype run.
    val u =
        Smart.parse(
            """{"action": "search", "summary": "сериал про драконов", "search": {"query": "драконы", "exact": false,
            "titles": [{"ru": "Дом Дракона", "original": "House of the Dragon", "year": 2022},
                       {"ru": "Игра престолов", "original": "Game of Thrones", "year": 2011}],
            "kind": "series", "genres": [14, 8], "era": null, "minRating": null, "sort": "relevance"}}""")
            as Understanding.Find
    assertEquals("сериал про драконов", u.summary)
    assertEquals("драконы", u.query)
    assertFalse(u.exact)
    assertEquals(listOf("Дом Дракона", "Игра престолов"), u.titles.map { it.title })
    assertEquals(2022, u.titles[0].year)
    assertEquals("series", u.kind)
    assertEquals(listOf(14L, 8L), u.genres)
    assertNull(u.yearFrom)
    assertNull(u.minRating)
    assertEquals(Sort.RELEVANCE, u.sort)
  }

  @Test
  fun parsesFiltersAndAny() {
    val u =
        Smart.parse(
            """{"action": "search", "summary": "новые сериалы", "search": {"query": "сериалы", "exact": false, "titles": [],
            "kind": "any", "genres": [], "era": {"from": 2024, "to": 2026}, "minRating": 7.5, "sort": "rating"}}""")
            as Understanding.Find
    assertNull(u.kind)
    assertEquals(2024, u.yearFrom)
    assertEquals(2026, u.yearTo)
    assertEquals(7.5, u.minRating!!, 0.001)
    assertEquals(Sort.RATING, u.sort)
  }

  @Test
  fun parsesOpenPlayerAndUnknown() {
    assertEquals(
        Understanding.Open("открываю избранное", "favorites"),
        Smart.parse("""{"action": "open", "summary": "открываю избранное", "open": "favorites"}"""))
    assertEquals(
        VoiceCommand.SeekBy(-15),
        (Smart.parse("""{"action": "player", "summary": "назад", "player": {"command": "seek_by", "seconds": -15,
            "season": null, "episode": null, "value": null}}""") as Understanding.Control).command)
    assertEquals(
        VoiceCommand.Episode(1, 3),
        (Smart.parse("""{"action": "player", "summary": "", "player": {"command": "episode", "seconds": null,
            "season": 1, "episode": 3, "value": null}}""") as Understanding.Control).command)
    assertEquals(
        VoiceCommand.Quality(Int.MAX_VALUE),
        (Smart.parse("""{"action": "player", "summary": "", "player": {"command": "quality", "value": "max"}}""")
            as Understanding.Control).command)
    assertEquals(
        VoiceCommand.Subtitles(true, "en"),
        (Smart.parse("""{"action": "player", "summary": "", "player": {"command": "subtitles_on", "value": "английский"}}""")
            as Understanding.Control).command)
    // An episode command without the episode number is no command.
    assertNull(Smart.parse("""{"action": "player", "summary": "", "player": {"command": "episode", "season": 1, "episode": null}}"""))
    assertTrue(Smart.parse("""{"action": "unknown", "summary": "не про кино"}""") is Understanding.Unknown)
    assertNull(Smart.parse("не JSON"))
  }

  @Test
  fun matchesTitles() {
    val found =
        listOf(
            video(1, "Дом Дракона: Серия 1", type = "episode"),
            video(2, "Чужой: Ромул", type = "movie", year = 2024),
            video(3, "Дом дракона", year = 2022),
            video(4, "Дом", year = 2010),
        )
    assertEquals(3L, Smart.match(Candidate("Дом Дракона", "House of the Dragon", 2022), found)?.id)
    // One name starting the other.
    assertEquals(2L, Smart.match(Candidate("Чужой", "Alien", 1979), found)?.id)
    // A name in the middle is someone else's title.
    assertNull(Smart.match(Candidate("Большой куш", "Snatch", 2000), listOf(video(5, "One Piece. Большой куш", year = 1999))))
    // Too short to match by containment, and RHS has no such title.
    assertNull(Smart.match(Candidate("Ведьмак", "The Witcher", 2019), found))
    // The same name twice: the closest year wins.
    val remakes = listOf(video(10, "Нечто", year = 2011), video(11, "Нечто", year = 1982))
    assertEquals(11L, Smart.match(Candidate("Нечто", "The Thing", 1982), remakes)?.id)
    // The original title also counts.
    assertEquals(20L, Smart.match(Candidate("Мобленд", "MobLand", 2025), listOf(video(20, "MobLand", year = 2025)))?.id)
  }

  @Test
  fun findsMisheardAndTransliteratedTitles() {
    // The case from the TV: «найди фильм тэнзинг», RHS has «Тенцинг».
    assertTrue(Smart.similar("Тензинг", "Тенцинг"))
    assertTrue(Smart.similar("тэнзинг", "Тенцинг"))
    assertTrue(Smart.similar("Гангстерленд", "Гангстер ленд"))
    assertTrue(Smart.similar("Оппенгеймер", "Опенгеймер"))
    assertFalse(Smart.similar("Дюна", "Луна"))
    assertFalse(Smart.similar("Чужой", "Чужие"))
    assertEquals(17930L, Smart.match(Candidate("Тензинг", "Tenzing", 2025), listOf(video(17930, "Тенцинг", "movie", 2026)))?.id)
    // Found by the original name, spelled otherwise in Russian.
    val byOriginal = listOf(video(1, "Горы Тенцинга", "movie", 2026))
    assertEquals(1L, Smart.matchByOriginal(Candidate("Тензинг", "Tenzing", 2025), byOriginal, lenient = false)?.id)
    assertNull(Smart.matchByOriginal(Candidate("Тензинг", "Tenzing", 2010), byOriginal, lenient = false))
    assertEquals(1L, Smart.matchByOriginal(Candidate("Тензинг", "Tenzing", 2010), byOriginal, lenient = true)?.id)
    assertEquals("тен", Smart.stemOf("Тэнзинг"))
  }

  @Test
  fun poolFiltersAndRanks() {
    val find =
        Understanding.Find(
            "страшное про космос", "космос", false, emptyList(), kind = "movie", genres = listOf(6, 7),
            yearFrom = 2000, yearTo = null, minRating = 6.0, sort = Sort.RATING,
        )
    val items =
        listOf(
            video(1, "Только ужасы", "movie", 2015, listOf("Ужасы"), kp = "7,0"),
            video(2, "Ужасы и фантастика", "movie", 2012, listOf("Ужасы", "Фантастика"), kp = "6,5"),
            video(3, "Сериал", "series", 2015, listOf("Ужасы", "Фантастика"), kp = "8,0"),
            video(4, "Старый", "movie", 1979, listOf("Ужасы", "Фантастика"), kp = "8,1"),
            video(5, "Слабый", "movie", 2018, listOf("Ужасы", "Фантастика"), kp = "5,0"),
            video(6, "Лучший из одножанровых", "movie", 2019, listOf("Фантастика"), kp = "7,9"),
        )
    val names = mapOf(6L to "Ужасы", 7L to "Фантастика")
    // Both genres first; then by rating; the series, the 1979 film and the weak one are out.
    assertEquals(listOf(2L, 6L, 1L), Smart.pool(find, items, names).map { it.id })
  }

  @Test
  fun picksAndRestTitle() {
    assertEquals(listOf(94L, 130L), Smart.parsePick("""{"ids": [94, 130, 94]}"""))
    assertEquals(emptyList<Long>(), Smart.parsePick("""{"ids": []}"""))
    assertNull(Smart.parsePick("""{"action": "search"}"""))
    val find = Understanding.Find("", "", false, emptyList(), "movie", listOf(2, 32), null, null, null, Sort.RELEVANCE)
    assertEquals("Ещё из каталога: комедии, семейные фильмы", Smart.restTitle(find, mapOf(2L to "Комедии", 32L to "Семейные фильмы")))
    assertEquals("Ещё из каталога: фильмы", Smart.restTitle(find.copy(genres = emptyList()), emptyMap()))
    val body = Smart.pickRequest("смешное про собак", "комедии про собак", listOf(video(7, "Щенячий патруль", genres = listOf("Мультсериалы"))))
    val text = body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")
    assertTrue("7 | Щенячий патруль | 2020 | Сериал | Мультсериалы" in text)
  }

  @Test
  fun requestCarriesGenresAndSchema() {
    val body = Smart.request("комедию на вечер", Assistant.BROWSE, listOf(Genre(2, "Комедии")), 2026, player = false)
    val instructions = body.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text")
    assertTrue("2: Комедии" in instructions)
    assertTrue("current year is 2026" in instructions)
    assertFalse("{GENRES}" in instructions)
    val config = body.getJSONObject("generationConfig")
    assertEquals("application/json", config.getString("responseMimeType"))
    assertTrue(config.getJSONObject("responseSchema").getJSONObject("properties").has("search"))
    // Away from the player there is no player command to choose.
    assertFalse(config.getJSONObject("responseSchema").getJSONObject("properties").has("player"))
    val inPlayer = Smart.request("хватит", "Экран: плеер.", emptyList(), 2026, player = true)
    assertTrue(inPlayer.getJSONObject("generationConfig").getJSONObject("responseSchema").getJSONObject("properties").has("player"))
    val text = body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")
    assertTrue("«комедию на вечер»" in text)
  }
}
