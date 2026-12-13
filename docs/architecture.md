# Архитектура RHS MY

Состояние на 2026-12-13, версия приложения 1.0.0 (versionCode 10000). Цифры проверены по коду: 20 файлов Kotlin, 6 083 строки.

## Общая картина

Один Gradle-модуль `:app`, пакет `com.mshar.rhstv`. Kotlin 2.2.21, AGP 8.11.1, Gradle 8.14.1, Compose BOM 2026.05.01 (Material3, не `tv-material`), Media3 1.10.1, OkHttp 4.12.0, Coil 3.3.0. Debug и release подписываются **одним ключом** (`keystore.properties` + `rhsmy.jks` рядом с `settings.gradle.kts`), поэтому отладочная сборка ставится поверх релизной и сохраняет логин.

Чего в проекте осознанно нет: ViewModel, Hilt/Koin, Retrofit/Moshi, Kotlinx Serialization, Navigation-Compose. Состояние — обычные классы с Compose-состоянием, сеть — OkHttp + `org.json`, навигация — свой стек экранов.

## Слои и файлы

| Слой | Файлы | Роль |
|---|---|---|
| Вход и навигация | `MainActivity.kt` (358) | `Screen` — стек экранов, `App()` — вся навигация, перехват OK/SEARCH/BACK, debug-каналы |
| Экраны | `HomeScreen.kt` (383), `CatalogScreen.kt` (332), `DetailScreen.kt` (249), `PlayerScreen.kt` (945), `SearchScreen.kt` (315), `ProfileScreen.kt` (264), `LoginScreen.kt` (175) | по файлу на экран, плюс модель экрана рядом |
| Общий UI | `Ui.kt` (630), `Theme.kt` (74) | `RailScaffold`, `PosterCard`, `WideCard`, `PillButton`, `CenterMessage`, `QrCode`, палитра `Rhs` |
| Сеть | `Api.kt` (586), `Retry.kt` (30) | `RhsApi`, `ApiException`, `Video`, дисковый и памяти-кэш |
| Логика поиска и голоса | `Smart.kt` (400), `SearchIndex.kt` (85), `VoiceCommands.kt` (331), `Voice.kt` (332), `Assistant.kt` (184), `Recorder.kt` (106) | правила голосовых команд, индекс поиска, Gemini для свободных фраз |
| Системные интеграции | `TvChannels.kt` (81), `Updater.kt` (169), `Session.kt` (54) | Watch Next, автообновление, SharedPreferences |

## Навигация

```kotlin
sealed interface Screen {
  data object Login
  data class Section(val item: NavItem, val genreId: Long? = null)
  data class Detail(val id: Long)
  data class Player(val id: Long, val episodeId: Long? = null, val fromStart: Boolean = false)
}
```

Стек — `mutableStateListOf<Screen>` в `App()`. `back()` снимает верхний экран, а на последнем вызывает `onQuit()` (закрытие приложения). `key(current)` пересоздаёт композицию при смене экрана, поэтому каждый экран строит своё состояние в `LaunchedEffect`.

Модели живут в `App()` через `remember` и **переживают переходы**: `HomeModel`, `SearchModel`, `CatalogModel` (по одной на раздел в `catalogs`). Поэтому возврат из карточки на главную не перезагружает ленты.

Разделы бокового меню (`NavItem`, порядок как в оригинале): Поиск, Главная, Каталог, Фильмы, Сериалы, Рекомендации, Избранное, Профиль.

## Потоки данных

**Запуск.** `MainActivity.onCreate` → `Session` → `RhsApi` → `Assistant` (нужен список жанров) → `VoiceInput` → `App()`. Нет токена — `Login`, есть — `Home`.

**Главная.** Сначала каждая строка берётся с диска (`cached = true`) и экран рисуется сразу, затем 13 запросов уходят на сервер параллельно (`Semaphore(6)`) и строки подменяются по мере ответа. Строки (`HOME_ROWS`): Продолжить просмотр, Подборка RHS (`api/video/main`), Новинки, Скоро, Релизы RHS, Топ этой недели, Рекомендуем, Фильмы, Сериалы, Аниме, Дорамы, Marvel. Жанровые плитки идут после строки «Топ этой недели».

**Карточка.** `videoBrief(id)` (без `expand`, отвечает мгновенно) рисует карточку → `video(id)` с `expand=seasons,episodes,actors` догружает сезоны, серии и актёров. Для больших сериалов полный ответ идёт до ~20 с, поэтому он кэшируется в памяти на 2 минуты: переход карточка → плеер не запрашивает его заново.

