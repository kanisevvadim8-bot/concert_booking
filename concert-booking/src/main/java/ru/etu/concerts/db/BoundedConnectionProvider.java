package ru.etu.concerts.db;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Ограничивает число одновременно открытых соединений (защита от «переполнения пула»).
 * Если свободного места нет дольше waitMillis, бросает DataAccessException(POOL_EXHAUSTED).
 */
public class BoundedConnectionProvider implements ConnectionProvider {
    private final ConnectionProvider delegate;
    private final Semaphore permits;
    private final long waitMillis;

    public BoundedConnectionProvider(ConnectionProvider delegate, int maxConnections, long waitMillis) {
        this.delegate = delegate;
        this.permits = new Semaphore(maxConnections, true);
        this.waitMillis = waitMillis;
    }

    public int available() { return permits.availablePermits(); }

    @Override
    public Connection open() throws SQLException {
        try {
            if (!permits.tryAcquire(waitMillis, TimeUnit.MILLISECONDS)) {
                throw new DataAccessException(ErrorKind.POOL_EXHAUSTED,
                        "Превышен лимит одновременных соединений с БД");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SQLException("Ожидание соединения прервано", "08003", e);
        }
        Connection real;
        try {
            real = delegate.open();
        } catch (SQLException | RuntimeException e) {
            permits.release();
            throw e;
        }
        AtomicBoolean released = new AtomicBoolean(false);
        InvocationHandler h = (proxy, method, args) -> {
            if (method.getName().equals("close") && (args == null || args.length == 0)) {
                try { real.close(); } finally { if (released.compareAndSet(false, true)) permits.release(); }
                return null;
            }
            try { return method.invoke(real, args); }
            catch (InvocationTargetException ex) { throw ex.getCause(); }
        };
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class}, h);
    }
}
