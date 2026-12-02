package ru.etu.concerts.web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import ru.etu.concerts.db.ConcertDao;
import ru.etu.concerts.db.DataAccessException;
import ru.etu.concerts.db.ErrorKind;
import ru.etu.concerts.db.ErrorLab;
import ru.etu.concerts.db.EventLog;
import ru.etu.concerts.db.Models.BookingRequest;
import ru.etu.concerts.db.Models.NewClient;
import ru.etu.concerts.db.Models.Seat;
import ru.etu.concerts.db.TestSuite;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** HTTP-слой: REST API (JSON) и статические файлы сайта. Встроенный сервер JDK, без фреймворков. */
public class WebServer {
    private static final int MAX_BODY = 64 * 1024;

    @FunctionalInterface
    private interface Handler { Object handle(Matcher path, Map<String, String> query, Map<String, Object> body) throws Exception; }

    private record Route(String method, Pattern pattern, Handler handler) { }

    private final ConcertDao dao;
    private final ErrorLab lab;
    private final TestSuite tests;
    private final List<Route> routes = new ArrayList<>();
    private HttpServer server;
    /** Разрешить запросы со страницы, открытой как файл (Origin: null). Включается переменной CONCERT_ALLOW_FILE_ORIGIN=1. */
    private final boolean allowFileOrigin = "1".equals(System.getenv("CONCERT_ALLOW_FILE_ORIGIN"));

    public WebServer(ConcertDao dao, ErrorLab lab, TestSuite tests) {
        this.dao = dao;
        this.lab = lab;
        this.tests = tests;
        registerRoutes();
    }