**Плеер.** `video`/`videoBrief` → `mediaItem()` → ExoPlayer. Автопереход к следующей серии, пропуск заставки и титров — по полям `Video`. Прогресс уходит на сервер каждые 5 секунд.

**Автообновление.** Через 4 секунды после старта `AppUpdater.checkForUpdate()`; диалог показывается на ТВ (`ConfirmDialog`), установка — через `FileProvider`. Через 6 секунд после входа `api.warmCache()` прогревает дисковый кэш остальных вкладок.

## Сеть и кэш

- База: `https://redheadsound.studio/`. Заголовки: `Accept: application/json`, `X-Platform: android_tv`, `Authorization: Bearer <token>`.
- Одновременно не больше **6** запросов (`Semaphore(6)`): на старте сервер отказывал (`HTTP/2 REFUSED_STREAM`) на 6 из 13. Отказ повторяется через 300 мс и 1 с (`retryRefused`), другие ошибки — сразу наружу.
- Дисковый кэш: `cacheDir/api-<hex от hashCode(url)>.json`, пишется после успешного GET для `api/video*`, `api/genres`, `api/recommendation`, `api/user/favorites`. `warmCache(maxAgeMs = 3 ч)` обновляет устаревшие копии. При выходе из аккаунта файлы `api-*` удаляются.
- Кэш в памяти: `Video` по id — 2 минуты (`CACHE_MS`), список избранного (`favoriteIds`), жанры (`genreCache`), несохранённые переключения сердечка (`favoriteChanges`).
- Ошибки: `ApiException(code, message)`. `401` на любом экране → `onUnauthorized` → выход из аккаунта и очистка кэша. Текст для пользователя собирает `errorText()`.

## Плеер

- ExoPlayer со `setForceHighestSupportedBitrate(true)`, перемотка ±10 с, пауза при уходе в фон (`LifecycleEventObserver`).
- `mediaItem()`: MIME по расширению (`.mpd` → DASH, `.m3u8` → HLS), DRM выбирается по `license_url` — есть подстрока `clearkey` → ClearKey, иначе Widevine. Заголовки лицензии: `Content-ID` (из `content_id`) и `Authorization: Bearer`.
- Дорожки: выбранная озвучка запоминается в `Session.preferredAudio`, английские/русские названия переводятся (`languageName`, `audioAlias`).
- Ошибка воспроизведения печатается цепочкой причин до HTTP-кода и хоста (`describe`), а не одной строкой `Source error`.

## Системные интеграции

- **Watch Next** (`TvChannels`): до 10 элементов, `rhs://play/<id>` открывает `MainActivity` (поэтому `launchMode="singleTask"` и `onNewIntent` — иначе задача «замерзает» на старом экране).
- **Автообновление** (`Updater`): `version.json` из ветки `master` → API последнего релиза GitHub. Сравнение по `versionCode`.
- **Голос**: `VoiceInput` (системный `RecognitionListener`, удержание OK), `VoiceParser` (правила: «пауза», «громче», «включи серию 3»), `Assistant` (Gemini для свободных фраз, ключ `gemini_api_key` из `local.properties` → `BuildConfig.GEMINI_KEY`; пусто — выключено), `SearchIndex` (поиск по словам и основам).
- **Отладка по adb** (только debug): `DEBUG_VOICE` (`--es text "пауза"`), `DEBUG_REC` (`--ei ms 5000`, пишет `cache/rec.wav`), `DEBUG_HOLD`, `DEBUG_QUIET` (не отправлять прогресс на сервер), `DEBUG_PLAY` (`--el id <videoId>` открывает плеер).

## Куда что добавлять

| Задача | Куда |
|---|---|
| Новая строка на главной | `HomeScreen.kt` → `HOME_ROWS` (ключ = раздел `api/video/main/<key>`) |
| Новый экран | `MainActivity.kt` → `Screen` + ветка `when`, затем файл `XxxScreen.kt` |
| Новый запрос к серверу | `Api.kt` → `RhsApi`, данные — `Video`/`*Page` рядом |
| Новая настройка | `Session.kt` (SharedPreferences `rhs`) |
| Новая голосовая команда | `VoiceCommands.kt` → `VoiceParser`, произношение — `Smart.kt` |
| Новый компонент UI | `Ui.kt`, цвета — `Theme.kt` (`Rhs.*`) |
| Правка плеера | `PlayerScreen.kt` (`mediaItem`, `Controls`, `TrackPanel`) |

Правила стиля и логирования — `conventions.md`; сборка и отладка — `build-and-debug.md`; выпуск — `release.md`.
