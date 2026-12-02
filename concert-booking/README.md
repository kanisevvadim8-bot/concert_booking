# Касса — сайт бронирования билетов на концерты

Учебная практика УП 01.02 (ПМ.01), тема «Система бронирования билетов на концерты».
Веб-приложение на **Java 17** (встроенный HTTP-сервер JDK + JDBC) и **PostgreSQL**. Внешняя зависимость одна: JDBC-драйвер PostgreSQL. Интерфейс — HTML/CSS/JavaScript без библиотек и фреймворков.

![Афиша](docs/screenshots/afisha.png)

## Возможности

| Раздел | Что делает |
|---|---|
| Афиша | Концерты, площадки, цены, число свободных мест |
| Концерт | Схема зала по категориям, выбор до 6 мест, оформление брони для клиента |
| Брони | Фильтр по статусу и поиск по клиенту, оплата и отмена |
| Клиенты | Поиск, регистрация (уникальный e-mail), билеты клиента |
| Выручка | Выручка и продажи по концертам (концерты без продаж остаются в отчёте), статусы броней |
| Диагностика | Состояние подключения, журнал повторных попыток, «лаборатория ошибок», автотесты TC-01…20 и RC-01…10 |

Как устроена работа с БД: бронь создаётся одной транзакцией через процедуру `book_ticket`; оплата вставляет платёж, а статус `paid` выставляет триггер БД; временные ошибки (потеря связи, deadlock) повторяются до 3 раз с паузами 1 и 2 с; все SQL-запросы параметризованы и лежат в `src/main/resources/queries.sql`.

## Требования

- JDK 17 или новее, Maven 3.8+ (или IntelliJ IDEA, она сама скачает зависимость)
- PostgreSQL 17 или новее (дамп сделан в 18.6; `pg_restore` версий 16 и старше не читает такой архив), утилиты `psql` и `pg_restore`

## Установка и запуск

**1. Роли** (под суперпользователем; роли должны существовать до восстановления дампа):

```bash
psql -U postgres -f sql/00_roles.sql
psql -U postgres -c "ALTER ROLE concert_app PASSWORD 'ваш_пароль'"
```

**2. База данных** (дамп в формате `pg_dump -Fc`, создаёт базу `concert_booking`):

```bash
pg_restore -U postgres -d postgres --create db/concert_booking.dump
```

**3. Запуск сайта.**

Linux / macOS: `./run.sh`  ·  Windows: `run.cmd`  
Либо вручную:

```bash
export CONCERT_DB_USER=concert_app
export CONCERT_DB_PASSWORD=ваш_пароль
mvn compile exec:java
```

В PowerShell: `$env:CONCERT_DB_USER="concert_app"; $env:CONCERT_DB_PASSWORD="ваш_пароль"; mvn compile exec:java`.  
В IntelliJ IDEA: откройте `pom.xml` как проект, в запускной конфигурации «Main (сайт)» (папка `.run/`) замените `ЗАМЕНИТЕ_ПАРОЛЬ` на пароль роли `concert_app` и нажмите Run. Файл `.run/Main.run.xml` с вашим паролем в Git не попадает (он в `.gitignore`).

Откройте http://localhost:8080/ .

| Переменная | По умолчанию | Назначение |
|---|---|---|
| `CONCERT_DB_USER` | — (обязательна) | роль PostgreSQL |
| `CONCERT_DB_PASSWORD` | — (обязательна) | пароль роли |
| `CONCERT_DB_URL` | `jdbc:postgresql://localhost:5432/concert_booking` | адрес БД |
| `CONCERT_PORT` | `8080` | порт сайта |
| `CONCERT_HOST` | `127.0.0.1` | адрес привязки (по умолчанию только локальный доступ) |
| `CONCERT_ALLOW_FILE_ORIGIN` | не задана | `1` — разрешить странице `site/kassa.html`, открытой как файл, обращаться к API |

## Одиночный HTML-файл

