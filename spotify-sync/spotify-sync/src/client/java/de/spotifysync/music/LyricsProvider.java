package de.spotifysync.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Holt synchronisierte Lyrics (LRC) von LRCLIB (https://lrclib.net), einer offenen Community-API.
 * Es wird nichts gescrapt. Gibt es keine Lyrics, bleibt die Liste leer.
 */
public final class LyricsProvider {
    private static final Pattern LINE = Pattern.compile("^((?:\\[\\d+:\\d+(?:[.:]\\d+)?\\])+)\\s*(.*)$");
    private static final Pattern STAMP = Pattern.compile("\\[(\\d+):(\\d+)(?:[.:](\\d+))?\\]");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();

    public List<LyricLine> fetch(TrackInfo t) throws IOException, InterruptedException {
        StringBuilder url = new StringBuilder("https://lrclib.net/api/get?track_name=").append(enc(t.title()))
                .append("&artist_name=").append(enc(t.artist()));
        if (t.album() != null && !t.album().isBlank()) url.append("&album_name=").append(enc(t.album()));
        if (t.durationMs() > 0) url.append("&duration=").append(Math.round(t.durationMs() / 1000.0));

        HttpResponse<String> r = get(url.toString());
        if (r.statusCode() == 200) {
            JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
            String lrc = str(o, "syncedLyrics");
            if (lrc != null) return parseLrc(lrc);
        }
        // Fallback: Suche
        String sUrl = "https://lrclib.net/api/search?track_name=" + enc(t.title()) + "&artist_name=" + enc(t.artist());
        HttpResponse<String> s = get(sUrl);
        if (s.statusCode() == 200) {
            JsonArray arr = JsonParser.parseString(s.body()).getAsJsonArray();
            for (JsonElement e : arr) {
                String lrc = str(e.getAsJsonObject(), "syncedLyrics");
                if (lrc != null) return parseLrc(lrc);
            }
        }
        return List.of();
    }

    private HttpResponse<String> get(String url) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
                .header("User-Agent", "SpotifySyncMod/1.0 (Minecraft Fabric mod)").GET().build();
        return http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) return null;
        String s = e.getAsString();
        return s.isBlank() ? null : s;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    public static List<LyricLine> parseLrc(String lrc) {
        List<LyricLine> out = new ArrayList<>();
        for (String raw : lrc.split("\\R")) {
            Matcher m = LINE.matcher(raw.trim());
            if (!m.matches()) continue;
            String text = m.group(2).trim();
            if (text.isEmpty()) continue;
            Matcher st = STAMP.matcher(m.group(1));
            while (st.find()) {
                long min = Long.parseLong(st.group(1));
                long sec = Long.parseLong(st.group(2));
                long frac = 0;
                if (st.group(3) != null) {
                    String f = st.group(3);
                    if (f.length() > 3) f = f.substring(0, 3);
                    frac = Long.parseLong(f);
                    if (f.length() == 2) frac *= 10;
                    else if (f.length() == 1) frac *= 100;
                }
                out.add(new LyricLine(min * 60_000 + sec * 1000 + frac, text));
            }
        }
        out.sort((a, b) -> Long.compare(a.timeMs(), b.timeMs()));
        return out;
    }

    /**
     * Erkennt Chorus-Beginn anhand wiederholter Zeilen: Der erste Eintrag eines Blocks aus
     * mindestens zwei aufeinanderfolgenden, im Song mehrfach vorkommenden Zeilen.
     */
    public static long[] computeChorusStarts(List<LyricLine> lines) {
        int n = lines.size();
        if (n < 6) return new long[0];
        Map<String, Integer> count = new HashMap<>();
        String[] norm = new String[n];
        for (int i = 0; i < n; i++) {
            norm[i] = lines.get(i).text().toLowerCase().replaceAll("[^\\p{L}\\p{N}]", "");
            count.merge(norm[i], 1, Integer::sum);
        }
        boolean[] rep = new boolean[n];
        for (int i = 0; i < n; i++) rep[i] = norm[i].length() >= 6 && count.get(norm[i]) >= 2;
        List<Long> starts = new ArrayList<>();
        long last = -100_000;
        for (int i = 0; i < n - 1; i++) {
            if (rep[i] && rep[i + 1] && (i == 0 || !rep[i - 1])) {
                long t = lines.get(i).timeMs();
                if (t - last >= 10_000) {
                    starts.add(t);
                    last = t;
                }
            }
        }
        long[] arr = new long[starts.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = starts.get(i);
        return arr;
    }
}
