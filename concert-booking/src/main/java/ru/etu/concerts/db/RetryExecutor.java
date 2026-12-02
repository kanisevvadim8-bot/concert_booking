package ru.etu.concerts.db;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Выполняет операцию над соединением. Временные ошибки (потеря связи, взаимоблокировка) повторяет
 * до maxAttempts раз с удвоением паузы (1 с, 2 с, ...). Любое SQLException превращается в DataAccessException.
 */
public class RetryExecutor {
    @FunctionalInterface
    public interface Sleeper { void sleep(long millis) throws InterruptedException; }

    private final ConnectionProvider provider;
    private final int maxAttempts;
    private final long baseDelayMillis;
    private final Sleeper sleeper;

    public RetryExecutor(ConnectionProvider provider, int maxAttempts, long baseDelayMillis) {
        this(provider, maxAttempts, baseDelayMillis, Thread::sleep);
    }

    public RetryExecutor(ConnectionProvider provider, int maxAttempts, long baseDelayMillis, Sleeper sleeper) {
        this.provider = provider;
        this.maxAttempts = maxAttempts;
        this.baseDelayMillis = baseDelayMillis;
        this.sleeper = sleeper;
    }

    public RetryExecutor withMaxAttempts(int attempts) {
        return new RetryExecutor(provider, attempts, baseDelayMillis, sleeper);
    }

    public ConnectionProvider provider() { return provider; }

    public <T> T execute(String operation, SqlAction<T> action) {
        int attempt = 1;
        while (true) {
            try (Connection connection = provider.open()) {
                return action.run(connection);
            } catch (DataAccessException e) {
                throw e;                                   // ошибка бизнес-логики: повторять нечего
            } catch (SQLException e) {
                ErrorKind kind = SqlErrorClassifier.classify(e);
                if (kind.isTransient() && attempt < maxAttempts) {
                    long pause = baseDelayMillis << (attempt - 1);
                    EventLog.add("WARN", operation, "попытка " + attempt + " из " + maxAttempts + " не удалась: "
                            + kind + ", пауза " + pause + " мс", e.getSQLState(), attempt);
                    try {
                        sleeper.sleep(pause);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new DataAccessException(kind, e, attempt);
                    }
                    attempt++;
                    continue;
                }
                EventLog.add("ERROR", operation, "операция не выполнена: " + kind + " — " + firstLine(e.getMessage()),
                        e.getSQLState(), attempt);
                throw new DataAccessException(kind, e, attempt);
            }
        }
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int i = s.indexOf('\n');
        return i < 0 ? s : s.substring(0, i);
    }
}
