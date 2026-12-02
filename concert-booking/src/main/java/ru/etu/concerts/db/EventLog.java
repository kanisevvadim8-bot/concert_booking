package ru.etu.concerts.db;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Журнал событий модуля (повторы, ошибки). Последние записи показываются на странице «Диагностика». */
public final class EventLog {
    public record Event(String time, String level, String operation, String message, String sqlState, int attempt) { }

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int MAX = 200;
    private static final Deque<Event> EVENTS = new ArrayDeque<>();

    private EventLog() { }

    public static synchronized void add(String level, String operation, String message, String sqlState, int attempt) {
        Event e = new Event(LocalDateTime.now().format(FMT), level, operation, message, sqlState, attempt);
        EVENTS.addFirst(e);
        while (EVENTS.size() > MAX) EVENTS.removeLast();
        System.err.printf("[%s] %-5s %s: %s%s%n", e.time(), level, operation, message,
                sqlState == null ? "" : " (SQLState " + sqlState + ")");
    }

    public static synchronized List<Event> recent(int limit) {
        List<Event> out = new ArrayList<>();
        for (Event e : EVENTS) { if (out.size() >= limit) break; out.add(e); }
        return out;
    }

    public static synchronized void clear() { EVENTS.clear(); }
}
