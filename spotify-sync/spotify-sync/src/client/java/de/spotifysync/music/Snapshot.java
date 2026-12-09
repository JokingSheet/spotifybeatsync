package de.spotifysync.music;

/**
 * Ergebnis einer Abfrage. track == null bedeutet: Spotify laeuft, spielt aber nichts.
 * positionMs == -1 bedeutet: Position unbekannt (Fallback-Quellen).
 */
public record Snapshot(TrackInfo track, boolean playing, long positionMs) {}
