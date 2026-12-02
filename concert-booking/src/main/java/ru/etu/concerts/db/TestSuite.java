package ru.etu.concerts.db;

import ru.etu.concerts.db.Models.BookingRequest;
import ru.etu.concerts.db.Models.Seat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Автоматический прогон тест-кейсов из заданий 5 и 6 на живой БД. Результаты (PASS/FAIL/MANUAL)
 * переносятся в таблицы отчёта. Данные не меняются: все записи выполняются в откатываемых
 * транзакциях (исключение — RC-04, оно доступно только привилегированной роли и сразу чистит за собой).
 * Ожидается исходное состояние БД из дампа concert_booking.sql.
 */
public class TestSuite {
    public record Out(String actual, boolean ok) { }
    public record TestResult(String id, String title, String expected, String actual, String status) { }

    private record Case(String id, String title, String expected, Callable<Out> body) { }

    private final ConnectionProvider provider;
    private final ConcertDao dao;
    private final DbConfig config;
    private boolean privileged;

    public TestSuite(ConnectionProvider provider, ConcertDao dao, DbConfig config) {
        this.provider = provider;
        this.dao = dao;
        this.config = config;
    }

    // ---------- запуск ----------

    public List<TestResult> run(String suite) {
        detectPrivileges();
        List<Case> cases = "resilience".equals(suite) ? resilienceCases() : functionalCases();
        List<TestResult> out = new ArrayList<>();
        for (Case c : cases) {
            try {
                Out o = c.body().call();
                if (o == null) out.add(new TestResult(c.id(), c.title(), c.expected(), "требуется ручная проверка", "MANUAL"));
                else out.add(new TestResult(c.id(), c.title(), c.expected(), o.actual(), o.ok() ? "PASS" : "FAIL"));
            } catch (ManualException m) {
                out.add(new TestResult(c.id(), c.title(), c.expected(), m.getMessage(), "MANUAL"));
            } catch (Throwable t) {
                out.add(new TestResult(c.id(), c.title(), c.expected(), "исключение: " + t.getClass().getSimpleName() + ": " + first(t.getMessage()), "FAIL"));
            }
        }
        return out;
    }

    public boolean isPrivileged() { return privileged; }

    private void detectPrivileges() {
        try (Connection c = provider.open(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                "SELECT COALESCE((SELECT rolsuper FROM pg_roles WHERE rolname = current_user), false) "
                + "OR (CASE WHEN EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'role_admin') "
                + "THEN pg_has_role(current_user, 'role_admin', 'MEMBER') ELSE false END)")) {
            rs.next();
            privileged = rs.getBoolean(1);
        } catch (SQLException e) {
            privileged = false;
        }
    }

    // ---------- функциональные тест-кейсы (задание 5) ----------

