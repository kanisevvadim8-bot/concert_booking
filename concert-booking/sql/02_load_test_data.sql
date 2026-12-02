-- Задание 8: большой объём данных для замеров. Выполнять под postgres В КОПИИ БАЗЫ, не в рабочей:
--   CREATE DATABASE concert_load TEMPLATE concert_booking;   затем подключиться к concert_load
-- Результат: ~2 000 концертов, ~6 000 категорий, 20 000 клиентов, 100 000 броней и билетов, платежи по оплаченным броням.
-- Выполнять ДО 06_fixes.sql (триггер проверки платежа не пропустит оплату уже оплаченной брони).
BEGIN;

INSERT INTO artist (id_artist, name, genre)
SELECT 100 + g, 'Артист ' || g, (ARRAY['хип-хоп','рэп','электроника','рок','поп'])[1 + g % 5] FROM generate_series(1, 50) g;

INSERT INTO venue (id_venue, name, city, capacity)
SELECT 100 + g, 'Площадка ' || g, (ARRAY['Москва','Саратов','Санкт-Петербург','Казань','Самара'])[1 + g % 5], 500 + (g * 997) % 30000
FROM generate_series(1, 30) g;

INSERT INTO concert (id_concert, id_artist, id_venue, concert_date)
SELECT 100 + g, 101 + g % 50, 101 + g % 30, TIMESTAMP '2027-02-01 19:00' + (g || ' hours')::interval * 7
FROM generate_series(1, 2000) g;

INSERT INTO seat_category (id_category, id_concert, name, price, seats_total)
SELECT 100 + (c.id_concert - 100) * 3 + k, c.id_concert,
       (ARRAY['Партер','VIP','Балкон'])[k + 1], (ARRAY[3500, 9000, 2500])[k + 1], (ARRAY[500, 50, 300])[k + 1]
FROM concert c, generate_series(0, 2) k WHERE c.id_concert > 100;

INSERT INTO client (id_client, full_name, email, phone)
SELECT 100 + g, 'Клиент ' || g, 'user' || g || '@test.local', '+7900' || lpad(g::text, 7, '0') FROM generate_series(1, 20000) g;

INSERT INTO booking (id_booking, id_client, id_concert, booking_date, status)
SELECT 100 + g, 101 + (g * 7919) % 20000, 101 + (g * 104729) % 2000,
       TIMESTAMP '2026-11-01' + (g % 40000 || ' seconds')::interval,
       (ARRAY['new','paid','paid','cancelled'])[1 + g % 4]
FROM generate_series(1, 100000) g;

-- по одному билету на бронь; место вычисляется порядковым номером внутри концерта, поэтому UNIQUE не нарушается
INSERT INTO ticket (id_booking, id_category, row_num, seat_num)
SELECT b.id_booking,
       100 + (b.id_concert - 100) * 3 + ((b.n - 1) % 3),
       ((b.n - 1) / 3) / 20 + 1,
       ((b.n - 1) / 3) % 20 + 1
FROM (SELECT id_booking, id_concert, row_number() OVER (PARTITION BY id_concert ORDER BY id_booking) AS n
        FROM booking WHERE id_booking > 100) b;

INSERT INTO payment (id_booking, amount, payment_date)
SELECT b.id_booking, SUM(sc.price), b.booking_date + interval '5 minutes'
FROM booking b JOIN ticket t ON t.id_booking = b.id_booking JOIN seat_category sc ON sc.id_category = t.id_category
WHERE b.status = 'paid' AND b.id_booking > 100 GROUP BY b.id_booking, b.booking_date;

-- явно вставленные id: сдвигаем последовательности, чтобы новые записи не конфликтовали
SELECT setval('artist_id_artist_seq', (SELECT MAX(id_artist) FROM artist));
SELECT setval('venue_id_venue_seq', (SELECT MAX(id_venue) FROM venue));
SELECT setval('concert_id_concert_seq', (SELECT MAX(id_concert) FROM concert));
SELECT setval('seat_category_id_category_seq', (SELECT MAX(id_category) FROM seat_category));
SELECT setval('client_id_client_seq', (SELECT MAX(id_client) FROM client));
SELECT setval('booking_id_booking_seq', (SELECT MAX(id_booking) FROM booking));

COMMIT;
ANALYZE;
SELECT 'booking' AS tbl, COUNT(*) FROM booking UNION ALL SELECT 'ticket', COUNT(*) FROM ticket
UNION ALL SELECT 'payment', COUNT(*) FROM payment UNION ALL SELECT 'client', COUNT(*) FROM client;
