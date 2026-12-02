package ru.etu.concerts.db;

import java.sql.SQLException;

/** Единое исключение модуля доступа к БД. Пользователю показывается только {@link #getMessage()}. */
public class DataAccessException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final ErrorKind kind;
    private final String sqlState;
    private final int attempts;

    public DataAccessException(ErrorKind kind, SQLException cause, int attempts) {
        super(kind.defaultMessage(), cause);
        this.kind = kind;
        this.sqlState = cause == null ? null : cause.getSQLState();
        this.attempts = attempts;
    }

    /** Ошибка бизнес-логики или валидации (до обращения к БД либо по результату проверки). */
    public DataAccessException(ErrorKind kind, String message) {
        super(message);
        this.kind = kind;
        this.sqlState = null;
        this.attempts = 0;
    }

    private DataAccessException(DataAccessException base, String message) {
        super(message, base.getCause());
        this.kind = base.kind;
        this.sqlState = base.sqlState;
        this.attempts = base.attempts;
    }

    /** Копия исключения с более точным сообщением для пользователя. */
    public DataAccessException withMessage(String message) { return new DataAccessException(this, message); }

    public ErrorKind kind() { return kind; }
    public String sqlState() { return sqlState; }
    public int attempts() { return attempts; }
    public boolean isTransient() { return kind.isTransient(); }

    public static DataAccessException validation(String message) { return new DataAccessException(ErrorKind.VALIDATION, message); }
    public static DataAccessException business(String message) { return new DataAccessException(ErrorKind.BUSINESS, message); }
    public static DataAccessException notFound(String message) { return new DataAccessException(ErrorKind.NOT_FOUND, message); }
}
