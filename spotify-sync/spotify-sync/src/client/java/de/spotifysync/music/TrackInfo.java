package de.spotifysync.music;

/** Metadaten des aktuellen Songs. durationMs ist 0, wenn unbekannt. */
public record TrackInfo(String id, String title, String artist, String album, long durationMs) {}
