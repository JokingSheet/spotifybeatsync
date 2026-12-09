package de.spotifysync.music;

import java.util.List;

/** Thread-sicherer Zustand, geschrieben von Hintergrund-Threads, gelesen vom Client-Thread. */
public final class MusicState {
    public volatile TrackInfo track;
    public volatile boolean playing;
    public volatile String status = "Nicht verbunden";
    public volatile String source = "-";
    public volatile List<LyricLine> lyrics = List.of();
    public volatile long[] chorusStarts = new long[0];
    public volatile String lyricsStatus = "-";
    public volatile java.util.List<String> tags = java.util.List.of();
    public volatile long tagsVersion;   // wird bei jeder Tag-Aktualisierung erhoeht

    private volatile long basePos;
    private volatile long baseNanos = System.nanoTime();

    public void setPosition(long posMs, boolean isPlaying) {
        this.basePos = Math.max(0, posMs);
        this.baseNanos = System.nanoTime();
        this.playing = isPlaying;
    }

    /** Interpolierte Wiedergabeposition in ms. */
    public long positionMs() {
        long p = basePos;
        if (playing) p += (System.nanoTime() - baseNanos) / 1_000_000L;
        TrackInfo t = track;
        if (t != null && t.durationMs() > 0) p = Math.min(p, t.durationMs());
        return p;
    }
}
