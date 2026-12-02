-- Задание 8: индексы по столбцам внешних ключей и фильтрации. Выполнять ПОСЛЕ замеров EXPLAIN «до».
-- PostgreSQL сам создаёт индексы только для PRIMARY KEY и UNIQUE; для FOREIGN KEY индексы нужно создавать вручную.
CREATE INDEX IF NOT EXISTS idx_booking_client      ON booking (id_client);
CREATE INDEX IF NOT EXISTS idx_booking_concert     ON booking (id_concert);
CREATE INDEX IF NOT EXISTS idx_booking_status      ON booking (status);
CREATE INDEX IF NOT EXISTS idx_ticket_booking      ON ticket (id_booking);
CREATE INDEX IF NOT EXISTS idx_seatcat_concert     ON seat_category (id_concert);
CREATE INDEX IF NOT EXISTS idx_concert_artist      ON concert (id_artist);
CREATE INDEX IF NOT EXISTS idx_concert_venue       ON concert (id_venue);
CREATE INDEX IF NOT EXISTS idx_concert_date        ON concert (concert_date);

-- Необязательно (нужны права суперпользователя): поиск по подстроке «%иван%» ускоряется триграммным индексом
-- CREATE EXTENSION IF NOT EXISTS pg_trgm;
-- CREATE INDEX IF NOT EXISTS idx_client_name_trgm ON client USING gin (lower(full_name) gin_trgm_ops);

ANALYZE;
