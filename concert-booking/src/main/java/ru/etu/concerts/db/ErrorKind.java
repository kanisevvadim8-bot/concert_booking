package ru.etu.concerts.db;

/** Тип ошибки модуля доступа к БД: признак «временная», HTTP-код и сообщение пользователю. */
public enum ErrorKind {
    SYNTAX(false, 500, "Внутренняя ошибка запроса к базе данных"),
    INTEGRITY_DUPLICATE(false, 409, "Запись с такими данными уже существует"),
    INTEGRITY_FOREIGN_KEY(false, 409, "Связанная запись не найдена или на неё есть ссылки"),
    INTEGRITY_NOT_NULL(false, 400, "Не заполнено обязательное поле"),
    INTEGRITY_CHECK(false, 400, "Значение не проходит проверку ограничений базы данных"),
    DATA_TOO_LONG(false, 400, "Значение слишком длинное"),
    CONNECTION(true, 503, "Нет связи с сервером БД"),
    CONCURRENCY(true, 409, "Конфликт одновременного доступа, повторите действие"),
    TIMEOUT(false, 504, "Превышено время ожидания базы данных"),
    PERMISSION(false, 403, "Недостаточно прав у роли базы данных"),
    POOL_EXHAUSTED(false, 503, "Слишком много одновременных обращений к БД, повторите позже"),
    VALIDATION(false, 400, "Некорректные данные"),
    NOT_FOUND(false, 404, "Запись не найдена"),
    BUSINESS(false, 409, "Операция не разрешена правилами системы"),
    UNKNOWN(false, 500, "Непредвиденная ошибка базы данных");

    private final boolean transientError;
    private final int httpStatus;
    private final String defaultMessage;

    ErrorKind(boolean transientError, int httpStatus, String defaultMessage) {
        this.transientError = transientError;
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    /** Временная ошибка: операцию имеет смысл повторить. */
    public boolean isTransient() { return transientError; }
    public int httpStatus() { return httpStatus; }
    public String defaultMessage() { return defaultMessage; }
}
