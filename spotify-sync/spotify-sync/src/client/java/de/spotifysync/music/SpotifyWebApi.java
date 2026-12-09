package de.spotifysync.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * Spotify Web API mit Authorization Code + PKCE (kein Client Secret noetig).
 * Gespeichert wird nur der Refresh-Token, lokal in config/spotifysync_token.json.
 * Redirect-URI (im Spotify Developer Dashboard eintragen): http://127.0.0.1:8888/callback
 */
public final class SpotifyWebApi {
    private static final Logger LOGGER = LoggerFactory.getLogger("spotifysync");
    public static final String REDIRECT_URI = "http://127.0.0.1:8888/callback";
    private static final String SCOPES = "user-read-currently-playing user-read-playback-state";

    public static final class RateLimitedException extends IOException {
        public final int retryAfterSeconds;
        public RateLimitedException(int s) { super("Rate limit, retry in " + s + "s"); this.retryAfterSeconds = s; }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
    private final SecureRandom random = new SecureRandom();
    private final Path tokenFile = FabricLoader.getInstance().getConfigDir().resolve("spotifysync_token.json");

    private volatile String accessToken;
    private volatile String refreshToken;
    private volatile long expiresAtMs;
    private volatile String authMessage = "";
    private HttpServer server;

    public SpotifyWebApi() {
        try {
            if (Files.exists(tokenFile)) {
                JsonObject o = JsonParser.parseString(Files.readString(tokenFile, StandardCharsets.UTF_8)).getAsJsonObject();
                if (o.has("refresh_token")) refreshToken = o.get("refresh_token").getAsString();
            }
        } catch (Exception e) {
            LOGGER.warn("Token-Datei nicht lesbar: {}", e.toString());
        }
    }

    public boolean isAuthorized() { return refreshToken != null; }
    public String authMessage() { return authMessage; }

    public void logout() {
        refreshToken = null;
        accessToken = null;
        try { Files.deleteIfExists(tokenFile); } catch (IOException ignored) { }
    }

    /** Startet den Login: lokaler Callback-Server + Browser. */
    public synchronized void startAuth(String clientId) throws IOException {
        stopServer();
        String verifier = randomString(64);
        String challenge;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (Exception e) {
            throw new IOException(e);
        }
        String state = randomString(16);

        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 8888), 0);
        server.createContext("/callback", ex -> {
            String body;
            try {
                Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
                if (!state.equals(q.get("state")) || q.get("code") == null) {
                    body = "Login fehlgeschlagen oder abgebrochen. Du kannst das Fenster schliessen.";
                    authMessage = "Login abgebrochen";
                } else {
                    exchangeCode(clientId, q.get("code"), verifier);
                    body = "Spotify Sync ist verbunden. Du kannst dieses Fenster schliessen und zu Minecraft zurueckkehren.";
                    authMessage = "Verbunden";
                }
            } catch (Exception e) {
                LOGGER.warn("Token-Austausch fehlgeschlagen: {}", e.toString());
                body = "Fehler beim Login: " + e.getMessage();
                authMessage = "Login-Fehler: " + e.getMessage();
            }
            byte[] bytes = ("<html><body style=\"font-family:sans-serif;background:#111;color:#eee;padding:40px\"><h2>" + body + "</h2></body></html>")
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
            new Thread(() -> { try { Thread.sleep(500); } catch (InterruptedException ignored) { } stopServer(); }, "spotifysync-auth-stop").start();
        });
        server.setExecutor(null);
        server.start();

        // Server nach 3 Minuten automatisch beenden
        Thread t = new Thread(() -> {
            try { Thread.sleep(180_000); } catch (InterruptedException ignored) { }
            stopServer();
        }, "spotifysync-auth-timeout");
        t.setDaemon(true);
        t.start();

