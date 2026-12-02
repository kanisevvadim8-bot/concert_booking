package ru.etu.concerts.db;

import ru.etu.concerts.web.Json;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Самопроверка модуля без обращения к БД: соединение заменено заглушкой, которая «падает» с заданным SQLState.
 * Запуск: класс содержит main(), выполняется из IntelliJ IDEA или командой mvn exec:java -Dexec.mainClass=...SelfTest.
 */
public class SelfTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        ru.etu.concerts.Console.utf8();
        classification();
        retry();
        pool();
        helpers();
        System.out.println();
        System.out.println("Проверок пройдено: " + passed + ", провалено: " + failed);
        System.out.println(failed == 0 ? "ВСЕ ТЕСТЫ ПРОЙДЕНЫ" : "ЕСТЬ ОШИБКИ");
        if (failed > 0) System.exit(1);
    }

    // ---------- классификация SQLState ----------

    private static void classification() {
        String[][] table = {
            {"23505", "INTEGRITY_DUPLICATE"}, {"23503", "INTEGRITY_FOREIGN_KEY"}, {"23502", "INTEGRITY_NOT_NULL"},
            {"23514", "INTEGRITY_CHECK"}, {"22001", "DATA_TOO_LONG"}, {"42601", "SYNTAX"}, {"42P01", "SYNTAX"},
            {"42703", "SYNTAX"}, {"42501", "PERMISSION"}, {"08006", "CONNECTION"}, {"57P01", "CONNECTION"},
            {"40P01", "CONCURRENCY"}, {"57014", "TIMEOUT"}, {"55P03", "TIMEOUT"}, {"53300", "CONNECTION"},
            {null, "UNKNOWN"}};
        for (String[] row : table) {
            ErrorKind k = SqlErrorClassifier.classify(new SQLException("test", row[0]));
            check(k.name().equals(row[1]), row[0] + " -> " + k);
        }
    }

    // ---------- повторные попытки ----------

    private static void retry() {
        // два сбоя связи, затем успех
        List<Long> pauses = new ArrayList<>();
        int[] calls = {0};
        RetryExecutor re = new RetryExecutor(stub(() -> { if (calls[0]++ < 2) throw new SQLException("lost", "08006"); }), 3, 1000, pauses::add);
        String res = re.execute("t1", c -> "ok");
        check("ok".equals(res), "retry: результат после 2 сбоев");
        check(calls[0] == 3, "retry: число попыток = " + calls[0]);
        check(pauses.equals(List.of(1000L, 2000L)), "retry: паузы " + pauses + " мс");

        // постоянный сбой связи
        pauses.clear();
        int[] n = {0};
        RetryExecutor always = new RetryExecutor(() -> { n[0]++; throw new SQLException("down", "08001"); }, 3, 1000, pauses::add);
        try {
            always.execute("t2", c -> "x");
            check(false, "retry exhausted: ожидалось исключение");
        } catch (DataAccessException e) {
            check(e.kind() == ErrorKind.CONNECTION, "retry exhausted: вид ошибки " + e.kind());
            check(n[0] == 3 && e.attempts() == 3, "retry exhausted: попыток ровно " + n[0]);
        }

        // ошибка целостности: повторов нет
        for (String[] t : new String[][]{{"23505", "INTEGRITY_DUPLICATE"}, {"42601", "SYNTAX"}, {"57014", "TIMEOUT"}}) {
            int[] cnt = {0};
            RetryExecutor once = new RetryExecutor(stub(() -> { }), 3, 1000, p -> { });
            try {
                once.execute("t3", c -> { cnt[0]++; throw new SQLException("x", t[0]); });
                check(false, t[0] + ": ожидалось исключение");
            } catch (DataAccessException e) {
                check(e.kind().name().equals(t[1]), t[0] + ": вид ошибки " + e.kind());
                check(cnt[0] == 1, t[0] + ": повторов нет (1 попытка)");
            }
        }

        // бизнес-ошибка проходит без повторов и без превращения
        int[] b = {0};
        RetryExecutor biz = new RetryExecutor(stub(() -> { }), 3, 1000, p -> { });
        try {
            biz.execute("t4", c -> { b[0]++; throw DataAccessException.business("нельзя"); });
        } catch (DataAccessException e) {
            check(e.kind() == ErrorKind.BUSINESS && b[0] == 1, "business: без повторов, вид " + e.kind());
        }
    }

    // ---------- ограничение числа соединений ----------

    private static void pool() {
        BoundedConnectionProvider pool = new BoundedConnectionProvider(stub(() -> { }), 2, 100);
        try {
            Connection a = pool.open(), b = pool.open();
            check(pool.available() == 0, "pool: занято 2 из 2");
            try {
                pool.open();
                check(false, "pool: третье соединение должно ждать и отказать");
            } catch (DataAccessException e) {
                check(e.kind() == ErrorKind.POOL_EXHAUSTED, "pool: третье соединение -> " + e.kind());
            }
            a.close();
            b.close();
            b.close();
            check(pool.available() == 2, "pool: после закрытия свободно " + pool.available() + " (двойное close не ломает счёт)");
        } catch (SQLException e) {
            check(false, "pool: " + e);
        }
    }

    // ---------- вспомогательные классы ----------

    private static void helpers() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", "Иван \"Тест\"\nновая строка");
        m.put("price", new BigDecimal("3500.00"));
        m.put("list", List.of(1L, 2L));
        m.put("none", null);
        Map<String, Object> back = Json.parseObject(Json.write(m));
        check("Иван \"Тест\"\nновая строка".equals(back.get("name")), "json: строка с кириллицей и кавычками");
        check(((Number) back.get("price")).doubleValue() == 3500.0, "json: число");
        check(back.containsKey("none") && back.get("none") == null, "json: null");
        try { Json.parseObject("{\"a\": }"); check(false, "json: ошибка разбора"); }
        catch (Json.ParseException e) { check(true, "json: некорректный ввод отклонён"); }

        check(ConcertDao.escapeLike("100%_\\").equals("100\\%\\_\\\\"), "like: служебные символы экранированы");
        check(Queries.get("concerts.list").contains("FROM concert"), "queries: запросы загружены из queries.sql");
        check(!Queries.get("bookings.list").contains("'+"), "queries: нет конкатенации");
        check(new DbConfig("jdbc:x", "u", "secret", 1).toString().indexOf("secret") < 0, "config: пароль не попадает в журнал");
        DataAccessException e = new DataAccessException(ErrorKind.INTEGRITY_DUPLICATE, new SQLException("d", "23505"), 1).withMessage("Клиент с таким e-mail уже существует");
        check(e.kind() == ErrorKind.INTEGRITY_DUPLICATE && "23505".equals(e.sqlState()), "exception: withMessage сохраняет вид и SQLState");
    }

    // ---------- утилиты ----------

    private interface Hook { void run() throws SQLException; }

    /** Соединение-заглушка: close() ничего не делает, остальные методы не поддерживаются. */
    private static ConnectionProvider stub(Hook onOpen) {
        return () -> {
            onOpen.run();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                    (p, method, a) -> {
                        if (method.getName().equals("close")) return null;
                        if (method.getName().equals("isClosed")) return false;
                        throw new UnsupportedOperationException(method.getName());
                    });
        };
    }

    private static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (ok) passed++; else failed++;
    }
}
