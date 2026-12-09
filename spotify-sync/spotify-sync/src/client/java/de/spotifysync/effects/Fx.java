package de.spotifysync.effects;

import de.spotifysync.config.ModConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.core.particles.SimpleParticleType;

import java.awt.Color;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Partikel-Spawning fuer die EIGENEN Partikeltypen (glow, star, dot, ring) mit Farbe, Groesse
 * und Lebensdauer pro Partikel sowie einem harten Limit pro Tick.
 *
 * Technik: Der Partikeltyp wird ueber die Engine erzeugt (die eigene Textur kommt aus
 * assets/spotifysync/particles/*.json), danach werden Farbe, Skalierung und Lebensdauer
 * des erzeugten Partikels angepasst.
 */
public final class Fx {
    private static int spawned;
    private static int cap = 500;
    private static int failures;

    private Fx() {}

    public static void beginTick(float budget) {
        spawned = 0;
        cap = (int) (700 * budget) + 80;
    }

    public static boolean canSpawn() { return spawned < cap; }

    /** Normaler Spawn (zaehlt gegen das Tick-Limit). */
    public static void spawn(SimpleParticleType type, double x, double y, double z,
                             double vx, double vy, double vz, int rgb, float size, int life) {
        if (spawned >= cap) return;
        spawned++;
        emit(type, x, y, z, vx, vy, vz, rgb, size, life);
    }

    /** Spawn ohne Tick-Limit (fuer Lyrics-Text, der vollstaendig erscheinen muss). */
    public static void spawnForced(SimpleParticleType type, double x, double y, double z,
                                   double vx, double vy, double vz, int rgb, float size, int life) {
        emit(type, x, y, z, vx, vy, vz, rgb, size, life);
    }

    private static void emit(SimpleParticleType type, double x, double y, double z,
                             double vx, double vy, double vz, int rgb, float size, int life) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.particleEngine == null) return;
        if (failures > 25) return;   // Partikel funktionieren offenbar nicht: nicht jeden Tick neu scheitern
        try {
            Particle p = mc.particleEngine.createParticle(type, x, y, z, vx, vy, vz);
            if (p == null) return;
            p.setLifetime(Math.max(2, life));
            p.scale(size);
            if (p instanceof SingleQuadParticle q) {
                q.setColor(((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f, (rgb & 0xFF) / 255f);
            }
        } catch (Throwable t) {
            if (failures++ == 0) org.slf4j.LoggerFactory.getLogger("spotifysync").error("Partikel konnte nicht erzeugt werden: {}", t.toString());
        }
    }

    /** Gesamtfaktor fuer Partikelmengen (Dichte-Regler x Preset x FPS-Modus). */
    public static float budget(ModConfig cfg, Preset preset) {
        return Math.max(0.05f, cfg.particleDensity * preset.density * Perf.fpsFactor(cfg));
    }

    public static int pickColor(ModConfig cfg, Preset preset) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (cfg.colorMode) {
            case "RAINBOW": return Color.HSBtoRGB((System.currentTimeMillis() % 6000) / 6000f + r.nextFloat() * 0.1f, 0.85f, 1f) & 0xFFFFFF;
            case "CYAN": return 0x00E5FF;
            case "MAGENTA": return 0xFF2BD6;
            case "GOLD": return 0xFFC933;
            case "GREEN": return 0x3DFF7A;
            default: return preset.palette[r.nextInt(preset.palette.length)];
        }
    }

    /** Farbe nach Position in einer Reihe (z. B. Equalizer-Band), wandert durch die Palette. */
    public static int gradient(ModConfig cfg, Preset preset, float t) {
        if (!"PRESET".equals(cfg.colorMode)) {
            if ("RAINBOW".equals(cfg.colorMode)) return Color.HSBtoRGB(t, 0.85f, 1f) & 0xFFFFFF;
            return pickColor(cfg, preset);
        }
        int[] pal = preset.palette;
        float f = Math.max(0f, Math.min(0.999f, t)) * (pal.length - 1);
        int i = (int) f;
        float k = f - i;
        int a = pal[i], b = pal[Math.min(pal.length - 1, i + 1)];
        int r = (int) (((a >> 16) & 0xFF) * (1 - k) + ((b >> 16) & 0xFF) * k);
        int g = (int) (((a >> 8) & 0xFF) * (1 - k) + ((b >> 8) & 0xFF) * k);
        int bl = (int) ((a & 0xFF) * (1 - k) + (b & 0xFF) * k);
        return (r << 16) | (g << 8) | bl;
    }
}
