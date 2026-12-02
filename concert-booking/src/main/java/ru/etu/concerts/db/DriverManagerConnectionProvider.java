package ru.etu.concerts.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/** Открывает соединение через JDBC с ограничением времени подключения и ожидания ответа. */
public class DriverManagerConnectionProvider implements ConnectionProvider {
    private final DbConfig config;
    private final int connectTimeoutSec;
    private final int socketTimeoutSec;

    public DriverManagerConnectionProvider(DbConfig config) { this(config, 5, 30); }

    public DriverManagerConnectionProvider(DbConfig config, int connectTimeoutSec, int socketTimeoutSec) {
        this.config = config;
        this.connectTimeoutSec = connectTimeoutSec;
        this.socketTimeoutSec = socketTimeoutSec;
    }

    @Override
    public Connection open() throws SQLException {
        Properties p = new Properties();
        p.setProperty("user", config.user());
        p.setProperty("password", config.password());
        p.setProperty("connectTimeout", String.valueOf(connectTimeoutSec));
        p.setProperty("socketTimeout", String.valueOf(socketTimeoutSec));
        p.setProperty("loginTimeout", String.valueOf(connectTimeoutSec));
        p.setProperty("ApplicationName", "concert-booking-site");
        return DriverManager.getConnection(config.url(), p);
    }
}
