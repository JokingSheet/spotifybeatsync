package de.spotifysync;

/** Laufzeit-Schalter, die nicht in der Config gespeichert werden. */
public final class RuntimeFlags {
    /** F11: Alle visuellen Effekte aus (Partikel, Lyrics, Kamera-Wackeln, Blitze). */
    public static volatile boolean effectsDisabled = false;

    private RuntimeFlags() {}
}
