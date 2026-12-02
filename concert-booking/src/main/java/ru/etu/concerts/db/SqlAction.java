package ru.etu.concerts.db;

import java.sql.Connection;
import java.sql.SQLException;

/** Операция над соединением. Выполняется внутри {@link RetryExecutor}. */
@FunctionalInterface
public interface SqlAction<T> {
    T run(Connection connection) throws SQLException;
}
