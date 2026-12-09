package de.spotifysync.music;

import de.spotifysync.config.ModConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Fragt Spotify in einem Hintergrund-Thread ab (nie im Render-Thread) und schreibt das Ergebnis
 * in den MusicState. Reihenfolge: Web API (falls angemeldet) -> lokaler Fallback.
 */
public final class SpotifyService {
    private static final Logger LOGGER = LoggerFactory.getLogger("spotifysync");

    private final MusicState state;
    private final ModConfig cfg = ModConfig.get();
    private final SpotifyWebApi api = new SpotifyWebApi();
    private final FallbackProvider fallback = new FallbackProvider();
    private final LyricsProvider lyricsProvider = new LyricsProvider();
    private final TagProvider tagProvider = new TagProvider();
    private final ScheduledExecutorService poller = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "spotifysync-poll"));
    private final ScheduledExecutorService lyricsExec = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "spotifysync-lyrics"));

    private volatile long backoffUntil;
    private volatile String lastKey = "";
    private volatile boolean lastPlaying;
    private volatile long lyricsRequestId;

    public SpotifyService(MusicState state) { this.state = state; }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    public SpotifyWebApi api() { return api; }

    public void start() {
        poller.scheduleWithFixedDelay(this::pollSafe, 0, 1500, TimeUnit.MILLISECONDS);
    }

    public void stop() {
        poller.shutdownNow();
        lyricsExec.shutdownNow();
    }

    /** Wird vom GUI aufgerufen. */
    public void connect() {
        String id = cfg.spotifyClientId == null ? "" : cfg.spotifyClientId.trim();
        if (id.isEmpty()) {
            state.status = "Bitte zuerst Client-ID eintragen";
            return;
        }
        try {
            api.startAuth(id);
            state.status = "Browser-Login gestartet...";
        } catch (Exception e) {
            LOGGER.warn("Login konnte nicht gestartet werden", e);
            state.status = "Login-Fehler: " + e.getMessage();
        }
    }

    private void pollSafe() {
        try {
            poll();
        } catch (Throwable t) {
            LOGGER.debug("Poll-Fehler", t);
            state.status = "Fehler: " + t.getClass().getSimpleName();
        }
    }

    private void poll() {
        Snapshot snap = null;
        String src = "-";
        String id = cfg.spotifyClientId == null ? "" : cfg.spotifyClientId.trim();
        if (!id.isEmpty() && api.isAuthorized() && System.currentTimeMillis() >= backoffUntil) {
            try {
                snap = api.poll(id);
                src = "Spotify Web API";
            } catch (SpotifyWebApi.RateLimitedException e) {
                backoffUntil = System.currentTimeMillis() + e.retryAfterSeconds * 1000L;
            } catch (Exception e) {
                LOGGER.debug("Web API fehlgeschlagen, nutze Fallback: {}", e.toString());
            }
        }
        if (snap == null) {
            snap = fallback.poll();
            src = "Fallback (lokal)";
        }
        apply(snap, src);
    }

    private void apply(Snapshot snap, String src) {
        state.source = src;
        if (snap == null) {
            state.setPosition(state.positionMs(), false);
            state.status = "Spotify nicht gefunden";
            return;
        }
        if (snap.track() == null) {
            state.setPosition(state.positionMs(), false);
            state.status = "Spotify bereit (pausiert)";
            lastPlaying = false;
            return;
        }
        TrackInfo t = snap.track();
        boolean changed = !t.id().equals(lastKey);
        long pos = snap.positionMs();
        if (pos < 0) {
            // Position unbekannt: lokal weiterzaehlen, bei neuem Song bei 0 starten
            pos = changed ? 0 : state.positionMs();
        }
        if (changed) {
            lastKey = t.id();
            state.track = t;
            state.lyrics = List.of();
            state.chorusStarts = new long[0];
            state.lyricsStatus = "Lade Lyrics...";
            state.tags = List.of();
            state.tagsVersion++;
            loadLyrics(t);
            loadTags(t);
        } else if (snap.track().durationMs() > 0 && state.track != null && state.track.durationMs() == 0) {
            state.track = t;
        }
        state.setPosition(pos, snap.playing());
        lastPlaying = snap.playing();
        state.status = snap.playing() ? "Verbunden - spielt" : "Verbunden - pausiert";
    }

    private void loadTags(TrackInfo t) {
        String key = cfg.lastfmApiKey == null ? "" : cfg.lastfmApiKey.trim();
        if (key.isEmpty()) return;
        long req = lyricsRequestId;
        lyricsExec.execute(() -> {
            try {
                List<String> tags = tagProvider.fetch(key, t);
                if (req != lyricsRequestId) return;
                state.tags = tags;
                state.tagsVersion++;
            } catch (Exception e) {
                LOGGER.debug("Tag-Fehler: {}", e.toString());
            }
        });
    }

    private void loadLyrics(TrackInfo t) {
        long req = ++lyricsRequestId;
        lyricsExec.execute(() -> {
            try {
                List<LyricLine> lines = lyricsProvider.fetch(t);
                if (req != lyricsRequestId) return; // Song wurde inzwischen gewechselt
                state.lyrics = lines;
                state.chorusStarts = LyricsProvider.computeChorusStarts(lines);
                state.lyricsStatus = lines.isEmpty() ? "Keine Lyrics gefunden" : lines.size() + " Zeilen, " + state.chorusStarts.length + " Chorus-Marken";
            } catch (Exception e) {
                if (req == lyricsRequestId) state.lyricsStatus = "Lyrics-Fehler";
                LOGGER.debug("Lyrics-Fehler: {}", e.toString());
            }
        });
    }
}
