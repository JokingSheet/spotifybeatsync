package de.spotifysync.effects;

/** Gemeinsamer, threadsicherer Zustand, den die eigenen Partikel pro Tick lesen (Beat-Puls, Lautstaerke). */
public final class BeatBus {
    /** 0..1, springt bei jedem Beat auf die Beat-Staerke und klingt ab. */
    public static volatile float pulse;
    /** 0..1, geglaettete Lautstaerke. */
    public static volatile float level;

    private BeatBus() {}
}
