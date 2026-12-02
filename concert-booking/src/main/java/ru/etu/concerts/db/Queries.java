package ru.etu.concerts.db;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Загружает SQL-запросы из файла queries.sql (в ресурсах), чтобы SQL не смешивался с кодом. */
public final class Queries {
    private static final Map<String, String> SQL = load();

    private Queries() { }

    public static String get(String name) {
        String s = SQL.get(name);
        if (s == null) throw new IllegalArgumentException("Нет запроса: " + name);
        return s;
    }

    private static Map<String, String> load() {
        try (InputStream in = Queries.class.getResourceAsStream("/queries.sql")) {
            if (in == null) throw new IllegalStateException("Не найден ресурс queries.sql");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> map = new HashMap<>();
            String name = null;
            StringBuilder body = new StringBuilder();
            for (String line : text.split("\\R")) {
                if (line.startsWith("-- name:")) {
                    if (name != null) map.put(name, body.toString().trim());
                    name = line.substring(8).trim();
                    body.setLength(0);
                } else if (name != null && !line.startsWith("--")) {
                    body.append(line).append('\n');
                }
            }
            if (name != null) map.put(name, body.toString().trim());
            return map;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
