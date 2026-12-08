import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Serves the browser UI and connects HTTP requests and SSE streams to the chat hub. */
public class WebServer {
    private static final String COOKIE_NAME = "sid";
    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final int MAX_CONTENT_CHARS = 4000;
    private static final int MAX_NAME_CHARS = 32;
    private static final long SESSION_TTL_MILLIS = 24L * 60 * 60 * 1000;
    private static final long HEARTBEAT_MILLIS = 5000;

    private final ChatHub hub;
    private final int requestedPort;
    private final Consumer<String> log;
    private final Map<String, WebSession> sessions = new ConcurrentHashMap<>();
    private final Map<Integer, WebSession> online = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final ScheduledExecutorService housekeeping =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "chatroom-web-housekeeping");
                thread.setDaemon(true);
                return thread;
            });

    private HttpServer server;
    private ExecutorService executor;
    private volatile boolean running;

    public WebServer(ChatHub hub, int port, Consumer<String> log) {
        this.hub = hub;
        this.requestedPort = port;
        this.log = log == null ? message -> { } : log;
    }

    public int getPort() {
        return server == null ? -1 : server.getAddress().getPort();
    }

    /** Binds the HTTP port and starts accepting requests. */
    public void start() throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress(requestedPort), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        http.setExecutor(executor);
        http.createContext("/api/", this::handleApi);
        http.createContext("/", this::handleStatic);
        http.start();
        server = http;
        running = true;
        housekeeping.scheduleWithFixedDelay(this::expireSessions, 10, 10, TimeUnit.MINUTES);
        log.accept("[web] listening on http://localhost:" + getPort() + "/");
    }

    /** Stops the HTTP server and drops all browser sessions. */
    public void stop() {
        running = false;
        HttpServer http = server;
        server = null;
        if (http != null) {
            http.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        housekeeping.shutdownNow();
        sessions.clear();
        online.clear();
    }

    /** Browser users currently online, for the Swing online-user list. */
    public List<ChatHub.OnlineUser> webOnlineUsers() {
        List<ChatHub.OnlineUser> users = new ArrayList<>();
        for (WebSession session : online.values()) {
            users.add(new ChatHub.OnlineUser(session.userId, session.name));
        }
        return users;
    }

    /** Pushes a message to every connected browser and returns the user IDs that received it. */
    public List<Integer> broadcast(Message message) {
        if (online.isEmpty()) {
            return List.of();
        }
        String data = Json.encode(messageJson(message));
        List<Integer> delivered = new ArrayList<>();
        for (WebSession session : online.values()) {
            if (sendEvent(session, "message", data)) {
                delivered.add(session.userId);
            }
        }
        return delivered;
    }

    /** Pushes the current online-user list to every connected browser. */
    public void broadcastPresence() {
        if (online.isEmpty()) {
            return;
        }
        String data = presenceData();
        for (WebSession session : online.values()) {
            sendEvent(session, "presence", data);
        }
    }


    private void handleStatic(HttpExchange exchange) throws IOException {
        try {
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendEmpty(exchange, 405);
                return;
            }
            String path = exchange.getRequestURI().getPath();
            String resource;
            String contentType;
            switch (path) {
                case "/", "/index.html" -> {
                    resource = "/web/index.html";
                    contentType = "text/html; charset=utf-8";
                }
                case "/app.js" -> {
                    resource = "/web/app.js";
                    contentType = "text/javascript; charset=utf-8";
                }
                case "/style.css" -> {
                    resource = "/web/style.css";
                    contentType = "text/css; charset=utf-8";
                }
                case "/favicon.svg" -> {
                    resource = "/web/favicon.svg";
                    contentType = "image/svg+xml";
                }
                case "/favicon.ico" -> {
                    sendEmpty(exchange, 204);
                    return;
                }
                default -> {
                    sendEmpty(exchange, 404);
                    return;
                }
            }
            byte[] data = readResource(resource);
            if (data == null) {
                sendEmpty(exchange, 404);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.getResponseHeaders().set("Cache-Control", "no-cache");
            exchange.sendResponseHeaders(200, data.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(data);
            }
        } finally {
            exchange.close();
        }
    }

    private void handleApi(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            switch (path) {
                case "/api/login" -> handleLogin(exchange);
                case "/api/logout" -> handleLogout(exchange);
                case "/api/me" -> handleMe(exchange);
                case "/api/messages" -> handleMessages(exchange);
                case "/api/search" -> handleSearch(exchange);
                case "/api/users" -> handleUsers(exchange);
                case "/api/stream" -> handleStream(exchange);
                default -> sendError(exchange, 404, "unknown API endpoint");
            }
        } catch (BadRequest e) {
            sendError(exchange, 400, e.getMessage());
        } catch (Exception e) {
            log.accept("[web] " + e);
            sendError(exchange, 500, "internal server error");
        } finally {
            exchange.close();
        }
    }

    private void handleLogin(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST")) {
            return;
        }
        WebSession existing = sessionOf(exchange);
        if (existing != null) {
            sendJson(exchange, 200, sessionJson(existing));
            return;
        }
        Map<String, Object> body = readJsonObject(exchange);
        String requested = stringValue(body, "name");
        requested = requested == null ? "" : requested.trim();
        int userId;
        String name;
        if (requested.startsWith("#")) {
            // "#12345" logs in again with a remembered number
            Integer number = ChatHub.parseUserId(requested.substring(1));
            if (number == null) {
                throw new BadRequest("编号格式应为 #10000 到 #99999");
            }
            ChatHub.ClaimResult claim = hub.claimUserId(number);
            if (claim.status() != ChatHub.ClaimResult.Status.CLAIMED) {
                switch (claim.status()) {
                    case ONLINE -> sendError(exchange, 409, "该编号已在聊天室中，请稍后再试");
                    case NOT_FOUND -> sendError(exchange, 404,
                            "没有找到 #" + number + "，请检查编号后重试");
                    default -> sendError(exchange, 500, "现在无法读取该编号，请稍后再试");
                }
                return;
            }
            userId = number;
            name = claim.name();
        } else {
            if (requested.isEmpty() || requested.length() > MAX_NAME_CHARS) {
                throw new BadRequest("昵称需为 1-" + MAX_NAME_CHARS + " 个字符");
            }
            if (requested.chars().anyMatch(Character::isISOControl)) {
                throw new BadRequest("昵称包含非法字符");
            }
            userId = hub.allocateUserId(requested);
            name = requested;
        }
        WebSession session = new WebSession(newSessionId(), userId, name);
        sessions.put(session.sid, session);
        exchange.getResponseHeaders().add("Set-Cookie",
                COOKIE_NAME + "=" + session.sid + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=86400");
        sendJson(exchange, 200, sessionJson(session));
    }

    private void handleLogout(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST")) {
            return;
        }
        WebSession session = requireSession(exchange);
        if (session == null) {
            return;
        }
        sessions.remove(session.sid);
        synchronized (session) {
            if (session.stream != null) {
                try {
                    session.stream.close();
                } catch (IOException ignored) {
                    // The SSE thread notices the closed stream on its next heartbeat.
                }
                session.stream = null;
            }
        }
        removeOnline(session, true);
        hub.releaseUserId(session.userId);
        exchange.getResponseHeaders().add("Set-Cookie",
                COOKIE_NAME + "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0");
        sendJson(exchange, 200, Map.of("ok", true));
    }

    private void handleMe(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) {
            return;
        }
        WebSession session = requireSession(exchange);
        if (session != null) {
            sendJson(exchange, 200, sessionJson(session));
        }
    }

    private void handleMessages(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        if ("GET".equals(method)) {
            WebSession session = requireSession(exchange);
            if (session == null) {
                return;
            }
            Map<String, String> query = query(exchange);
            int limit = intParam(query, "limit", 100, 1, 500);
            List<Object> messages = new ArrayList<>();
            for (Message message : hub.recentMessages(limit)) {
                messages.add(messageJson(message));
            }
            sendJson(exchange, 200, Map.of("messages", messages));
            return;
        }
        if (!"POST".equals(method)) {
            sendError(exchange, 405, "GET or POST required");
            return;
        }
        WebSession session = requireSession(exchange);
        if (session == null) {
            return;
        }
        Map<String, Object> body = readJsonObject(exchange);
        String content = stringValue(body, "content");
        content = content == null ? "" : content;
        if (content.isBlank()) {
            throw new BadRequest("消息不能为空");
        }
        if (content.length() > MAX_CONTENT_CHARS) {
            throw new BadRequest("消息过长（最多 " + MAX_CONTENT_CHARS + " 字）");
        }
        try {
            hub.broadcastFromWeb(content, session.userId, session.name);
        } catch (Exception e) {
            log.accept("[web] send failed: " + e);
            sendError(exchange, 500, "消息发送失败");
            return;
        }
        sendJson(exchange, 200, Map.of("ok", true));    }

    private void handleSearch(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) {
            return;
        }
        WebSession session = requireSession(exchange);
        if (session == null) {
            return;
        }
        Map<String, String> query = query(exchange);
        String keyword = query.getOrDefault("q", "").trim();
        String sender = query.getOrDefault("sender", "").trim();
        if (keyword.isEmpty() && sender.isEmpty()) {
            throw new BadRequest("请提供关键词或发送者");
        }
        int limit = intParam(query, "limit", 50, 1, 500);
        List<Object> messages = new ArrayList<>();
        for (Message message : hub.searchMessages(keyword, sender, limit)) {
            messages.add(messageJson(message));
        }
        sendJson(exchange, 200, Map.of("messages", messages));
    }

    private void handleUsers(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) {
            return;
        }
        WebSession session = requireSession(exchange);
        if (session == null) {
            return;
        }
        sendJson(exchange, 200, Map.of("users", onlineUsers()));
    }

    /**
     * Opens the Server-Sent Events stream. The handler blocks on the connection and sends a
     * heartbeat every few seconds, which is also how a vanished browser is detected.
     */
    private void handleStream(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendError(exchange, 405, "GET required");
            return;
        }
        WebSession session = requireSession(exchange);
        if (session == null) {
            return;
        }
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.getResponseHeaders().set("X-Accel-Buffering", "no");
        exchange.sendResponseHeaders(200, 0);
        OutputStream out = exchange.getResponseBody();

        synchronized (session) {
            if (session.stream != null) {
                try {
                    session.stream.close();
                } catch (IOException ignored) {
                    // Replaced by this connection.
                }
            }
            session.stream = out;
        }
        boolean joined = online.putIfAbsent(session.userId, session) == null;

        try {
            sendEvent(session, "hello",
                    Json.encode(Map.of("id", session.userId, "name", session.name)));
            sendEvent(session, "presence", presenceData());
            if (joined) {
                try {
                    hub.broadcastSystem(
                            "#" + session.userId + "-" + session.name + " enters... Welcome ~");
                } catch (Exception e) {
                    log.accept("[web] join notice failed: " + e);
                }
                broadcastPresence();
            }
            while (running) {
                Thread.sleep(HEARTBEAT_MILLIS);
                synchronized (session) {
                    if (session.stream != out) {
                        break;
                    }
                    try {
                        out.write(": keep-alive\n\n".getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    } catch (IOException e) {
                        break;
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            boolean stillOwner;
            synchronized (session) {
                stillOwner = session.stream == out || session.stream == null;
                if (session.stream == out) {
                    session.stream = null;
                }
            }
            try {
                out.close();
            } catch (IOException ignored) {
                // Already closed.
            }
            if (stillOwner) {
                removeOnline(session, true);
            }
        }
    }


    private boolean sendEvent(WebSession session, String event, String data) {
        synchronized (session) {
            OutputStream out = session.stream;
            if (out == null) {
                return false;
            }
            try {
                String frame = "event: " + event + "\ndata: " + data + "\n\n";
                out.write(frame.getBytes(StandardCharsets.UTF_8));
                out.flush();
                return true;
            } catch (IOException e) {
                session.stream = null;
                return false;
            }
        }
    }

    private void removeOnline(WebSession session, boolean announce) {
        if (!online.remove(session.userId, session)) {
            return;
        }
        hub.recordUserLogout(session.userId);
        if (announce) {
            try {
                hub.broadcastSystem(
                        "#" + session.userId + "-" + session.name + " exits... Farewell ~");
            } catch (Exception e) {
                log.accept("[web] exit notice failed: " + e);
            }
        }
        broadcastPresence();
    }

    private List<Map<String, Object>> onlineUsers() {
        List<Map<String, Object>> users = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (ChatHub.OnlineUser user : hub.tcpOnlineUsers()) {
            if (seen.add(user.id())) {
                users.add(userJson(user.id(), user.name()));
            }
        }
        for (WebSession session : online.values()) {
            if (seen.add(session.userId)) {
                users.add(userJson(session.userId, session.name));
            }
        }
        users.sort(Comparator.comparingInt(user -> (Integer) user.get("id")));
        return users;
    }

    private String presenceData() {
        return Json.encode(Map.of("users", onlineUsers()));
    }

    private Map<String, Object> userJson(int id, String name) {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("id", id);
        user.put("name", name);
        return user;
    }

    private Map<String, Object> messageJson(Message message) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("msgId", message.msgId);
        json.put("sender", message.sender == null ? "Admin" : message.sender);
        json.put("senderId", message.id);
        json.put("time", message.sendTime == null
                ? System.currentTimeMillis() : message.sendTime.getTime());
        json.put("content", message.content == null ? "" : message.content);
        json.put("system", message.id == 0);
        return json;
    }

    private Map<String, Object> sessionJson(WebSession session) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", session.userId);
        json.put("name", session.name);
        return json;
    }


    private WebSession sessionOf(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Cookie");
        if (header == null) {
            return null;
        }
        for (String part : header.split(";")) {
            int equals = part.indexOf('=');
            if (equals < 0) {
                continue;
            }
            String name = part.substring(0, equals).trim();
            if (!COOKIE_NAME.equals(name)) {
                continue;
            }
            WebSession session = sessions.get(part.substring(equals + 1).trim());
            if (session == null) {
                return null;
            }
            if (System.currentTimeMillis() - session.createdAt > SESSION_TTL_MILLIS) {
                sessions.remove(session.sid);
                return null;
            }
            return session;
        }
        return null;
    }

    private WebSession requireSession(HttpExchange exchange) throws IOException {
        WebSession session = sessionOf(exchange);
        if (session == null) {
            sendError(exchange, 401, "not logged in");
        }
        return session;
    }

    private boolean requireMethod(HttpExchange exchange, String method) throws IOException {
        if (method.equals(exchange.getRequestMethod())) {
            return true;
        }
        sendError(exchange, 405, method + " required");
        return false;
    }

    private Map<String, Object> readJsonObject(HttpExchange exchange) throws IOException {
        byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw new BadRequest("请求体过大");
        }
        if (body.length == 0) {
            return Map.of();
        }
        Object parsed;
        try {
            parsed = Json.decode(new String(body, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw new BadRequest("JSON 格式错误");
        }
        if (!(parsed instanceof Map<?, ?>)) {
            throw new BadRequest("需要 JSON 对象");
        }
        return Json.asObject(parsed);
    }

    private String stringValue(Map<String, Object> object, String key) {
        Object value = object.get(key);
        return value instanceof String text ? text : null;
    }

    private Map<String, String> query(HttpExchange exchange) {
        Map<String, String> parameters = new LinkedHashMap<>();
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null || raw.isEmpty()) {
            return parameters;
        }
        for (String part : raw.split("&")) {
            int equals = part.indexOf('=');
            String name = equals < 0 ? part : part.substring(0, equals);
            String value = equals < 0 ? "" : part.substring(equals + 1);
            parameters.put(URLDecoder.decode(name, StandardCharsets.UTF_8),
                    URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return parameters;
    }

    private static int intParam(Map<String, String> query, String name, int fallback,
            int min, int max) {
        String raw = query.get(name);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(raw.trim())));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private byte[] readResource(String path) {
        try (InputStream in = WebServer.class.getResourceAsStream(path)) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            log.accept("[web] cannot read " + path + ": " + e);
            return null;
        }
    }

    private void sendJson(HttpExchange exchange, int status, Object value) throws IOException {
        byte[] body = Json.encode(value).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private void sendError(HttpExchange exchange, int status, String message) {
        try {
            sendJson(exchange, status, Map.of("error", message));
        } catch (IOException e) {
            // The client disconnected before receiving the error.
        }
    }

    private void sendEmpty(HttpExchange exchange, int status) throws IOException {
        exchange.sendResponseHeaders(status, -1);
    }

    private String newSessionId() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        StringBuilder id = new StringBuilder(32);
        for (byte b : bytes) {
            id.append(Character.forDigit((b >> 4) & 0xF, 16));
            id.append(Character.forDigit(b & 0xF, 16));
        }
        return id.toString();
    }

    private void expireSessions() {
        long now = System.currentTimeMillis();
        for (WebSession session : sessions.values()) {
            if (online.containsKey(session.userId)) {
                continue;
            }
            if (now - session.createdAt > SESSION_TTL_MILLIS) {
                sessions.remove(session.sid);
                hub.releaseUserId(session.userId);
            }
        }
    }

    /** One browser login. The SSE stream is attached when the page opens {@code /api/stream}. */
    private static final class WebSession {
        final String sid;
        final int userId;
        final String name;
        final long createdAt = System.currentTimeMillis();
        volatile OutputStream stream;

        WebSession(String sid, int userId, String name) {
            this.sid = sid;
            this.userId = userId;
            this.name = name;
        }
    }

    private static final class BadRequest extends RuntimeException {
        BadRequest(String message) {
            super(message);
        }
    }
}
