# RHS 1.3.0 (studio.readheadsound.rhs) — разбор

## Что внутри
- Flutter 3.x / Dart 3.12.2, release AOT (`lib/*/libapp.so`). Код не обфусцирован.
- Dart-часть восстановлена blutter'ом: `dart_asm/asm/rhs/**` (591 файл, ассемблер ARM64 с именами классов/методов и строками).
- Java-часть (jadx): `java_src/`. Своё там только нативный плеер `H1/*` (Media3 ExoPlayer, каналы `rhsplayer/*`), остальное — AppMetrica, Google IMA, Varioqub.
- Ресурсы (логотип, иконки, шрифты Manrope/Unbounded/Jost, звуки): `extracted/assets/flutter_assets/assets/`.
- Обратно в исходники Dart это НЕ собирается: AOT-код можно только читать.

## Сервер
- База: `https://redheadsound.studio/` (в приложении приходит из Varioqub: `API_BASE_URL`, для установки из RuStore — `API_RUS_URL`).
- Заголовки: `Accept: application/json`, `X-Platform: android` | `android_tv`, `Authorization: Bearer <token>`.
- Без токена всё отвечает 401 `{"message":"Unauthenticated"}`.

### Вход
- `POST api/login` {login, password, uuid, os: "android", device} → {token, user, role, subscription_meta}
- QR для ТВ: `https://redheadsound.studio/auth/qr/<device_uuid>`, опрос `go/login/<uuid>`
- `POST api/register` {name, nickname, email, password}; `POST api/logout`

### Контент
- `GET api/video/main` — карусель; `GET api/video/main/<section>`; `GET api/video/mainGenres/`
- `GET api/videos?page&limit&genres`; `GET api/videos/types/<type>`
- `GET api/videos/<id>?expand=a,b,c`; `GET api/videos/<id>/recommended`; `GET api/recommendation`
- `GET api/video/history` — продолжить просмотр
- `GET api/search?q=`; `GET api/search/popular`
- `GET api/genres`; `GET api/actors/<id>?expand=`
- `GET api/reviews/<videoId>?limit&offset&grade`; `POST api/reviews` {video_id, rating, comment}

### Пользователь
- `GET api/user`; `POST api/user/update` {first_name, last_name, gender, city_id}
- `GET api/user/favorites`; `POST|DELETE api/videos/<id>/favorite`
- `GET api/user/history`; `POST api/subscription/auto-renew` {auto_renew}
- Прогресс: `POST go/batch-views` {user_id, video_id, watched_seconds, timestamp}

### Модель Video (поля JSON)
id, type, title, description, preview_url, slug, genres, year, rating, rating_kp, rating_imdb, is_favorite,
url, hls, license_url, server, certificate, duration, last_position,
skip_intro_appear/disappear, credits_button_appear/disappear,
series_id, season_id, season_number, episode_number, episode_id, seasons, episodes,
is_for_subscribers, badges, info_params, genre, actors, reviews, reviews_total, vast_url, vmap_url

### Воспроизведение
- DRM: Widevine (`license_url`, заголовок `Content-ID`, свои заголовки) или ClearKey.
- Плеер умеет: дорожки озвучки, субтитры, качество, пропуск заставки/титров, повтор при обрыве.

## Экраны оригинала
Главная (карусель coverflow, «продолжить», подборки, облако тегов), каталог (фильмы/сериалы, жанры),
карточка (сезоны/эпизоды, рейтинги, актёры, отзывы), плеер, поиск, актёр, избранное, история,
профиль/подписка/оплата/промокоды, поддержка. Отдельные вёрстки: ТВ (боковое меню), телефон, планшет.
