package ru.etu.concerts.db;

import ru.etu.concerts.db.Models.BookingRequest;
import ru.etu.concerts.db.Models.BookingResult;
import ru.etu.concerts.db.Models.NewClient;
import ru.etu.concerts.db.Models.Seat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Все операции приложения с БД. Используются только параметризованные PreparedStatement;
 * каждая операция выполняется через RetryExecutor (повторы при потере связи, единое исключение).
 */
public class ConcertDao {
    /** Мест в одном ряду зала. В БД это не хранится, поэтому правило задано в приложении. */
    public static final int SEATS_PER_ROW = 20;
    public static final int MAX_SEATS_PER_BOOKING = 6;

    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");
    private static final Pattern PHONE = Pattern.compile("^[+0-9()\\-\\s]{5,20}$");

    private final RetryExecutor exec;
    private final RetryExecutor singleTry;

    public ConcertDao(RetryExecutor exec) {
        this.exec = exec;
        this.singleTry = exec.withMaxAttempts(1);
    }

    // ---------- афиша ----------

    public List<Map<String, Object>> listConcerts() {
        return exec.execute("listConcerts", c -> queryList(c, "concerts.list"));
    }

    public Map<String, Object> concertDetails(int id) {
        return exec.execute("concertDetails", c -> {
            List<Map<String, Object>> one = queryList(c, "concerts.one", id);
            if (one.isEmpty()) throw DataAccessException.notFound("Концерт не найден");
            Map<String, Object> result = new LinkedHashMap<>(one.get(0));
            result.put("seats_per_row", SEATS_PER_ROW);
            result.put("categories", queryList(c, "categories.byConcert", id));
            result.put("occupied", queryList(c, "seats.byConcert", id));
            return result;
        });
    }

    // ---------- клиенты ----------

    public List<Map<String, Object>> searchClients(String q) {
        String query = q == null ? "" : q.trim();
        String pattern = "%" + escapeLike(query) + "%";
        return exec.execute("searchClients", c -> queryList(c, "clients.search", query, pattern, pattern));
    }

