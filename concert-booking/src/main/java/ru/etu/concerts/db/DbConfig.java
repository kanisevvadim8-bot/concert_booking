package ru.etu.concerts.db;

/**
 * Параметры подключения. Берутся из переменных окружения, поэтому пароль не хранится в исходном коде.
 * CONCERT_DB_URL, CONCERT_DB_USER, CONCERT_DB_PASSWORD, CONCERT_PORT.
 */
public record DbConfig(String url, String user, String password, int port) {

    public static final String DEFAULT_URL = "jdbc:postgresql://localhost:5432/concert_booking";

    public static DbConfig fromEnv() {
        String url = env("CONCERT_DB_URL", DEFAULT_URL);
        String user = System.getenv("CONCERT_DB_USER");
        String password = System.getenv("CONCERT_DB_PASSWORD");
        if (user == null || user.isBlank() || password == null) {
            throw new IllegalStateException(
                "Не заданы переменные окружения CONCERT_DB_USER и CONCERT_DB_PASSWORD "
                + "(см. README.md, раздел «Запуск»).");
        }
        int port = Integer.parseInt(env("CONCERT_PORT", "8080"));
        return new DbConfig(url, user, password, port);
    }

    private static String env(String name, String def) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? def : v;
    }

    /** Строка для журнала: пароль никогда не выводится. */
    @Override public String toString() { return "DbConfig[url=" + url + ", user=" + user + ", password=***]"; }
}
