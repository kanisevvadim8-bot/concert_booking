package ru.etu.concerts.db;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * «Лаборатория ошибок» (Задания 2 и 3): безопасно вызывает каждую ожидаемую ошибку на живой БД.
 * Все запросы выполняются в транзакции, которая всегда откатывается, поэтому данные не меняются.
 */
public class ErrorLab {
    @FunctionalInterface
    private interface Body { String run(Connection c) throws SQLException; }

    private record LabCase(String id, String type, String title, String sql, String expected, Body body) { }

    private final RetryExecutor exec;
    private final List<LabCase> cases = new ArrayList<>();

    public ErrorLab(RetryExecutor exec) {
        this.exec = exec.withMaxAttempts(1);
        build();
    }

    private void build() {
        cases.add(new LabCase("E01", "syntax", "Опечатка в ключевом слове", "SELEC * FROM client", "42601",
                c -> { run(c, "SELEC * FROM client"); return "запрос выполнен"; }));
        cases.add(new LabCase("E02", "syntax", "Несуществующая таблица", "SELECT * FROM clients", "42P01",
                c -> { run(c, "SELECT * FROM clients"); return "запрос выполнен"; }));
        cases.add(new LabCase("E03", "syntax", "Несуществующий столбец", "SELECT artist_id FROM concert", "42703",
                c -> { run(c, "SELECT artist_id FROM concert"); return "запрос выполнен"; }));
        cases.add(new LabCase("E04", "logic", "INNER JOIN вместо LEFT JOIN в отчёте о выручке",
                "SELECT COUNT(DISTINCT c.id_concert) FROM concert c JOIN booking b ON b.id_concert = c.id_concert WHERE b.status = 'paid'",
                "результат отличается от эталона",
                c -> {
                    String inner = scalar(c, "SELECT COUNT(DISTINCT c.id_concert) FROM concert c JOIN booking b ON b.id_concert = c.id_concert WHERE b.status = 'paid'");
                    String all = scalar(c, "SELECT COUNT(*) FROM concert");
                    return "INNER JOIN вернул концертов: " + inner + ", эталон (LEFT JOIN): " + all
                            + (inner.equals(all) ? " — совпало" : " — концерты без продаж потеряны (логическая ошибка, исключения нет)");
                }));
        cases.add(new LabCase("E05", "logic", "Категория мест чужого концерта в процедуре book_ticket",
                "CALL book_ticket(3, 1, 4, 1, 1)", "дефект D-01, если БД приняла бронь",
                c -> {
                    run(c, "CALL book_ticket(3, 1, 4, 1, 1)");
                    return "БД приняла бронь: категория 4 относится к концерту 3, а бронь оформлена на концерт 1 (дефект D-01). "
                            + "Приложение отклоняет такой запрос до обращения к процедуре.";
                }));
        cases.add(new LabCase("E06", "logic", "Платёж на неверную сумму",
                "INSERT INTO payment (id_booking, amount) VALUES (4, 1.00)", "дефект D-02, если бронь стала paid",
                c -> {
                    run(c, "INSERT INTO payment (id_booking, amount) VALUES (4, 1.00)");
                    String st = scalar(c, "SELECT status FROM booking WHERE id_booking = 4");
                    return "после платежа 1.00 бронь 4 имеет статус «" + st + "» при стоимости билетов 3500 (дефект D-02). "
                            + "Приложение платит только точную сумму.";
                }));
        cases.add(new LabCase("E07", "runtime", "Дубликат e-mail (UNIQUE)",
                "INSERT INTO client (full_name, email) VALUES ('Тест', 'ivanov@mail.ru')", "23505",
                c -> { run(c, "INSERT INTO client (full_name, email) VALUES ('Тест', 'ivanov@mail.ru')"); return "запрос выполнен"; }));
        cases.add(new LabCase("E08", "runtime", "Нарушение внешнего ключа",
                "INSERT INTO booking (id_client, id_concert, status) VALUES (9999, 1, 'new')", "23503",
                c -> { run(c, "INSERT INTO booking (id_client, id_concert, status) VALUES (9999, 1, 'new')"); return "запрос выполнен"; }));
        cases.add(new LabCase("E09", "runtime", "NULL в обязательном поле",
                "INSERT INTO client (full_name, email) VALUES (NULL, 'e09@mail.ru')", "23502",
                c -> { run(c, "INSERT INTO client (full_name, email) VALUES (NULL, 'e09@mail.ru')"); return "запрос выполнен"; }));
        cases.add(new LabCase("E10", "runtime", "Нарушение CHECK (amount > 0)",
                "INSERT INTO payment (id_booking, amount) VALUES (4, -100)", "23514",
                c -> { run(c, "INSERT INTO payment (id_booking, amount) VALUES (4, -100)"); return "запрос выполнен"; }));
        cases.add(new LabCase("E11", "runtime", "Слишком длинное значение varchar(100)",
                "INSERT INTO client (full_name, email) VALUES (repeat('A', 101), 'e11@mail.ru')", "22001",
                c -> { run(c, "INSERT INTO client (full_name, email) VALUES (repeat('A', 101), 'e11@mail.ru')"); return "запрос выполнен"; }));
        cases.add(new LabCase("E12", "runtime", "Недостаточно прав у роли",
                "DELETE FROM client WHERE id_client = 3", "42501 (для role_manager)",
                c -> { run(c, "DELETE FROM client WHERE id_client = 3"); return "запрос выполнен (у этой роли есть право DELETE)"; }));
        cases.add(new LabCase("E13", "runtime", "Превышение времени выполнения запроса",
                "SET LOCAL statement_timeout = '100ms'; SELECT pg_sleep(1)", "57014",
                c -> { run(c, "SET LOCAL statement_timeout = '100ms'"); run(c, "SELECT pg_sleep(1)"); return "запрос выполнен"; }));
        cases.add(new LabCase("E14", "runtime", "Обрыв соединения сервером",
                "SELECT pg_terminate_backend(pg_backend_pid())", "57P01 или 08006",
                c -> { run(c, "SELECT pg_terminate_backend(pg_backend_pid())"); run(c, "SELECT 1"); return "соединение не оборвалось"; }));
        cases.add(new LabCase("E15", "retry", "Повторные попытки: две потери связи, затем успех",
                "RetryExecutor (3 попытки, паузы 1 и 2 с) + имитация обрыва", "успех с 3-й попытки", null));
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (LabCase lc : cases) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", lc.id());
            m.put("type", lc.type());
            m.put("title", lc.title());
            m.put("sql", lc.sql());
            m.put("expected", lc.expected());
            out.add(m);
        }
        return out;
    }

    public Map<String, Object> run(String id) {
        LabCase lc = cases.stream().filter(x -> x.id().equals(id)).findFirst()
                .orElseThrow(() -> DataAccessException.notFound("Неизвестный сценарий " + id));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", lc.id());
        r.put("title", lc.title());
        r.put("sql", lc.sql());
        r.put("expected", lc.expected());
        long t0 = System.nanoTime();
        if (lc.body() == null) {
            runRetryDemo(r);
        } else {
            try {
                String note = exec.execute("lab:" + id, c -> {
                    c.setAutoCommit(false);
                    try { return lc.body().run(c); } finally { ConcertDao.rollbackQuietly(c); }
                });
                r.put("outcome", "ok");
                r.put("message", note);
            } catch (DataAccessException e) {
                r.put("outcome", "error");
                r.put("sql_state", e.sqlState());
                r.put("error_kind", e.kind().name());
                r.put("is_transient", e.isTransient());
                r.put("retry", e.isTransient() ? "повторять (до 3 раз, паузы 1 и 2 с)" : "не повторять");
                r.put("message", e.getMessage());
                Throwable cause = e.getCause();
                r.put("detail", cause == null ? null : firstLine(cause.getMessage()));
            }
        }
        r.put("elapsed_ms", (System.nanoTime() - t0) / 1_000_000);
        return r;
    }

    private void runRetryDemo(Map<String, Object> r) {
        int[] failures = {2};
        List<Long> pauses = new ArrayList<>();
        ConnectionProvider flaky = () -> {
            if (failures[0]-- > 0) throw new SQLException("simulated connection loss", "08006");
            return exec.provider().open();
        };
        RetryExecutor re = new RetryExecutor(flaky, 3, 1000, ms -> { pauses.add(ms); Thread.sleep(ms); });
        try {
            String v = re.execute("lab:E15", c -> scalar(c, "SELECT 1"));
            r.put("outcome", "ok");
            r.put("message", "Результат получен (" + v + ") после 2 сбоев связи; паузы между попытками: " + pauses + " мс");
            r.put("attempts", 3);
        } catch (DataAccessException e) {
            r.put("outcome", "error");
            r.put("sql_state", e.sqlState());
            r.put("error_kind", e.kind().name());
            r.put("is_transient", e.isTransient());
            r.put("message", e.getMessage());
        }
    }

    private static void run(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) { st.execute(sql); }
    }

    private static String scalar(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    private static String firstLine(String s) {
        if (s == null) return null;
        int i = s.indexOf('\n');
        return i < 0 ? s : s.substring(0, i);
    }
}
