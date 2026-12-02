package ru.etu.concerts.db;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Входные данные операций и преобразование строк результата в Map для JSON. */
public final class Models {
    private Models() { }

    public record NewClient(String fullName, String email, String phone) { }
    public record Seat(int row, int seat) { }
    public record BookingRequest(int clientId, int concertId, int categoryId, List<Seat> seats) { }
    public record BookingResult(int bookingId, int tickets, BigDecimal amount) { }

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    /** Текущая строка ResultSet → Map (имена столбцов как в запросе, значения пригодны для JSON). */
    public static Map<String, Object> row(ResultSet rs) throws SQLException {
        ResultSetMetaData md = rs.getMetaData();
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 1; i <= md.getColumnCount(); i++) {
            Object v = rs.getObject(i);
            if (v instanceof Timestamp ts) v = ts.toLocalDateTime().format(TS);
            else if (v instanceof Long || v instanceof Integer || v instanceof Short) v = ((Number) v).longValue();
            else if (v instanceof BigDecimal bd) v = bd;
            m.put(md.getColumnLabel(i).toLowerCase(), v);
        }
        return m;
    }
}