    private List<Case> functionalCases() {
        List<Case> l = new ArrayList<>();
        l.add(new Case("TC-01", "Соединение установлено, выведены 3 концерта", "3 концерта: Madkid, GUF, ICEGERGERT", () -> {
            var rows = dao.listConcerts();
            StringBuilder sb = new StringBuilder();
            for (var r : rows) sb.append(sb.length() == 0 ? "" : ", ").append(r.get("artist"));
            boolean ok = rows.size() == 3 && sb.toString().contains("Madkid") && sb.toString().contains("GUF") && sb.toString().contains("ICEGERGERT");
            return new Out(rows.size() + " концерта: " + sb, ok);
        }));
        l.add(new Case("TC-02", "Клиент добавлен, выдан новый id", "id > 0, запись видна в той же транзакции", () -> tx(c -> {
            try (PreparedStatement ps = c.prepareStatement(Queries.get("clients.insert"))) {
                ps.setString(1, "Тестов Тест"); ps.setString(2, "tc02@mail.ru"); ps.setString(3, "+79005556677");
                try (ResultSet rs = ps.executeQuery()) { rs.next(); long id = rs.getLong(1); return new Out("новый id_client = " + id, id > 0); }
            }
        })));
        l.add(new Case("TC-03", "Билеты клиента 1: «Партер», ряд 5, места 10 и 11, 3500, paid", "2 билета", () -> {
            var rows = dao.clientTickets(1);
            StringBuilder sb = new StringBuilder();
            boolean ok = rows.size() == 2;
            for (var r : rows) {
                sb.append(r.get("category")).append(" ряд ").append(r.get("row_num")).append(" место ").append(r.get("seat_num"))
                  .append(" ").append(r.get("price")).append(" ").append(r.get("status")).append("; ");
                ok &= "paid".equals(r.get("status")) && "Партер".equals(r.get("category")) && ((Number) r.get("row_num")).intValue() == 5;
            }
            return new Out(rows.size() + " билета: " + sb, ok);
        }));
        l.add(new Case("TC-04", "Карта мест концерта 1: занято 4 места в 2 категориях", "occupied = 4, categories = 2", () -> {
            var d = dao.concertDetails(1);
            int occ = ((List<?>) d.get("occupied")).size();
            int cats = ((List<?>) d.get("categories")).size();
            return new Out("занято мест: " + occ + ", категорий: " + cats, occ == 4 && cats == 2);
        }));
        l.add(new Case("TC-05", "NULL в NOT NULL (client.full_name)", "SQLState 23502",
                () -> tx(c -> expectState(c, "23502", "INSERT INTO client (full_name, email) VALUES (NULL, 'tc05@mail.ru')"))));
        l.add(new Case("TC-06", "Дубликат UNIQUE (client.email = ivanov@mail.ru)", "SQLState 23505",
                () -> tx(c -> expectState(c, "23505", "INSERT INTO client (full_name, email) VALUES ('Тест', 'ivanov@mail.ru')"))));
        l.add(new Case("TC-07", "full_name длиной 101 символ (varchar(100))", "SQLState 22001",
                () -> tx(c -> expectState(c, "22001", "INSERT INTO client (full_name, email) VALUES (repeat('A', 101), 'tc07@mail.ru')"))));
        l.add(new Case("TC-08", "Бронь с несуществующим клиентом 9999 (FOREIGN KEY)", "SQLState 23503",
                () -> tx(c -> expectState(c, "23503", "INSERT INTO booking (id_client, id_concert, status) VALUES (9999, 1, 'new')"))));
        l.add(new Case("TC-09", "Платёж с amount = -100 (CHECK amount > 0)", "SQLState 23514",
                () -> tx(c -> expectState(c, "23514", "INSERT INTO payment (id_booking, amount) VALUES (4, -100)"))));
        l.add(new Case("TC-10", "Статус брони 'done' (CHECK new/paid/cancelled)", "SQLState 23514",
                () -> tx(c -> expectState(c, "23514", "UPDATE booking SET status = 'done' WHERE id_booking = 4"))));
        l.add(new Case("TC-11", "Занятое место: категория 1, ряд 5, место 10", "SQLState 23505",
                () -> tx(c -> expectState(c, "23505", "INSERT INTO ticket (id_booking, id_category, row_num, seat_num) VALUES (4, 1, 5, 10)"))));
        l.add(new Case("TC-12", "Билет с row_num = 0 (CHECK row_num > 0)", "SQLState 23514",
                () -> tx(c -> expectState(c, "23514", "INSERT INTO ticket (id_booking, id_category, row_num, seat_num) VALUES (4, 1, 0, 1)"))));
        l.add(new Case("TC-13", "Удаление концерта 1, на который ссылаются брони (ON DELETE RESTRICT)",
                "23503 (admin/postgres) или 42501 (role_manager без права DELETE)",
                () -> tx(c -> expectState(c, privileged ? "23503" : "42501", "DELETE FROM concert WHERE id_concert = 1"))));
        l.add(new Case("TC-14", "Второй платёж для брони 1 (UNIQUE payment.id_booking)", "23505 (до 06_fixes.sql) или 23514 (после)",
                () -> tx(c -> expectState(c, "23505|23514", "INSERT INTO payment (id_booking, amount) VALUES (1, 100)"))));
        l.add(new Case("TC-15", "Триггер: платёж 3500 переводит бронь 4 в paid", "status = paid", () -> tx(c -> {
            exec(c, "INSERT INTO payment (id_booking, amount) VALUES (4, 3500)");
            String st = scalar(c, "SELECT status FROM booking WHERE id_booking = 4");
            return new Out("status = " + st, "paid".equals(st));
        })));
        l.add(new Case("TC-16", "Каскадное удаление билетов при удалении брони 4 (ON DELETE CASCADE)",
                "билетов 0 (admin/postgres) или 42501 (role_manager)", () -> tx(c -> {
            if (!privileged) return expectState(c, "42501", "DELETE FROM booking WHERE id_booking = 4");
            exec(c, "DELETE FROM booking WHERE id_booking = 4");
            String n = scalar(c, "SELECT COUNT(*) FROM ticket WHERE id_booking = 4");
            return new Out("билетов брони 4 после удаления: " + n, "0".equals(n));
        })));
        l.add(new Case("TC-17", "Процедура book_ticket(3,2,3,1,1): бронь new и один билет", "booking +1, ticket +1, status = new", () -> tx(c -> {
            int b0 = Integer.parseInt(scalar(c, "SELECT COUNT(*) FROM booking"));
            int t0 = Integer.parseInt(scalar(c, "SELECT COUNT(*) FROM ticket"));
            exec(c, "CALL book_ticket(3, 2, 3, 1, 1)");
            int b1 = Integer.parseInt(scalar(c, "SELECT COUNT(*) FROM booking"));
            int t1 = Integer.parseInt(scalar(c, "SELECT COUNT(*) FROM ticket"));
            String st = scalar(c, "SELECT b.status FROM booking b JOIN ticket t ON t.id_booking = b.id_booking WHERE t.id_category = 3 AND t.row_num = 1 AND t.seat_num = 1");
            return new Out("брони " + b0 + "→" + b1 + ", билеты " + t0 + "→" + t1 + ", статус " + st, b1 == b0 + 1 && t1 == t0 + 1 && "new".equals(st));
        })));
        l.add(new Case("TC-18", "book_ticket на занятое место (категория 3, ряд 2, место 7)", "SQLState 23505, число броней не изменилось", () -> tx(c -> {
            int b0 = Integer.parseInt(scalar(c, "SELECT COUNT(*) FROM booking"));
            Out o = expectState(c, "23505", "CALL book_ticket(3, 2, 3, 2, 7)");
            int b1 = Integer.parseInt(scalar(c, "SELECT COUNT(*) FROM booking"));
            return new Out(o.actual() + "; брони " + b0 + "→" + b1, o.ok() && b0 == b1);
        })));
        l.add(new Case("TC-19", "Приложение: категория 4 не относится к концерту 1", "бизнес-ошибка, запись не создана", () -> {
            try {
                dao.bookTicket(new BookingRequest(3, 1, 4, List.of(new Seat(1, 1))));
                return new Out("бронирование выполнено (ошибка!)", false);
            } catch (DataAccessException e) {
                return new Out(e.kind() + ": " + e.getMessage(), e.kind() == ErrorKind.BUSINESS);
            }
        }));
        l.add(new Case("TC-20", "Приложение: повторная оплата уже оплаченной брони 1", "бизнес-ошибка, платёж не создан", () -> {
            try {
                dao.payBooking(1);
                return new Out("оплата выполнена (ошибка!)", false);
            } catch (DataAccessException e) {
                return new Out(e.kind() + ": " + e.getMessage(), e.kind() == ErrorKind.BUSINESS);
            }
        }));
        return l;
    }

