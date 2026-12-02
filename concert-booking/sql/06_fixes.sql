-- Исправление дефектов БД, найденных при тестировании. Выполнять под postgres в рабочей базе concert_booking
-- ПОСЛЕ замеров EXPLAIN и загрузки тестовых данных. Приложение работает и до, и после этого скрипта
-- (проверки D-01 и D-02 в нём продублированы на стороне Java).

-- D-01. book_ticket принимал категорию мест чужого концерта.
-- CREATE OR REPLACE сохраняет владельца и права (EXECUTE только у role_manager).
-- SET search_path закрывает риск подмены объектов в процедуре SECURITY DEFINER.
CREATE OR REPLACE PROCEDURE public.book_ticket(IN p_client integer, IN p_concert integer, IN p_category integer, IN p_row integer, IN p_seat integer)
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = public, pg_temp
    AS $$
DECLARE
    v_booking INT;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM seat_category WHERE id_category = p_category AND id_concert = p_concert) THEN
        RAISE EXCEPTION 'Категория % не относится к концерту %', p_category, p_concert USING ERRCODE = '23514';
    END IF;
    INSERT INTO booking (id_client, id_concert, status) VALUES (p_client, p_concert, 'new') RETURNING id_booking INTO v_booking;
    INSERT INTO ticket (id_booking, id_category, row_num, seat_num) VALUES (v_booking, p_category, p_row, p_seat);
    RAISE NOTICE 'Бронь % создана', v_booking;
END;
$$;

-- D-02. Любой платёж переводил бронь в paid. Теперь платёж принимается только для брони new и только на точную сумму.
CREATE OR REPLACE FUNCTION public.trg_payment_validate() RETURNS trigger
    LANGUAGE plpgsql AS $$
DECLARE
    v_status text;
    v_sum numeric;
BEGIN
    SELECT status INTO v_status FROM booking WHERE id_booking = NEW.id_booking FOR UPDATE;
    IF v_status IS DISTINCT FROM 'new' THEN
        RAISE EXCEPTION 'Оплатить можно только бронь в статусе new (сейчас: %)', v_status USING ERRCODE = '23514';
    END IF;
    SELECT COALESCE(SUM(sc.price), 0) INTO v_sum
      FROM ticket t JOIN seat_category sc ON sc.id_category = t.id_category WHERE t.id_booking = NEW.id_booking;
    IF NEW.amount <> v_sum THEN
        RAISE EXCEPTION 'Сумма платежа % не равна стоимости билетов %', NEW.amount, v_sum USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
DROP TRIGGER IF EXISTS trg_payment_before_insert ON payment;
CREATE TRIGGER trg_payment_before_insert BEFORE INSERT ON payment FOR EACH ROW EXECUTE FUNCTION public.trg_payment_validate();

-- D-03 (известное ограничение, не исправляется): отменённая бронь оставляет билет в таблице,
-- поэтому место остаётся заблокированным ограничением UNIQUE (category, row, seat). У role_manager нет права DELETE.
-- Вариант решения при необходимости: GRANT DELETE ON ticket TO role_manager; и удаление билетов при отмене.
