package ru.etu.concerts.db;

import java.sql.SQLException;

/** Определяет тип ошибки по коду SQLState (https://www.postgresql.org/docs/current/errcodes-appendix.html). */
public final class SqlErrorClassifier {
    private SqlErrorClassifier() { }

    public static ErrorKind classify(SQLException e) {
        String state = e == null ? null : e.getSQLState();
        return classify(state);
    }

    public static ErrorKind classify(String state) {
        if (state == null || state.length() < 2) return ErrorKind.UNKNOWN;
        switch (state) {
            case "23505": return ErrorKind.INTEGRITY_DUPLICATE;
            case "23503": return ErrorKind.INTEGRITY_FOREIGN_KEY;
            case "23502": return ErrorKind.INTEGRITY_NOT_NULL;
            case "23514": return ErrorKind.INTEGRITY_CHECK;
            case "22001": return ErrorKind.DATA_TOO_LONG;
            case "42501": return ErrorKind.PERMISSION;
            case "40001":
            case "40P01": return ErrorKind.CONCURRENCY;
            case "57014":
            case "55P03": return ErrorKind.TIMEOUT;
            case "57P01":
            case "57P02":
            case "57P03": return ErrorKind.CONNECTION;
            default: break;
        }
        String cls = state.substring(0, 2);
        switch (cls) {
            case "08":
            case "53":
            case "58": return ErrorKind.CONNECTION;   // нет связи, нехватка ресурсов сервера
            case "23": return ErrorKind.INTEGRITY_CHECK;
            case "22": return ErrorKind.INTEGRITY_CHECK;
            case "42": return ErrorKind.SYNTAX;       // синтаксис, нет таблицы/столбца
            case "40": return ErrorKind.CONCURRENCY;
            default: return ErrorKind.UNKNOWN;
        }
    }
}