`site/kassa.html` — тот же интерфейс одним файлом (стили, скрипт и шрифты внутри, 276 КБ). Он работает от запущенного приложения: запустите `Main` с переменной `CONCERT_ALLOW_FILE_ORIGIN=1` и откройте файл двойным щелчком (адрес API по умолчанию `http://localhost:8080`). Обычный способ — открывать http://localhost:8080/ без этой переменной. Пересборка файла после правок интерфейса: `python tools/build_standalone.py`.

## Проверка работоспособности

1. Откройте «Диагностика»: в блоке «Связь с PostgreSQL» должны быть версия СУБД, база `concert_booking` и ваша роль.
2. Нажмите «Функциональные (TC-01…TC-20)» и «Устойчивость к сбоям (RC-01…RC-10)». Тесты не меняют данные (кроме RC-04, он доступен только привилегированной роли и сам удаляет созданную бронь). Ожидается исходное состояние БД из дампа.
3. Без БД работает самопроверка: запустите класс `ru.etu.concerts.db.SelfTest` (40 проверок).
4. Имитация падения PostgreSQL без остановки службы: запустите `ru.etu.concerts.OutageDemo` вместо `Main`.

## Дополнительные SQL-скрипты (`sql/`)

| Файл | Назначение |
|---|---|
| `00_roles.sql` | роли `role_viewer`, `role_manager`, `role_admin` и учётная запись приложения `concert_app` |
| `01_indexes.sql` | индексы по внешним ключам |
| `02_load_test_data.sql` | ~100 000 броней для замеров (выполнять в копии БД) |
| `03_explain.sql` | пять запросов для `EXPLAIN (ANALYZE, BUFFERS)` до и после индексов |
| `05_security_checks.sql` | проверка ролей и прав |
| `06_fixes.sql` | исправление дефектов D-01 (`book_ticket`) и D-02 (платёж) в самой БД |

## Структура проекта

```
src/main/java/ru/etu/concerts/
  Main.java                      сборка слоёв и запуск
  db/ConcertDao.java             операции с БД, транзакции, бизнес-правила
  db/RetryExecutor.java          повторы временных ошибок
  db/SqlErrorClassifier.java     SQLState → вид ошибки
  db/BoundedConnectionProvider   ограничение числа соединений
  db/ErrorLab.java, TestSuite    лаборатория ошибок и автотесты
  web/WebServer.java, Json.java  REST API и статические файлы
src/main/resources/queries.sql   все SQL-запросы
src/main/resources/web/          интерфейс (index.html, app.css, app.js, fonts/)
site/kassa.html                  интерфейс одним файлом
tools/build_standalone.py        сборка site/kassa.html
.run/                            запускные конфигурации IntelliJ IDEA
db/concert_booking.dump          дамп базы данных (pg_dump -Fc)
src/test/java/.../SelfTest.java  самопроверка без БД
security-demo/                   учебный пример SQL-инъекции (не часть приложения)
```

## REST API

`GET /api/concerts` · `GET /api/concerts/{id}` · `GET|POST /api/clients` · `GET /api/clients/{id}/tickets` · `GET|POST /api/bookings` · `POST /api/bookings/{id}/pay` · `POST /api/bookings/{id}/cancel` · `GET /api/report/revenue` · `GET /api/health` · `/api/diagnostics/*`  
Ошибки возвращаются как `{"error": {"kind", "sqlState", "message", "transient", "attempts"}}` с кодом 400/403/404/409/503/504. POST-запросы требуют заголовок `X-Requested-With: concert-site` (защита от CSRF).

## Публикация на GitHub

Пошаговый гайд: [docs/GITHUB.md](docs/GITHUB.md).

## Известные ограничения

- D-03: отменённая бронь не освобождает место: билет остаётся в таблице, а у `role_manager` нет права `DELETE` (так задано в исходной БД).
- Число мест в ряду (20) задано в приложении (`ConcertDao.SEATS_PER_ROW`), в БД оно не хранится.
- Авторизации пользователей сайта нет: сайт рассчитан на рабочее место кассира и слушает только `127.0.0.1`.
