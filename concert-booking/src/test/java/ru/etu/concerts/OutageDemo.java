package ru.etu.concerts;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * Имитация остановки PostgreSQL без остановки службы: вместо настоящего драйвера регистрируется заглушка,
 * которая отказывает в соединении (SQLState 08001), как это делает JDBC-драйвер при выключенном сервере.
 * Запуск: этот класс вместо Main (те же переменные окружения). Сайт показывает ошибку, а в «Диагностике»
 * виден журнал повторных попыток (3 попытки, паузы 1 и 2 с).
 */
public class OutageDemo {
    public static void main(String[] args) throws Exception {
        DriverManager.registerDriver(new Driver() {
            @Override public Connection connect(String url, Properties info) throws SQLException {
                if (!acceptsURL(url)) return null;
                throw new SQLException("Connection to localhost:5432 refused. Check that the hostname and port are correct "
                        + "and that the postmaster is accepting TCP/IP connections.", "08001");
            }
            @Override public boolean acceptsURL(String url) { return url != null && url.startsWith("jdbc:postgresql:"); }
            @Override public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) { return new DriverPropertyInfo[0]; }
            @Override public int getMajorVersion() { return 1; }
            @Override public int getMinorVersion() { return 0; }
            @Override public boolean jdbcCompliant() { return false; }
            @Override public Logger getParentLogger() { return Logger.getAnonymousLogger(); }
        });
        Main.main(args);
    }
}
