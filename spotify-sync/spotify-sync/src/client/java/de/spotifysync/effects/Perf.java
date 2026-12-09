package de.spotifysync.effects;

import de.spotifysync.config.ModConfig;

/** Misst die Framerate (vom HUD pro Frame aktualisiert) und liefert den Partikel-Skalierungsfaktor. */
public final class Perf {
    private static volatile float fps = 60f;
    private static long lastFrameNs;
    private static volatile long lastUpdateMs;

    private Perf() {}

    public static void frame() {
        long now = System.nanoTime();
        if (lastFrameNs != 0) {
            float inst = 1e9f / Math.max(1, now - lastFrameNs);
            fps += (inst - fps) * 0.05f;
        }
        lastFrameNs = now;
        lastUpdateMs = System.currentTimeMillis();
    }

    public static float fps() {
        if (System.currentTimeMillis() - lastUpdateMs > 1500) return 60f;
        return fps;
    }

    /** 1.0 = volle Qualitaet, kleiner = weniger Partikel. */
    public static float fpsFactor(ModConfig cfg) {
        switch (cfg.fpsMode) {
            case "LOW": return 0.4f;
            case "AUTO": {
                float f = fps();
                if (f >= 55) return 1f;
                if (f >= 40) return 0.7f;
                if (f >= 25) return 0.4f;
                return 0.2f;
            }
            default: return 1f;
        }
    }
}