    public Map<String, Object> addClient(NewClient in) {
        String name = in.fullName() == null ? "" : in.fullName().trim();
        String email = in.email() == null ? "" : in.email().trim();
        String phone = in.phone() == null || in.phone().isBlank() ? null : in.phone().trim();
        if (name.length() < 2 || name.length() > 100) throw DataAccessException.validation("ФИО: от 2 до 100 символов");
        if (email.length() > 100 || !EMAIL.matcher(email).matches()) throw DataAccessException.validation("Некорректный e-mail");
        if (phone != null && !PHONE.matcher(phone).matches()) throw DataAccessException.validation("Телефон: от 5 до 20 символов (цифры, +, -, скобки)");
        try {
            return exec.execute("addClient", c -> {
                try (PreparedStatement ps = c.prepareStatement(Queries.get("clients.insert"))) {
                    ps.setString(1, name);
                    ps.setString(2, email);
                    ps.setString(3, phone);
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id_client", rs.getLong(1));
                        m.put("full_name", name);
                        m.put("email", email);
                        m.put("phone", phone);
                        return m;
                    }
                }
            });
        } catch (DataAccessException e) {
            if (e.kind() == ErrorKind.INTEGRITY_DUPLICATE) throw e.withMessage("Клиент с таким e-mail уже существует");
            throw e;
        }
    }

    public List<Map<String, Object>> clientTickets(int clientId) {
        return exec.execute("clientTickets", c -> queryList(c, "clients.tickets", clientId));
    }

    // ---------- брони ----------

    public List<Map<String, Object>> listBookings(String status, String q) {
        String st = status == null ? "" : status.trim();
        if (!st.isEmpty() && !Set.of("new", "paid", "cancelled").contains(st)) throw DataAccessException.validation("Неизвестный статус брони");
        String query = q == null ? "" : q.trim();
        String pattern = "%" + escapeLike(query) + "%";
        return exec.execute("listBookings", c -> {
            List<Map<String, Object>> rows = queryList(c, "bookings.list", st, st, query, pattern, pattern);
            if (rows.isEmpty()) return rows;
            StringBuilder in = new StringBuilder();
            for (int i = 0; i < rows.size(); i++) in.append(i == 0 ? "?" : ",?");
            Map<Long, List<Map<String, Object>>> byBooking = new LinkedHashMap<>();
            try (PreparedStatement ps = c.prepareStatement(Queries.get("bookings.seats").replace("%IN%", in))) {
                for (int i = 0; i < rows.size(); i++) ps.setLong(i + 1, ((Number) rows.get(i).get("id_booking")).longValue());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        byBooking.computeIfAbsent(rs.getLong("id_booking"), k -> new ArrayList<>()).add(Models.row(rs));
                    }
                }
            }
            for (Map<String, Object> r : rows) {
                r.put("seats", byBooking.getOrDefault(((Number) r.get("id_booking")).longValue(), List.of()));
            }
            return rows;
        });
    }

    /**
     * Бронирование одной транзакцией: проверка категории → процедура book_ticket (бронь + первое место)
     * → остальные места → commit. При любой ошибке rollback: брони без билета не бывает.
     */
    public BookingResult bookTicket(BookingRequest req) {
        List<Seat> seats = req.seats();
        if (seats == null || seats.isEmpty()) throw DataAccessException.validation("Выберите хотя бы одно место");
        if (seats.size() > MAX_SEATS_PER_BOOKING) throw DataAccessException.validation("В одной брони не больше " + MAX_SEATS_PER_BOOKING + " мест");
        Set<Seat> uniq = new HashSet<>(seats);
        if (uniq.size() != seats.size()) throw DataAccessException.validation("Место выбрано дважды");
        for (Seat s : seats) {
            if (s.row() < 1 || s.seat() < 1 || s.seat() > SEATS_PER_ROW) throw DataAccessException.validation("Некорректный ряд или место");
        }
        try {
            return exec.execute("bookTicket", c -> {
                c.setAutoCommit(false);
                try {
                    // D-01: категория обязана относиться к выбранному концерту
                    int seatsTotal;
                    BigDecimal price;
                    try (PreparedStatement ps = c.prepareStatement(Queries.get("category.byId"))) {
                        ps.setInt(1, req.categoryId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) throw DataAccessException.notFound("Категория мест не найдена");
                            if (rs.getInt("id_concert") != req.concertId())
                                throw DataAccessException.business("Категория мест не относится к выбранному концерту");
                            seatsTotal = rs.getInt("seats_total");
                            price = rs.getBigDecimal("price");
                        }
                    }
                    for (Seat s : seats) {
                        if ((s.row() - 1) * SEATS_PER_ROW + s.seat() > seatsTotal)
                            throw DataAccessException.validation("Место ряд " + s.row() + ", место " + s.seat() + " выходит за вместимость категории");
                    }
                    Seat first = seats.get(0);
                    try (PreparedStatement ps = c.prepareStatement(Queries.get("booking.create"))) {
                        ps.setInt(1, req.clientId());
                        ps.setInt(2, req.concertId());
                        ps.setInt(3, req.categoryId());
                        ps.setInt(4, first.row());
                        ps.setInt(5, first.seat());
                        ps.execute();
                    }
                    int bookingId;
                    try (PreparedStatement ps = c.prepareStatement(Queries.get("booking.byTicket"))) {
                        ps.setInt(1, req.categoryId());
                        ps.setInt(2, first.row());
                        ps.setInt(3, first.seat());
                        try (ResultSet rs = ps.executeQuery()) { rs.next(); bookingId = rs.getInt(1); }
                    }
                    for (Seat s : seats.subList(1, seats.size())) {
                        try (PreparedStatement ps = c.prepareStatement(Queries.get("ticket.insert"))) {
                            ps.setInt(1, bookingId);
                            ps.setInt(2, req.categoryId());
                            ps.setInt(3, s.row());
                            ps.setInt(4, s.seat());
                            ps.executeUpdate();
                        }
                    }
                    c.commit();
                    return new BookingResult(bookingId, seats.size(), price.multiply(BigDecimal.valueOf(seats.size())));
                } catch (SQLException | RuntimeException e) {
                    rollbackQuietly(c);
                    throw e;
                }
            });
        } catch (DataAccessException e) {
            if (e.kind() == ErrorKind.INTEGRITY_DUPLICATE) throw e.withMessage("Одно из выбранных мест уже занято");
            if (e.kind() == ErrorKind.INTEGRITY_FOREIGN_KEY) throw e.withMessage("Клиент или концерт не найден");
            throw e;
        }
    }

    /** Оплата: сумма всегда равна стоимости билетов брони, оплатить можно только бронь в статусе new (D-02). */
    public Map<String, Object> payBooking(int bookingId) {
        return exec.execute("payBooking", c -> {
            c.setAutoCommit(false);
            try {
                String status = lockStatus(c, bookingId);
                if (!"new".equals(status)) throw DataAccessException.business("Оплатить можно только бронь в статусе new (сейчас: " + status + ")");
                BigDecimal amount;
                int tickets;
                try (PreparedStatement ps = c.prepareStatement(Queries.get("booking.amount"))) {
                    ps.setInt(1, bookingId);
                    try (ResultSet rs = ps.executeQuery()) { rs.next(); amount = rs.getBigDecimal("amount"); tickets = rs.getInt("tickets"); }
                }
                if (tickets == 0 || amount.signum() <= 0) throw DataAccessException.business("В брони нет билетов, оплачивать нечего");
                try (PreparedStatement ps = c.prepareStatement(Queries.get("payment.insert"))) {
                    ps.setInt(1, bookingId);
                    ps.setBigDecimal(2, amount);
                    ps.executeUpdate();            // триггер trg_payment_after_insert переведёт бронь в paid
                }
                String after;
                try (PreparedStatement ps = c.prepareStatement(Queries.get("booking.status"))) {
                    ps.setInt(1, bookingId);
                    try (ResultSet rs = ps.executeQuery()) { rs.next(); after = rs.getString(1); }
                }
                c.commit();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id_booking", bookingId);
                m.put("amount", amount);
                m.put("status", after);
                return m;
            } catch (SQLException | RuntimeException e) {
                rollbackQuietly(c);
                throw e;
            }
        });
    }

    public Map<String, Object> cancelBooking(int bookingId) {
        return exec.execute("cancelBooking", c -> {
            c.setAutoCommit(false);
            try {
                String status = lockStatus(c, bookingId);
                if (!"new".equals(status)) throw DataAccessException.business("Отменить можно только неоплаченную бронь (сейчас: " + status + ")");
                try (PreparedStatement ps = c.prepareStatement(Queries.get("booking.cancel"))) {
                    ps.setInt(1, bookingId);
                    ps.executeUpdate();
                }
                c.commit();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id_booking", bookingId);
                m.put("status", "cancelled");
                return m;
            } catch (SQLException | RuntimeException e) {
                rollbackQuietly(c);
                throw e;
            }
        });
    }

    // ---------- отчёт ----------

    public Map<String, Object> revenueReport() {
        return exec.execute("revenueReport", c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("concerts", queryList(c, "report.revenue"));
            m.put("payments", queryList(c, "report.payments").get(0));
            m.put("statuses", queryList(c, "report.statuses"));
            return m;
        });
    }

    // ---------- диагностика ----------

    /** Проверка связи: одна попытка, без повторов, с измерением задержки. */
    public Map<String, Object> dbInfo() {
        long t0 = System.nanoTime();
        Map<String, Object> m = new LinkedHashMap<>(singleTry.execute("dbInfo", c -> queryList(c, "db.info").get(0)));
        m.put("latency_ms", (System.nanoTime() - t0) / 1_000_000);
        return m;
    }

    // ---------- вспомогательные ----------

    private static String lockStatus(Connection c, int bookingId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(Queries.get("booking.lock"))) {
            ps.setInt(1, bookingId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw DataAccessException.notFound("Бронь не найдена");
                return rs.getString(1);
            }
        }
    }

    static List<Map<String, Object>> queryList(Connection c, String name, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(Queries.get(name))) {
            for (int i = 0; i < params.length; i++) ps.setObject(i + 1, params[i]);
            try (ResultSet rs = ps.executeQuery()) {
                List<Map<String, Object>> out = new ArrayList<>();
                while (rs.next()) out.add(Models.row(rs));
                return out;
            }
        }
    }

    static void rollbackQuietly(Connection c) {
        try { c.rollback(); } catch (SQLException ignored) { /* соединение уже потеряно: сервер сам откатит транзакцию */ }
    }

    /** Экранирует служебные символы LIKE, чтобы поиск «100%» не превращался в маску. */
    static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
