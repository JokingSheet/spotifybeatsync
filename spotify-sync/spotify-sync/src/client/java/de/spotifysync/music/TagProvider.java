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
import java.util.List;

/**
 * Optionale Genre-/Stimmungs-Tags ueber die Last.fm-API (https://www.last.fm/api). Braucht einen kostenlosen
 * API-Key des Nutzers; ohne Key wird nichts abgefragt. Es wird nichts gescrapt.
 */
public final class TagProvider {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();

    public List<String> fetch(String apiKey, TrackInfo t) throws IOException, InterruptedException {
        List<String> tags = request(apiKey, "track.gettoptags", "artist", t.artist(), "track", t.title(), t);
        if (tags.isEmpty()) tags = request(apiKey, "artist.gettoptags", "artist", t.artist(), null, null, t);
        return tags;
    }

    private List<String> request(String key, String method, String k1, String v1, String k2, String v2, TrackInfo t)
            throws IOException, InterruptedException {
        StringBuilder url = new StringBuilder("https://ws.audioscrobbler.com/2.0/?method=").append(method)
                .append("&").append(k1).append("=").append(enc(firstArtist(v1)));
        if (k2 != null) url.append("&").append(k2).append("=").append(enc(v2));
        url.append("&autocorrect=1&format=json&api_key=").append(enc(key));
        HttpRequest req = HttpRequest.newBuilder(URI.create(url.toString())).timeout(Duration.ofSeconds(8))
                .header("User-Agent", "SpotifySyncMod/1.0").GET().build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        List<String> out = new ArrayList<>();
        if (r.statusCode() != 200) return out;
        JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
        if (!o.has("toptags") || !o.get("toptags").isJsonObject()) return out;
        JsonObject tt = o.getAsJsonObject("toptags");
        if (!tt.has("tag") || !tt.get("tag").isJsonArray()) return out;
        JsonArray arr = tt.getAsJsonArray("tag");
        for (JsonElement e : arr) {
            JsonObject tag = e.getAsJsonObject();
            int count = tag.has("count") ? tag.get("count").getAsInt() : 0;
            if (count >= 15 && out.size() < 8) out.add(tag.get("name").getAsString());
        }
        return out;
    }

    /** Spotify liefert mehrere Kuenstler mit Komma; fuer Last.fm zaehlt der erste. */
    private static String firstArtist(String artists) {
        int i = artists.indexOf(", ");
        return i > 0 ? artists.substring(0, i) : artists;
    }

    private static String enc(String s) { return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8); }
}