    public void start(String host, int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(host, port), 0);
        server.createContext("/api/", this::handleApi);
        server.createContext("/", this::handleStatic);
        server.setExecutor(Executors.newFixedThreadPool(16));
        server.start();
    }

    public void stop() { if (server != null) server.stop(0); }

    // ---------- маршруты ----------

    private void registerRoutes() {
        get("/api/health", (p, q, b) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            try {
                m.put("ok", true);
                m.put("db", dao.dbInfo());
            } catch (DataAccessException e) {
                m.put("ok", false);
                m.put("error", errorBody(e).get("error"));
            }
            return m;
        });
        get("/api/concerts", (p, q, b) -> dao.listConcerts());
        get("/api/concerts/(\\d+)", (p, q, b) -> dao.concertDetails(Integer.parseInt(p.group(1))));
        get("/api/clients", (p, q, b) -> dao.searchClients(q.get("q")));
        post("/api/clients", (p, q, b) -> dao.addClient(new NewClient(str(b, "fullName"), str(b, "email"), str(b, "phone"))));
        get("/api/clients/(\\d+)/tickets", (p, q, b) -> dao.clientTickets(Integer.parseInt(p.group(1))));
        get("/api/bookings", (p, q, b) -> dao.listBookings(q.get("status"), q.get("q")));
        post("/api/bookings", (p, q, b) -> {
            List<Seat> seats = new ArrayList<>();
            Object raw = b.get("seats");
            if (raw instanceof List<?> l) {
                for (Object o : l) {
                    if (o instanceof Map<?, ?> m) seats.add(new Seat(intOf(m.get("row")), intOf(m.get("seat"))));
                }
            }
            return dao.bookTicket(new BookingRequest(intOf(b.get("clientId")), intOf(b.get("concertId")), intOf(b.get("categoryId")), seats));
        });
        post("/api/bookings/(\\d+)/pay", (p, q, b) -> dao.payBooking(Integer.parseInt(p.group(1))));
        post("/api/bookings/(\\d+)/cancel", (p, q, b) -> dao.cancelBooking(Integer.parseInt(p.group(1))));
        get("/api/report/revenue", (p, q, b) -> dao.revenueReport());
        get("/api/diagnostics/events", (p, q, b) -> EventLog.recent(100));
        post("/api/diagnostics/events/clear", (p, q, b) -> { EventLog.clear(); return Map.of("ok", true); });
        get("/api/diagnostics/lab", (p, q, b) -> lab.list());
        post("/api/diagnostics/lab/(E\\d+)", (p, q, b) -> lab.run(p.group(1)));
        post("/api/diagnostics/tests/(functional|resilience)", (p, q, b) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("privileged", false);
            List<TestSuite.TestResult> res = tests.run(p.group(1));
            m.put("privileged", tests.isPrivileged());
            m.put("results", res);
            return m;
        });
    }

    private void get(String re, Handler h) { routes.add(new Route("GET", Pattern.compile(re), h)); }
    private void post(String re, Handler h) { routes.add(new Route("POST", Pattern.compile(re), h)); }

    // ---------- обработка API ----------

    private void handleApi(HttpExchange ex) throws IOException {
        if (allowFileOrigin && "null".equals(ex.getRequestHeaders().getFirst("Origin"))) {
            Headers rh = ex.getResponseHeaders();
            rh.set("Access-Control-Allow-Origin", "null");
            rh.set("Access-Control-Allow-Headers", "Content-Type, X-Requested-With");
            rh.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
            if (ex.getRequestMethod().equals("OPTIONS")) { ex.sendResponseHeaders(204, -1); ex.close(); return; }
        }
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            Route match = null;
            Matcher matcher = null;
            boolean pathKnown = false;
            for (Route r : routes) {
                Matcher m = r.pattern().matcher(path);
                if (m.matches()) {
                    pathKnown = true;
                    if (r.method().equals(method)) { match = r; matcher = m; break; }
                }
            }
            if (match == null) {
                send(ex, pathKnown ? 405 : 404, errorBody(ErrorKind.NOT_FOUND, pathKnown ? "Метод не поддерживается" : "Адрес не найден"));
                return;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            if (method.equals("POST")) {
                // защита от CSRF: такой заголовок нельзя отправить с чужого сайта без CORS-разрешения
                if (!"concert-site".equals(ex.getRequestHeaders().getFirst("X-Requested-With"))) {
                    send(ex, 403, errorBody(ErrorKind.PERMISSION, "Запрос отклонён: нет заголовка X-Requested-With"));
                    return;
                }
                String raw = readBody(ex);
                if (!raw.isBlank()) body = Json.parseObject(raw);
            }
            Object result = match.handler().handle(matcher, parseQuery(ex.getRequestURI().getRawQuery()), body);
            send(ex, 200, result);
        } catch (DataAccessException e) {
            send(ex, e.kind().httpStatus(), errorBody(e));
        } catch (Json.ParseException | NumberFormatException e) {
            send(ex, 400, errorBody(ErrorKind.VALIDATION, "Некорректный запрос"));
        } catch (Exception e) {
            // подробности — только в журнал сервера, пользователю — общее сообщение (CWE-209)
            EventLog.add("ERROR", "http", e.getClass().getSimpleName() + ": " + e.getMessage(), null, 0);
            send(ex, 500, errorBody(ErrorKind.UNKNOWN, "Внутренняя ошибка сервера"));
        }
    }

    private static Map<String, Object> errorBody(DataAccessException e) {
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("kind", e.kind().name());
        err.put("sqlState", e.sqlState());
        err.put("message", e.getMessage());
        err.put("transient", e.isTransient());
        err.put("attempts", e.attempts());
        return Map.of("error", err);
    }

    private static Map<String, Object> errorBody(ErrorKind kind, String message) {
        return errorBody(new DataAccessException(kind, message));
    }

    // ---------- статические файлы ----------

    private void handleStatic(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        if (!ex.getRequestMethod().equals("GET")) { send(ex, 405, errorBody(ErrorKind.NOT_FOUND, "Метод не поддерживается")); return; }
        if (path.equals("/")) path = "/index.html";
        if (path.contains("..") || path.contains("\\")) { send(ex, 400, errorBody(ErrorKind.VALIDATION, "Некорректный путь")); return; }
        try (InputStream in = WebServer.class.getResourceAsStream("/web" + path)) {
            if (in == null) { send(ex, 404, errorBody(ErrorKind.NOT_FOUND, "Файл не найден")); return; }
            byte[] data = in.readAllBytes();
            Headers h = ex.getResponseHeaders();
            h.set("Content-Type", contentType(path));
            h.set("Cache-Control", "no-cache");
            securityHeaders(h);
            ex.sendResponseHeaders(200, data.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(data); }
        }
    }

    private static String contentType(String path) {
        if (path.endsWith(".html")) return "text/html; charset=utf-8";
        if (path.endsWith(".css")) return "text/css; charset=utf-8";
        if (path.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (path.endsWith(".woff")) return "font/woff";
        if (path.endsWith(".svg")) return "image/svg+xml";
        if (path.endsWith(".png")) return "image/png";
        return "application/octet-stream";
    }

    private static void securityHeaders(Headers h) {
        h.set("X-Content-Type-Options", "nosniff");
        h.set("X-Frame-Options", "DENY");
        h.set("Referrer-Policy", "no-referrer");
        h.set("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self'");
    }

    // ---------- вспомогательные ----------

    private static void send(HttpExchange ex, int status, Object body) throws IOException {
        byte[] data = Json.write(body).getBytes(StandardCharsets.UTF_8);
        Headers h = ex.getResponseHeaders();
        h.set("Content-Type", "application/json; charset=utf-8");
        h.set("Cache-Control", "no-store");
        securityHeaders(h);
        ex.sendResponseHeaders(status, data.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(data); }
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            byte[] data = in.readNBytes(MAX_BODY + 1);
            if (data.length > MAX_BODY) throw new Json.ParseException("Слишком большое тело запроса");
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> m = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return m;
        for (String part : raw.split("&")) {
            int i = part.indexOf('=');
            String k = java.net.URLDecoder.decode(i < 0 ? part : part.substring(0, i), StandardCharsets.UTF_8);
            String v = i < 0 ? "" : java.net.URLDecoder.decode(part.substring(i + 1), StandardCharsets.UTF_8);
            m.put(k, v);
        }
        return m;
    }

    private static String str(Map<String, Object> b, String key) {
        Object v = b.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static int intOf(Object v) {
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s) return Integer.parseInt(s.trim());
        throw new NumberFormatException("not a number");
    }
}