    // ---------- устойчивость к сбоям (задание 6) ----------

    private List<Case> resilienceCases() {
        List<Case> l = new ArrayList<>();
        l.add(new Case("RC-01", "Обрыв соединения в середине транзакции бронирования",
                "соединение прервано (CONNECTION), «брони без билета» нет", () -> {
            int before = count("booking");
            String state = null;
            ErrorKind kind = null;
            try (Connection c = provider.open()) {
                c.setAutoCommit(false);
                exec(c, "INSERT INTO booking (id_client, id_concert, status) VALUES (3, 2, 'new')");
                try {
                    exec(c, "SELECT pg_terminate_backend(pg_backend_pid())");
                    exec(c, "SELECT 1");
                } catch (SQLException e) {
                    state = e.getSQLState();
                    kind = SqlErrorClassifier.classify(e);
                }
            }
            int after = count("booking");
            return new Out("SQLState " + state + " (" + kind + "); броней до " + before + ", после " + after,
                    kind == ErrorKind.CONNECTION && before == after);
        }));
        l.add(new Case("RC-02", "Короткий сбой связи: 2 неудачи, успех с 3-й попытки (имитация)",
                "результат получен, 3 попытки, паузы 1000 и 2000 мс", () -> {
            int[] fails = {2};
            List<Long> pauses = new ArrayList<>();
            ConnectionProvider flaky = () -> {
                if (fails[0]-- > 0) throw new SQLException("simulated", "08006");
                return provider.open();
            };
            RetryExecutor re = new RetryExecutor(flaky, 3, 1000, pauses::add);
            String v = re.execute("RC-02", c -> scalar(c, "SELECT 1"));
            return new Out("результат " + v + ", паузы " + pauses, "1".equals(v) && pauses.equals(List.of(1000L, 2000L)));
        }));
        l.add(new Case("RC-03", "Длительная недоступность сервера: 3 попытки, затем ошибка (имитация)",
                "DataAccessException(CONNECTION), ровно 3 попытки", () -> {
            List<Long> pauses = new ArrayList<>();
            RetryExecutor re = new RetryExecutor(() -> { throw new SQLException("simulated", "08001"); }, 3, 1000, pauses::add);
            try {
                re.execute("RC-03", c -> null);
                return new Out("ошибка не возникла", false);
            } catch (DataAccessException e) {
                return new Out(e.kind() + ", попыток " + e.attempts() + ", паузы " + pauses,
                        e.kind() == ErrorKind.CONNECTION && e.attempts() == 3);
            }
        }));
        l.add(new Case("RC-04", "Два потока бронируют одно место (категория 3, ряд 3, место 3)",
                "одна бронь создана, вторая — SQLState 23505", this::concurrentBooking));
        l.add(new Case("RC-05", "Оплата и отмена одной брони: вторая транзакция ждёт первую",
                "ожидание ≥ 600 мс, данные согласованы", () -> {
            CountDownLatch locked = new CountDownLatch(1);
            ExecutorService ex = Executors.newSingleThreadExecutor();
            Future<?> a = ex.submit(() -> {
                try (Connection c = provider.open()) {
                    c.setAutoCommit(false);
                    exec(c, "UPDATE booking SET status = 'cancelled' WHERE id_booking = 4");
                    locked.countDown();
                    Thread.sleep(800);
                    c.rollback();
                } catch (Exception e) { locked.countDown(); throw new RuntimeException(e); }
            });
            locked.await();
            long t0 = System.nanoTime();
            String status;
            try (Connection c = provider.open()) {
                c.setAutoCommit(false);
                status = scalar(c, "SELECT status FROM booking WHERE id_booking = 4 FOR UPDATE");
                c.rollback();
            }
            long ms = (System.nanoTime() - t0) / 1_000_000;
            a.get(5, TimeUnit.SECONDS);
            ex.shutdown();
            return new Out("вторая транзакция ждала " + ms + " мс, увидела статус «" + status + "»", ms >= 600 && "new".equals(status));
        }));
        l.add(new Case("RC-06", "Взаимоблокировка двух транзакций (deadlock)",
                "одна из транзакций прервана с SQLState 40P01", () -> {
            CyclicBarrier barrier = new CyclicBarrier(2);
            ExecutorService ex = Executors.newFixedThreadPool(2);
            Future<String> fa = ex.submit(() -> deadlockWorker(barrier, 1, 2));
            Future<String> fb = ex.submit(() -> deadlockWorker(barrier, 2, 1));
            String ra = fa.get(15, TimeUnit.SECONDS), rb = fb.get(15, TimeUnit.SECONDS);
            ex.shutdown();
            long n = List.of(ra, rb).stream().filter("40P01"::equals).count();
            return new Out("поток A: " + ra + ", поток B: " + rb, n == 1);
        }));
        l.add(new Case("RC-07", "Превышение времени подключения (адрес 10.255.255.1, таймаут 2 с)",
                "ошибка CONNECTION вместо зависания", () -> {
            DbConfig bad = new DbConfig("jdbc:postgresql://10.255.255.1:5432/concert_booking", config.user(), "x", 0);
            long t0 = System.nanoTime();
            try {
                new DriverManagerConnectionProvider(bad, 2, 5).open().close();
                return new Out("соединение установлено (ошибка!)", false);
            } catch (SQLException e) {
                long ms = (System.nanoTime() - t0) / 1_000_000;
                ErrorKind k = SqlErrorClassifier.classify(e);
                return new Out("SQLState " + e.getSQLState() + " (" + k + ") через " + ms + " мс", k == ErrorKind.CONNECTION && ms < 6000);
            }
        }));
        l.add(new Case("RC-08", "Переполнение пула: лимит 2 соединения, третий запрос ждёт 0,5 с",
                "POOL_EXHAUSTED, после закрытия соединение снова доступно", () -> {
            BoundedConnectionProvider pool = new BoundedConnectionProvider(provider, 2, 500);
            Connection c1 = pool.open(), c2 = pool.open();
            String third;
            boolean ok;
            try {
                pool.open().close();
                third = "третье соединение открыто (ошибка!)";
                ok = false;
            } catch (DataAccessException e) {
                third = e.kind() + ": " + e.getMessage();
                ok = e.kind() == ErrorKind.POOL_EXHAUSTED;
            }
            c1.close();
            c2.close();
            try (Connection again = pool.open()) { ok &= again.isValid(2); }
            return new Out(third + "; свободно после закрытия: " + pool.available(), ok && pool.available() == 2);
        }));
        l.add(new Case("RC-09", "Превышение времени выполнения запроса (statement_timeout = 100 мс)",
                "SQLState 57014 → TIMEOUT, без повторов", () -> tx(c -> {
            exec(c, "SET LOCAL statement_timeout = '100ms'");
            try {
                exec(c, "SELECT pg_sleep(1)");
                return new Out("запрос выполнен (ошибка!)", false);
            } catch (SQLException e) {
                ErrorKind k = SqlErrorClassifier.classify(e);
                return new Out("SQLState " + e.getSQLState() + " → " + k + ", временная: " + k.isTransient(),
                        "57014".equals(e.getSQLState()) && k == ErrorKind.TIMEOUT && !k.isTransient());
            }
        })));
        l.add(new Case("RC-10", "Длительная блокировка таблицы ticket (lock_timeout = 2 с)",
                "SQLState 55P03 через ~2 с", () -> {
            CountDownLatch locked = new CountDownLatch(1), done = new CountDownLatch(1);
            ExecutorService ex = Executors.newSingleThreadExecutor();
            Future<?> a = ex.submit(() -> {
                try (Connection c = provider.open()) {
                    c.setAutoCommit(false);
                    exec(c, "LOCK TABLE ticket IN ACCESS EXCLUSIVE MODE");
                    locked.countDown();
                    done.await(15, TimeUnit.SECONDS);
                    c.rollback();
                } catch (Exception e) { locked.countDown(); throw new RuntimeException(e); }
            });
            Out out;
            try {
                if (!locked.await(5, TimeUnit.SECONDS)) return new Out("блокировка не получена", false);
                long t0 = System.nanoTime();
                try (Connection c = provider.open()) {
                    c.setAutoCommit(false);
                    exec(c, "SET LOCAL lock_timeout = '2s'");
                    try {
                        exec(c, "SELECT COUNT(*) FROM ticket");
                        out = new Out("запрос выполнен (ошибка!)", false);
                    } catch (SQLException e) {
                        long ms = (System.nanoTime() - t0) / 1_000_000;
                        out = new Out("SQLState " + e.getSQLState() + " через " + ms + " мс", "55P03".equals(e.getSQLState()));
                    }
                    c.rollback();
                }
            } finally {
                done.countDown();
            }
            a.get(5, TimeUnit.SECONDS);
            ex.shutdown();
            return out;
        }));
        return l;
    }

