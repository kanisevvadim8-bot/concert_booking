package ru.etu.concerts;

import ru.etu.concerts.db.BoundedConnectionProvider;
import ru.etu.concerts.db.ConcertDao;
import ru.etu.concerts.db.DbConfig;
import ru.etu.concerts.db.DriverManagerConnectionProvider;
import ru.etu.concerts.db.ErrorLab;
import ru.etu.concerts.db.RetryExecutor;
import ru.etu.concerts.db.TestSuite;
import ru.etu.concerts.web.WebServer;

/** Точка входа: собирает слои (конфигурация → соединения → повторы → DAO) и запускает сайт. */
public class Main {
    public static void main(String[] args) throws Exception {
        Console.utf8();
        DbConfig config;
        try {
            config = DbConfig.fromEnv();
        } catch (IllegalStateException e) {
            System.err.println("Ошибка настройки: " + e.getMessage());
            System.exit(2);
            return;
        }
        var direct = new DriverManagerConnectionProvider(config);
        var provider = new BoundedConnectionProvider(direct, 8, 5000);   // не более 8 одновременных соединений
        var executor = new RetryExecutor(provider, 3, 1000);              // 3 попытки, паузы 1 и 2 с
        var dao = new ConcertDao(executor);
        var server = new WebServer(dao, new ErrorLab(executor), new TestSuite(provider, dao, config));
        String host = System.getenv().getOrDefault("CONCERT_HOST", "127.0.0.1");
        server.start(host, config.port());
        System.out.println("Сайт запущен: http://" + (host.equals("0.0.0.0") ? "localhost" : host) + ":" + config.port() + "/");
        System.out.println("База данных: " + config);
    }
}
