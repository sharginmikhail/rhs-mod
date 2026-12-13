# API сервера RHS — что использует клиент

Состояние на 2026-12-13. Устройство оригинального приложения 1.3.0 разобрано отдельно — `../ANALYSIS.md`; здесь только то, чем пользуется наш клиент, и особенности, выясненные на практике.

## База и заголовки

- `SITE = https://redheadsound.studio/`, `BASE = $SITE/`.
- Каждый запрос: `Accept: application/json`, `X-Platform: android_tv`, при наличии токена `Authorization: Bearer <token>`.
- Без токена сервер отвечает `401 {"message":"Unauthenticated"}`.
- Таймауты OkHttp: connect 15 с, read 30 с. Одновременно не больше 6 запросов (`Semaphore(6)`).

## Вход

| Запрос | Что делает |
|---|---|
| `POST api/login` `{login, password, uuid, os:"android", device}` | отдаёт `{token, user, ...}`; `uuid` — постоянный id установки (`Session.deviceUuid`), `device` — модель ТВ |
| `GET go/login/<uuid>` | поллинг QR-входа: пока не подтвердили на телефоне — токена нет; 4xx читается как «ещё ждём» |
| `POST api/logout` | завершает сессию на сервере (ошибка игнорируется) |
| `GET api/user` | профиль, подписка (`subscription.plan`, `subscription_meta.remaining_days`), `auto_renew`, `has_card` |
| `POST api/subscription/auto-renew` `{auto_renew}` | переключатель автопродления |

QR-страница для телевизора: `https://redheadsound.studio/auth/qr/<device_uuid>?os=android&device=<модель>` — показывается как QR-код на экране входа, сканируется телефоном.

## Контент

| Запрос | Где используется |
|---|---|
| `GET api/video/main` | карусель «Подборка RHS» |
| `GET api/video/main/<key>` | строки главной: `news`, `expected_releases`, `releases_rhs`, `top_week`, `movie`, `series`, `anime`, `dramy`, `marvel` |
| `GET api/recommendation?page=1` | строка «Рекомендуем» и раздел «Рекомендации» |
| `GET api/videos?page&limit&genres` | каталог по жанру, страницы по 60 |
| `GET api/videos/types/<type>` | каталог «Фильмы»/«Сериалы» |
| `GET api/videos/<id>` | краткая карточка (`videoBrief`) |
| `GET api/videos/<id>?expand=seasons,episodes,actors` | полная карточка: сезоны, серии, актёры (у больших сериалов до ~20 с) |
| `GET api/recommendation` и списки | ответы бывают и массивом, и объектом с вложенным массивом — разбирается рекурсивно (`Video.collect`) |
| `GET api/genres` | дерево жанров, разбирается рекурсивно, `preview_urls` — картинки плиток |
| `GET api/search?q=` | поиск |
| `GET api/search/popular` | подсказки на экране поиска (форма ответа неизвестна, берутся любые строки) |
| `GET api/video/history` | «Продолжить просмотр» |
| `GET api/user/favorites` | избранное |
| `POST api/videos/<id>/favorite` / `DELETE` | добавить/убрать из избранного |

## Прогресс просмотра

`POST go/batch-views` `{user_id, video_id, watched_seconds, timestamp}` — как в оригинальном плеере, раз в 5 секунд. По этому же вызову сервер строит «Продолжить просмотр». В debug-сборке отключается broadcast'ом `DEBUG_QUIET`.

## Модель `Video`

Поля из JSON → `Video` (`Api.kt`): `id`, `type`, `title`, `description`, `preview_url`, `year`, `genres`, `rating_kp`, `rating_imdb`, `actors`, `is_favorite`, `series_id`, `season_number`, `episode_number`, `url`, `hls`, `license_url`, `content_id`, `last_position`, `duration`, `skip_intro_appear/disappear`, `credits_button_appear/disappear`, `is_for_subscribers`, `episodes`.

Вычисляемые свойства: `isPlayable` (`url` или `hls`), `isSeries`, `progress`, `isWatched` (просмотрено, если до конца меньше 120 с), `kindLabel`, `subtitle`, `seasons`, `episodeToResume()` (последняя начатая серия или следующая после законченной).

Типы, которые не являются тайтлами и отфильтровываются в каталоге: `episode`, `season`, `trailer`.

## Ошибки

- `ApiException(code, message)` — единственный тип ошибки API. `message` берётся из `message`/`error` JSON, иначе `HTTP <code>`.
- `401` → приложение разлогинивается (`onUnauthorized`), кэш `api-*` удаляется.
- `403` бывает **не от RHS**: DDoS-Guard отдаёт HTML-страницу вместо JSON, когда блокирует IP (VPN). Это не ошибка клиента — см. «Диагностика» в `../README.md`. Признак: в логе `RhsApi` тело ответа начинается с `<!DOCTYPE html>` и содержит `DDoS-Guard`.
- Ответ, который не является JSON, `parse()` возвращает строкой — поэтому тело 403 не ломает разбор, но и сообщения сервера в нём нет.

## Кэширование

- Диск: `cacheDir/api-<hex>.json`, ключ — `hashCode()` полного URL (с параметрами). Пишутся только списки и карточки (`api/video*`, `api/genres`, `api/recommendation`, `api/user/favorites`). Свежесть проверяется по `lastModified`; `warmCache` обновляет копии старше 3 часов, по две за раз.
- Память: `Video` по id — 2 минуты; избранное и жанры — до выхода из аккаунта.
- Кэш на диске — это то, что позволяет главному экрану рисоваться без сети; при полностью заблокированном API видны постеры и строки, но карточка не откроется (её ответ не кэшируется).

## Проверка API вручную

```bash
curl -sS -H 'Accept: application/json' -H 'X-Platform: android_tv' \
     https://redheadsound.studio/api/video/main | head -c 200
# ожидаемо без токена: {"message":"Unauthenticated"}
# 403 + HTML "DDoS-Guard" — заблокирован IP, а не сломан клиент
```