        String url = "https://accounts.spotify.com/authorize?response_type=code"
                + "&client_id=" + enc(clientId)
                + "&scope=" + enc(SCOPES)
                + "&redirect_uri=" + enc(REDIRECT_URI)
                + "&code_challenge_method=S256&code_challenge=" + challenge
                + "&state=" + state;
        authMessage = "Warte auf Browser-Login...";
        openBrowser(url);
    }

    private synchronized void stopServer() {
        if (server != null) {
            try { server.stop(0); } catch (Exception ignored) { }
            server = null;
        }
    }

    private void exchangeCode(String clientId, String code, String verifier) throws IOException, InterruptedException {
        Map<String, String> form = new HashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("redirect_uri", REDIRECT_URI);
        form.put("client_id", clientId);
        form.put("code_verifier", verifier);
        applyToken(postForm(form));
    }

    private synchronized void refresh(String clientId) throws IOException, InterruptedException {
        if (refreshToken == null) throw new IOException("Nicht angemeldet");
        Map<String, String> form = new HashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", refreshToken);
        form.put("client_id", clientId);
        applyToken(postForm(form));
    }

    private JsonObject postForm(Map<String, String> form) throws IOException, InterruptedException {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://accounts.spotify.com/api/token"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(sb.toString())).build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() != 200) throw new IOException("Token-Endpoint HTTP " + r.statusCode() + ": " + r.body());
        return JsonParser.parseString(r.body()).getAsJsonObject();
    }

    private void applyToken(JsonObject o) {
        accessToken = o.get("access_token").getAsString();
        int expires = o.has("expires_in") ? o.get("expires_in").getAsInt() : 3600;
        expiresAtMs = System.currentTimeMillis() + (expires - 60) * 1000L;
        if (o.has("refresh_token")) {
            refreshToken = o.get("refresh_token").getAsString();
            try {
                JsonObject out = new JsonObject();
                out.addProperty("refresh_token", refreshToken);
                Files.writeString(tokenFile, out.toString(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                LOGGER.warn("Token konnte nicht gespeichert werden: {}", e.toString());
            }
        }
    }

    /** Fragt den aktuellen Wiedergabestatus ab. Blockiert, darf nie im Render-Thread laufen. */
    public Snapshot poll(String clientId) throws IOException, InterruptedException {
        if (accessToken == null || System.currentTimeMillis() >= expiresAtMs) refresh(clientId);
        HttpResponse<String> r = request();
        if (r.statusCode() == 401) {
            refresh(clientId);
            r = request();
        }
        int code = r.statusCode();
        if (code == 204) return new Snapshot(null, false, 0);
        if (code == 429) {
            int s = r.headers().firstValue("Retry-After").map(Integer::parseInt).orElse(5);
            throw new RateLimitedException(s);
        }
        if (code != 200) throw new IOException("Spotify API HTTP " + code);

        JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
        JsonElement item = o.get("item");
        if (item == null || item.isJsonNull() || !item.isJsonObject()) return new Snapshot(null, false, 0);
        JsonObject it = item.getAsJsonObject();
        String id = it.has("id") && !it.get("id").isJsonNull() ? it.get("id").getAsString() : it.get("name").getAsString();
        String title = it.get("name").getAsString();
        long dur = it.has("duration_ms") ? it.get("duration_ms").getAsLong() : 0;
        StringBuilder artists = new StringBuilder();
        if (it.has("artists") && it.get("artists").isJsonArray()) {
            JsonArray arr = it.getAsJsonArray("artists");
            for (JsonElement a : arr) {
                if (artists.length() > 0) artists.append(", ");
                artists.append(a.getAsJsonObject().get("name").getAsString());
            }
        }
        String album = "";
        if (it.has("album") && it.get("album").isJsonObject()) {
            JsonObject al = it.getAsJsonObject("album");
            if (al.has("name")) album = al.get("name").getAsString();
        }
        boolean playing = o.has("is_playing") && o.get("is_playing").getAsBoolean();
        long progress = o.has("progress_ms") && !o.get("progress_ms").isJsonNull() ? o.get("progress_ms").getAsLong() : 0;
        // Latenz ausgleichen: Zeitstempel der Antwort beruecksichtigen
        if (playing && o.has("timestamp")) {
            long age = System.currentTimeMillis() - o.get("timestamp").getAsLong();
            if (age > 0 && age < 5000) progress += age;
        }
        return new Snapshot(new TrackInfo(id, title, artists.toString(), album, dur), playing, progress);
    }

    private HttpResponse<String> request() throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.spotify.com/v1/me/player/currently-playing"))
                .timeout(Duration.ofSeconds(8))
                .header("Authorization", "Bearer " + accessToken).GET().build();
        return http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String randomString(int len) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~";
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) sb.append(chars.charAt(random.nextInt(chars.length())));
        return sb.toString();
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> m = new HashMap<>();
        if (raw == null) return m;
        for (String p : raw.split("&")) {
            int i = p.indexOf('=');
            if (i > 0) m.put(URLDecoder.decode(p.substring(0, i), StandardCharsets.UTF_8),
                    URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8));
        }
        return m;
    }

    public static void openBrowser(String url) throws IOException {
        String os = System.getProperty("os.name", "").toLowerCase();
        ProcessBuilder pb;
        if (os.contains("win")) pb = new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url);
        else if (os.contains("mac")) pb = new ProcessBuilder("open", url);
        else pb = new ProcessBuilder("xdg-open", url);
        pb.start();
    }
}