    private Out concurrentBooking() throws Exception {
        if (!privileged) throw new ManualException("нужна роль с правом DELETE (role_admin или postgres): тест создаёт и удаляет бронь");
        CountDownLatch aHolds = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            Future<String> fa = ex.submit(() -> {
                try (Connection c = provider.open()) {
                    c.setAutoCommit(false);
                    exec(c, "CALL book_ticket(3, 2, 3, 3, 3)");
                    aHolds.countDown();
                    Thread.sleep(800);
                    c.commit();
                    return "OK";
                } catch (SQLException e) { aHolds.countDown(); return e.getSQLState(); }
            });
            aHolds.await();
            Future<String> fb = ex.submit(() -> {
                try (Connection c = provider.open()) {
                    c.setAutoCommit(false);
                    exec(c, "CALL book_ticket(1, 2, 3, 3, 3)");
                    c.commit();
                    return "OK";
                } catch (SQLException e) { return e.getSQLState(); }
            });
            String ra = fa.get(15, TimeUnit.SECONDS), rb = fb.get(15, TimeUnit.SECONDS);
            long ok = List.of(ra, rb).stream().filter("OK"::equals).count();
            long dup = List.of(ra, rb).stream().filter("23505"::equals).count();
            return new Out("поток A: " + ra + ", поток B: " + rb, ok == 1 && dup == 1);
        } finally {
            ex.shutdown();
            try (Connection c = provider.open(); Statement st = c.createStatement()) {
                st.executeUpdate("DELETE FROM booking WHERE id_booking IN "
                        + "(SELECT id_booking FROM ticket WHERE id_category = 3 AND row_num = 3 AND seat_num = 3)");
            }
        }
    }

    private String deadlockWorker(CyclicBarrier barrier, int first, int second) {
        try (Connection c = provider.open()) {
            c.setAutoCommit(false);
            try {
                exec(c, "UPDATE booking SET status = status WHERE id_booking = " + first);
                barrier.await(10, TimeUnit.SECONDS);
                exec(c, "UPDATE booking SET status = status WHERE id_booking = " + second);
                return "OK";
            } finally {
                try { c.rollback(); } catch (SQLException ignored) { }
            }
        } catch (SQLException e) {
            return e.getSQLState();
        } catch (Exception e) {
            return "ERR " + e.getClass().getSimpleName();
        }
    }

    // ---------- вспомогательные ----------

    private static class ManualException extends Exception {
    private static final long serialVersionUID = 1L;
        ManualException(String m) { super(m); }
    }

    @FunctionalInterface
    private interface TxBody { Out run(Connection c) throws Exception; }

    /** Выполняет тело в транзакции, которая всегда откатывается. */
    private Out tx(TxBody body) throws Exception {
        try (Connection c = provider.open()) {
            c.setAutoCommit(false);
            try { return body.run(c); } finally { try { c.rollback(); } catch (SQLException ignored) { } }
        }
    }

    /** Выполняет запрос и сравнивает SQLState ошибки с ожидаемым (savepoint, чтобы транзакция продолжалась). */
    private static Out expectState(Connection c, String expected, String sql) throws SQLException {
        Savepoint sp = c.setSavepoint();
        try {
            exec(c, sql);
            return new Out("запрос выполнен без ошибки", false);
        } catch (SQLException e) {
            c.rollback(sp);
            return new Out("SQLState " + e.getSQLState() + ": " + first(e.getMessage()), List.of(expected.split("\\|")).contains(e.getSQLState()));
        }
    }

    private int count(String table) throws SQLException {
        try (Connection c = provider.open()) { return Integer.parseInt(scalar(c, "SELECT COUNT(*) FROM " + table)); }
    }

    private static void exec(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) { st.execute(sql); }
    }

    private static String scalar(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    private static String first(String s) {
        if (s == null) return "";
        int i = s.indexOf('\n');
        return i < 0 ? s : s.substring(0, i);
    }
}
