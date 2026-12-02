-- Задание 8: планы выполнения. Запускать в базе concert_load (после 02_load_test_data.sql).
-- 1) выполнить этот файл ДО 01_indexes.sql и сохранить время «Execution Time» каждого запроса;
-- 2) выполнить 01_indexes.sql; 3) выполнить этот файл ещё раз и сравнить.
-- В pgAdmin: Query Tool → выделить один запрос → Explain Analyze (F7) или просто выполнить с EXPLAIN (ANALYZE, BUFFERS).

-- Q1. Брони и билеты одного клиента (карточка клиента)
EXPLAIN (ANALYZE, BUFFERS)
SELECT b.id_booking, b.status, sc.name, t.row_num, t.seat_num, sc.price
  FROM booking b JOIN ticket t ON t.id_booking = b.id_booking JOIN seat_category sc ON sc.id_category = t.id_category
 WHERE b.id_client = 5000;

-- Q2. Занятые места одного концерта (карта мест)
EXPLAIN (ANALYZE, BUFFERS)
SELECT t.id_category, t.row_num, t.seat_num, b.id_booking, b.status
  FROM ticket t JOIN seat_category sc ON sc.id_category = t.id_category JOIN booking b ON b.id_booking = t.id_booking
 WHERE sc.id_concert = 1500;

-- Q3. Отчёт о выручке по концертам (страница «Выручка»)
EXPLAIN (ANALYZE, BUFFERS)
SELECT c.id_concert, COALESCE(r.revenue, 0)
  FROM concert c
  LEFT JOIN (SELECT b.id_concert, SUM(sc.price) AS revenue
               FROM booking b JOIN ticket t ON t.id_booking = b.id_booking JOIN seat_category sc ON sc.id_category = t.id_category
              WHERE b.status = 'paid' GROUP BY b.id_concert) r ON r.id_concert = c.id_concert;

-- Q4. Список броней по статусу с клиентом (страница «Брони»)
EXPLAIN (ANALYZE, BUFFERS)
SELECT b.id_booking, cl.full_name, b.status
  FROM booking b JOIN client cl ON cl.id_client = b.id_client
 WHERE b.status = 'new' ORDER BY b.id_booking DESC LIMIT 200;

-- Q5. Концерты артиста с площадкой (афиша)
EXPLAIN (ANALYZE, BUFFERS)
SELECT c.id_concert, a.name, v.name, c.concert_date
  FROM concert c JOIN artist a ON a.id_artist = c.id_artist JOIN venue v ON v.id_venue = c.id_venue
 WHERE c.id_artist = 120 ORDER BY c.concert_date;
