package de.spotifysync.effects;

import de.spotifysync.RuntimeFlags;
import de.spotifysync.SpotifySyncMain;
import de.spotifysync.audio.AudioAnalyzer;
import de.spotifysync.audio.AudioFeatures;
import de.spotifysync.camera.CinematicCamera;
import de.spotifysync.config.ModConfig;
import de.spotifysync.music.MusicState;
import de.spotifysync.style.StyleEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Setzt Audio-Ereignisse in Effekte um. Alle Effekte nutzen die EIGENEN Partikel
 * (glow, star, dot, ring). Laeuft im Client-Tick (20 Hz); die Partikelmenge ist durch
 * Dichte-Regler, Preset und FPS-Modus begrenzt.
 *
 * Effekte: Ambient (je Preset), Beat-Ring + Halo, Equalizer-Saeulen (16 Baender), Laser-Show,
 * Helix, Licht-Saeulen, Chorus/Drop-Explosion mit Schockwellen, Feuerwerk, Energiesaeule, Blitz.
 */
public final class EffectManager {
    private static final class Wave {
        double x, y, z, r, speed;
        int delay, age, maxAge = 28, color;
    }

    private static final class Burst {
        double x, y, z;
        int delay, color;
    }

    private final MusicState state;
    private final AudioAnalyzer audio;
    private final ModConfig cfg;
    private final LyricParticles lyricFx;
    private final Random rnd = new Random();
    private final List<Wave> waves = new ArrayList<>();
    private final List<Burst> bursts = new ArrayList<>();

    private long lastBeatId, lastClimaxId;
    private int lastChorusIdx = -1;
    private long[] lastChorusArray;
    private long tickCount, lastClimaxTick = -1000;
    private float beatEnv;
    private float flash;
    private Minecraft mcRef;
    private final StyleEngine style = new StyleEngine();
    private long lastHatId, lastSnareId, lastTagsVersion, beatCount;
    private int orbTimer;
    private String lastTrackId;
    private boolean pendingIntro;

    public EffectManager(MusicState state, AudioAnalyzer audio, ModConfig cfg) {
        this.state = state;
        this.audio = audio;
        this.cfg = cfg;
        this.lyricFx = new LyricParticles(state, cfg);
    }

    public LyricParticles lyrics() { return lyricFx; }

    private final java.util.Map<String, Integer> errorCounts = new java.util.HashMap<>();

    /** Fuehrt einen Effekt aus; Fehler legen nicht alle anderen Effekte lahm und werden nur begrenzt geloggt. */
    private void safe(String name, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            int n = errorCounts.merge(name, 1, Integer::sum);
            if (n <= 3) org.slf4j.LoggerFactory.getLogger("spotifysync").error("Effekt '{}' fehlgeschlagen ({}x): {}", name, n, t.toString());
        }
    }

    public StyleEngine style() { return style; }

    /** Effektives Preset: im Auto-Stil das erkannte, sonst das gewaehlte. */
    public Preset preset() {
        if (cfg.adaptiveMode) {
            Preset sp = style.suggestedPreset();
            if (sp != null) return sp;
        }
        return Preset.byName(cfg.preset);
    }

    private float mood() { return cfg.adaptiveMode ? style.moodIntensity() : 1f; }

    public float consumeFlash(float decay) {
        float f = flash;
        flash = Math.max(0f, flash - decay);
        return f;
    }

    public void tick(Minecraft mc) {
        tickCount++;
        mcRef = mc;
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) return;
        if (RuntimeFlags.effectsDisabled) { waves.clear(); bursts.clear(); lyricFx.clear(); flash = 0; return; }
        if (mc.isPaused()) return;

        Preset preset = preset();
        float budget = Fx.budget(cfg, preset);
        Fx.beginTick(budget);
        AudioFeatures f = audio.features();
        beatEnv *= 0.82f;
        BeatBus.pulse = beatEnv;
        BeatBus.level = f.level();

        CinematicCamera.INSTANCE.setMusic(f.intensity(), preset);
        safe("waves", () -> updateWaves(budget, preset));
        safe("bursts", () -> updateBursts(preset));

        // Songtitel-Karte bei neuem Song
        de.spotifysync.music.TrackInfo tr = state.track;
        if (tr != null && !tr.id().equals(lastTrackId)) { lastTrackId = tr.id(); pendingIntro = true; style.reset(); }
        if (state.tagsVersion != lastTagsVersion) { lastTagsVersion = state.tagsVersion; style.setTags(state.tags); }
        style.tick(f, state.playing, f.live());
        CinematicCamera.INSTANCE.setTempo(cfg.adaptiveMode ? style.tempoMultiplier() : 1f);
        if (pendingIntro && state.playing) {
            pendingIntro = false;
            if (cfg.songIntro && tr != null) lyricFx.spawnTitleCard(player, tr.title(), tr.artist(), f, preset);
        }

        if (!state.playing) return;

        safe("ambient", () -> ambient(player, f, preset, budget));
        if (cfg.auraOrbs && cfg.explosionsEnabled) safe("orbs", () -> orbAura(player, f, preset));
        if (cfg.equalizerEnabled) safe("equalizer", () -> equalizer(player, f, preset, budget));
        if (cfg.lasersEnabled && cfg.explosionsEnabled && !cfg.safeMode) safe("lasers", () -> lasers(player, f, preset, budget));
        if (cfg.explosionsEnabled && f.intensity() > 0.65f) safe("helix", () -> helix(player, f, preset, budget));

        if (cfg.beatDetectionEnabled && f.beatId() != lastBeatId) {
            lastBeatId = f.beatId();
            safe("beat", () -> onBeat(player, f.beatStrength(), preset, budget));
        }
        if (cfg.beatDetectionEnabled && f.hatId() != lastHatId) { lastHatId = f.hatId(); safe("hat", () -> hatSparkle(player, f, preset, budget)); }
        if (cfg.beatDetectionEnabled && f.snareId() != lastSnareId) { lastSnareId = f.snareId(); safe("snare", () -> snareHit(player, preset, budget)); }

        // Chorus (aus Lyrics-Struktur) und Drops (aus Audio-Intensitaet)
        boolean climax = false;
        long[] starts = state.chorusStarts;
        if (starts != lastChorusArray) { lastChorusArray = starts; lastChorusIdx = -1; }
        if (starts.length > 0) {
            long pos = state.positionMs();
            int idx = -1;
            for (int i = 0; i < starts.length; i++) if (starts[i] <= pos) idx = i;
            if (idx != lastChorusIdx) {
                if (idx >= 0 && pos - starts[idx] < 1500) climax = true;
                lastChorusIdx = idx;
            }
        }
        if (cfg.beatDetectionEnabled && f.climaxId() != lastClimaxId) {
            lastClimaxId = f.climaxId();
            if (tickCount - lastClimaxTick > 100) climax = true;
        }
        if (climax) safe("climax", () -> triggerClimax(player, 1.0f, preset, budget));

        if (cfg.lyricsEnabled) safe("lyrics", () -> lyricFx.tick(mc, f, budget, beatEnv, preset));
    }

    public void triggerTest(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        Preset p = preset();
        float budget = Fx.budget(cfg, p);
        Fx.beginTick(budget);
        triggerClimax(mc.player, 1.0f, p, budget);
    }

    // ------------------------------------------------------------------ Ambient

    private void ambient(LocalPlayer pl, AudioFeatures f, Preset preset, float budget) {
        int count = (int) Math.round((1 + f.intensity() * 6) * budget * cfg.effectIntensity);
        for (int i = 0; i < count; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            switch (preset) {
                case GALAXY: {
                    double d = 10 + rnd.nextDouble() * 14;
                    Fx.spawn(SpotifySyncMain.STAR, pl.getX() + Math.cos(a) * d, pl.getY() + 3 + rnd.nextDouble() * 16,
                            pl.getZ() + Math.sin(a) * d, 0, 0, 0, Fx.pickColor(cfg, preset), 0.9f + rnd.nextFloat() * 1.2f, 30 + rnd.nextInt(40));
                    break;
                }
                case CYBERPUNK: {
                    double d = 4 + rnd.nextDouble() * 7;
                    double x = pl.getX() + Math.cos(a) * d, z = pl.getZ() + Math.sin(a) * d;
                    int c = Fx.pickColor(cfg, preset);
                    double y0 = pl.getY() + 6 + rnd.nextDouble() * 4;
                    for (int k = 0; k < 4; k++) Fx.spawn(SpotifySyncMain.DOT, x, y0 - k * 0.25, z, 0, -0.35, 0, c, 0.7f, 18);
                    break;
                }
                case INFERNO: {
                    double d = 2 + rnd.nextDouble() * 7;
                    Fx.spawn(SpotifySyncMain.GLOW, pl.getX() + Math.cos(a) * d, pl.getY() - 0.2, pl.getZ() + Math.sin(a) * d,
                            (rnd.nextDouble() - 0.5) * 0.04, 0.06 + rnd.nextDouble() * 0.08, (rnd.nextDouble() - 0.5) * 0.04,
                            Fx.pickColor(cfg, preset), 0.8f + rnd.nextFloat() * 1.2f, 25 + rnd.nextInt(25));
                    break;
                }
                case AURORA: {
                    double sweep = a * 0.35 + tickCount * 0.01;
                    double d = 13 + Math.sin(tickCount * 0.02 + a * 3) * 2;
                    double y = pl.getY() + 9 + rnd.nextDouble() * 6;
                    Fx.spawn(SpotifySyncMain.GLOW, pl.getX() + Math.cos(sweep) * d, y, pl.getZ() + Math.sin(sweep) * d,
                            0, 0.01, 0, Fx.gradient(cfg, preset, (float) ((y - pl.getY() - 9) / 6.0)), 3.2f, 24);
                    break;
                }
                case FESTIVAL: {
                    double d = 2 + rnd.nextDouble() * 8;
                    Fx.spawn(SpotifySyncMain.STAR, pl.getX() + Math.cos(a) * d, pl.getY() + 5 + rnd.nextDouble() * 3, pl.getZ() + Math.sin(a) * d,
                            (rnd.nextDouble() - 0.5) * 0.1, -0.05 - rnd.nextDouble() * 0.06, (rnd.nextDouble() - 0.5) * 0.1,
                            Fx.pickColor(cfg, preset), 1.0f, 45);
                    break;
                }
                default: {
                    double d = 2.5 + rnd.nextDouble() * 8;
                    Fx.spawn(SpotifySyncMain.GLOW, pl.getX() + Math.cos(a) * d, pl.getY() + rnd.nextDouble() * 4 - 0.3, pl.getZ() + Math.sin(a) * d,
                            0, 0.01 + rnd.nextDouble() * 0.02, 0, Fx.pickColor(cfg, preset), 1.4f + rnd.nextFloat() * 1.6f, 40 + rnd.nextInt(40));
                }
            }
        }
    }

    // ------------------------------------------------------------------ Hi-Hat / Snare / Aura

    private void hatSparkle(LocalPlayer pl, AudioFeatures f, Preset preset, float budget) {
        if (f.intensity() < 0.2f) return;
        StyleEngine.Genre g = cfg.adaptiveMode ? style.genre() : StyleEngine.Genre.UNKNOWN;
        int n = (int) Math.round((g == StyleEngine.Genre.ELECTRONIC || g == StyleEngine.Genre.POP ? 7 : 3) * budget * cfg.effectIntensity);
        for (int i = 0; i < n; i++) {
            double a = rnd.nextDouble() * Math.PI * 2, d = 2.5 + rnd.nextDouble() * 5;
            Fx.spawn(SpotifySyncMain.STAR, pl.getX() + Math.cos(a) * d, pl.getY() + 0.5 + rnd.nextDouble() * 3.5, pl.getZ() + Math.sin(a) * d,
                    0, 0.02, 0, Fx.pickColor(cfg, preset), 0.6f + rnd.nextFloat() * 0.5f, 9 + rnd.nextInt(6));
        }
    }

    private void snareHit(LocalPlayer pl, Preset preset, float budget) {
        StyleEngine.Genre g = cfg.adaptiveMode ? style.genre() : StyleEngine.Genre.UNKNOWN;
        float gain = (g == StyleEngine.Genre.ROCK || g == StyleEngine.Genre.HIPHOP || g == StyleEngine.Genre.METAL) ? 1.5f : 1f;
        int color = Fx.pickColor(cfg, preset);
        Fx.spawn(SpotifySyncMain.RING, pl.getX(), pl.getY() + 0.4, pl.getZ(), 0, 0, 0, color, 5f * gain, 7);
        int n = (int) Math.round(10 * gain * budget * cfg.effectIntensity);
        for (int i = 0; i < n; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            Fx.spawn(SpotifySyncMain.GLOW, pl.getX(), pl.getY() + 0.3, pl.getZ(), Math.cos(a) * 0.22, 0.04, Math.sin(a) * 0.22, color, 1.2f, 10);
        }
    }

    /** Magische Aura: Energiebaelle kreisen um den Spieler (eigene ORB-Partikel). */
    private void orbAura(LocalPlayer pl, AudioFeatures f, Preset preset) {
        if (f.intensity() < 0.2f) return;
        if (--orbTimer > 0) return;
        orbTimer = Math.max(2, (int) (6 - f.intensity() * 4));
        float tempo = cfg.adaptiveMode ? style.tempoMultiplier() : 1f;
        double a = rnd.nextDouble() * Math.PI * 2, r = 1.6 + rnd.nextDouble() * 1.8;
        double w = (0.05 + rnd.nextDouble() * 0.05) * tempo * (rnd.nextBoolean() ? 1 : -1);
        Fx.spawn(SpotifySyncMain.ORB, pl.getX() + Math.cos(a) * r, pl.getY() + 0.2 + rnd.nextDouble() * 1.8, pl.getZ() + Math.sin(a) * r,
                w, 0.004, 0, Fx.pickColor(cfg, preset), 1.1f + rnd.nextFloat() * 0.6f, 70 + rnd.nextInt(50));
    }

    // ------------------------------------------------------------------ Equalizer

    private void equalizer(LocalPlayer pl, AudioFeatures f, Preset preset, float budget) {
        float[] spec = f.spectrum();
        if (f.level() < 0.04f) return;
        int cols = spec.length;
        double radius = 5.5;
        for (int b = 0; b < cols; b++) {
            double a = Math.PI * 2 * b / cols + tickCount * 0.004;
            double x = pl.getX() + Math.cos(a) * radius, z = pl.getZ() + Math.sin(a) * radius;
            double h = spec[b] * 5.5 * cfg.effectIntensity;
            int n = (int) Math.round(h * 1.6 * budget);
            int color = Fx.gradient(cfg, preset, (float) b / (cols - 1));
            for (int k = 0; k < n; k++) {
                Fx.spawn(SpotifySyncMain.GLOW, x, pl.getY() + 0.1 + rnd.nextDouble() * h, z, 0, 0.02, 0, color, 1.1f, 6);
            }
            if (h > 0.4) Fx.spawn(SpotifySyncMain.STAR, x, pl.getY() + 0.1 + h, z, 0, 0.03, 0, 0xFFFFFF, 1.4f, 5);
        }
    }

    // ------------------------------------------------------------------ Laser-Show

    private void lasers(LocalPlayer pl, AudioFeatures f, Preset preset, float budget) {
        if (f.intensity() < 0.45f) return;
        int beams = 6;
        double rot = tickCount * 0.03;
        double apexY = pl.getY() + 13 + Math.sin(tickCount * 0.05) * 2;
        int pts = (int) Math.max(6, Math.round(14 * budget));
        for (int i = 0; i < beams; i++) {
            double a = rot + Math.PI * 2 * i / beams;
            double sx = pl.getX() + Math.cos(a) * 10, sz = pl.getZ() + Math.sin(a) * 10;
            double sway = Math.sin(tickCount * 0.07 + i) * 3;
            double ex = pl.getX() + Math.cos(a + Math.PI) * 2 + sway, ez = pl.getZ() + Math.sin(a + Math.PI) * 2;
            int color = Fx.gradient(cfg, preset, (float) i / (beams - 1));
            for (int k = 0; k <= pts; k++) {
                double t = (double) k / pts;
                Fx.spawn(SpotifySyncMain.STAR, sx + (ex - sx) * t, pl.getY() + (apexY - pl.getY()) * t, sz + (ez - sz) * t,
                        0, 0, 0, color, 0.8f + beatEnv * 0.8f, 3);
            }
        }
    }

    // ------------------------------------------------------------------ Helix

    private void helix(LocalPlayer pl, AudioFeatures f, Preset preset, float budget) {
        double rise = (tickCount % 50) / 50.0 * 7;
        for (int s = 0; s < 2; s++) {
            double a = tickCount * 0.35 + s * Math.PI;
            Fx.spawn(SpotifySyncMain.GLOW, pl.getX() + Math.cos(a) * 2.3, pl.getY() + rise, pl.getZ() + Math.sin(a) * 2.3, 0, 0.05, 0,
                    Fx.gradient(cfg, preset, (float) (rise / 7.0)), 1.3f, 14);
        }
    }

    // ------------------------------------------------------------------ Beat

    private void onBeat(LocalPlayer pl, float strength, Preset preset, float budget) {
        beatEnv = Math.max(beatEnv, strength);
        CinematicCamera.INSTANCE.onBeat(strength);
        double power = cfg.effectIntensity * preset.intensity * mood();
        boolean down = (++beatCount % 4) == 1;   // Taktanfang (jeder 4. Beat) bekommt einen Akzent
        int color = Fx.pickColor(cfg, preset);

        // Halo-Puls (eigener Ring-Partikel) um den Spieler
        Fx.spawn(SpotifySyncMain.RING, pl.getX(), pl.getY() + 1.0, pl.getZ(), 0, 0, 0, color, (float) (7 + 8 * strength * power), 9);
        ring(pl.getX(), pl.getY() + 0.12, pl.getZ(), 1.4 + 1.2 * strength, (int) Math.round((18 + 22 * strength) * budget * power), color);

        if ((strength > 0.75f || (down && strength > 0.45f)) && cfg.explosionsEnabled) {
            Wave w = new Wave();
            w.x = pl.getX(); w.y = pl.getY() + 0.15; w.z = pl.getZ();
            w.r = 1.0; w.speed = 0.4; w.maxAge = 16; w.color = color;
            waves.add(w);
            // Licht-Saeule an zufaelliger Stelle
            double a = rnd.nextDouble() * Math.PI * 2, d = 6 + rnd.nextDouble() * 3;
            double px = pl.getX() + Math.cos(a) * d, pz = pl.getZ() + Math.sin(a) * d;
            int n = (int) Math.round(22 * budget);
            for (int k = 0; k < n; k++) {
                Fx.spawn(SpotifySyncMain.GLOW, px, pl.getY() + k * 0.65, pz, 0, 0.3, 0, Fx.pickColor(cfg, preset), 1.6f, 7);
            }
            Fx.spawn(SpotifySyncMain.STAR, px, pl.getY() + 15, pz, 0, 0, 0, 0xFFFFFF, 3.5f, 8);
        }
    }

    // ------------------------------------------------------------------ Chorus / Drop

    private void triggerClimax(LocalPlayer pl, float power, Preset preset, float budget) {
        lastClimaxTick = tickCount;
        if (cfg.autoPreset) {
            cfg.preset = preset.next().name();
            preset = preset();
        }
        float p = power * cfg.effectIntensity * preset.intensity * mood();
        CinematicCamera.INSTANCE.kick(p);
        CinematicCamera.INSTANCE.onClimax();
        if (!cfg.explosionsEnabled) return;

        if (cfg.screenFlash && !cfg.safeMode) flash = Math.min(0.35f, 0.25f * p);

        for (int i = 0; i < 3; i++) {
            Wave w = new Wave();
            w.x = pl.getX(); w.y = pl.getY() + 0.2; w.z = pl.getZ();
            w.r = 0.8; w.speed = 0.6 + 0.1 * i; w.delay = i * 4; w.maxAge = 30;
            w.color = Fx.pickColor(cfg, preset);
            waves.add(w);
        }
        // Grosser Halo + Kern-Blitz
        Fx.spawn(SpotifySyncMain.RING, pl.getX(), pl.getY() + 1.0, pl.getZ(), 0, 0, 0, 0xFFFFFF, 24f * Math.min(1.5f, p), 14);
        Fx.spawn(SpotifySyncMain.GLOW, pl.getX(), pl.getY() + 1.0, pl.getZ(), 0, 0, 0, 0xFFFFFF, 14f * Math.min(1.5f, p), 10);

        // Kugel-Explosion aus Funken und Leuchtkugeln
        int burst = (int) Math.round(170 * budget * p);
        for (int i = 0; i < burst; i++) {
            double theta = rnd.nextDouble() * Math.PI * 2;
            double phi = Math.acos(2 * rnd.nextDouble() - 1);
            double sp = 0.3 + rnd.nextDouble() * 0.8;
            double vx = Math.sin(phi) * Math.cos(theta) * sp, vy = Math.cos(phi) * sp, vz = Math.sin(phi) * Math.sin(theta) * sp;
            boolean star = i % 2 == 0;
            Fx.spawn(star ? SpotifySyncMain.STAR : SpotifySyncMain.GLOW, pl.getX(), pl.getY() + 1.0, pl.getZ(), vx, vy, vz,
                    Fx.pickColor(cfg, preset), star ? 1.4f : 2.0f, 26 + rnd.nextInt(14));
        }
        // Energiesaeule in den Himmel
        int beam = (int) Math.round(46 * budget * p);
        for (int i = 0; i < beam; i++) {
            Fx.spawn(SpotifySyncMain.GLOW, pl.getX() + (rnd.nextDouble() - 0.5) * 0.5, pl.getY() + i * 0.7, pl.getZ() + (rnd.nextDouble() - 0.5) * 0.5,
                    0, 0.35, 0, Fx.pickColor(cfg, preset), 2.4f, 14);
        }
        // Feuerwerk (gestaffelt)
        if (cfg.fireworksEnabled && !cfg.safeMode) {
            for (int i = 0; i < 4; i++) {
                Burst b = new Burst();
                double a = rnd.nextDouble() * Math.PI * 2, d = 6 + rnd.nextDouble() * 8;
                b.x = pl.getX() + Math.cos(a) * d; b.z = pl.getZ() + Math.sin(a) * d;
                b.y = pl.getY() + 11 + rnd.nextDouble() * 9;
                b.delay = i * 6;
                b.color = Fx.pickColor(cfg, preset);
                bursts.add(b);
            }
        }
    }

    private void updateBursts(Preset preset) {
        Iterator<Burst> it = bursts.iterator();
        while (it.hasNext()) {
            Burst b = it.next();
            if (b.delay-- > 0) continue;
            it.remove();
            float budget = Fx.budget(cfg, preset);
            int n = (int) Math.round(80 * budget);
            Fx.spawn(SpotifySyncMain.GLOW, b.x, b.y, b.z, 0, 0, 0, 0xFFFFFF, 7f, 8);
            for (int i = 0; i < n; i++) {
                double theta = rnd.nextDouble() * Math.PI * 2;
                double phi = Math.acos(2 * rnd.nextDouble() - 1);
                double sp = 0.4 + rnd.nextDouble() * 0.15;
                Fx.spawn(SpotifySyncMain.STAR, b.x, b.y, b.z,
                        Math.sin(phi) * Math.cos(theta) * sp, Math.cos(phi) * sp - 0.02, Math.sin(phi) * Math.sin(theta) * sp,
                        i % 5 == 0 ? 0xFFFFFF : b.color, 1.1f, 34 + rnd.nextInt(10));
            }
        }
    }

    // ------------------------------------------------------------------ Schockwellen

    private void updateWaves(float budget, Preset preset) {
        Iterator<Wave> it = waves.iterator();
        while (it.hasNext()) {
            Wave w = it.next();
            if (w.delay > 0) { w.delay--; continue; }
            w.age++;
            w.r += w.speed;
            if (w.age >= w.maxAge) { it.remove(); continue; }
            float fade = 1f - (float) w.age / w.maxAge;
            int n = (int) Math.max(14, (28 + w.r * 7) * budget * fade);
            ring(w.x, w.y, w.z, w.r, n, w.color);
        }
    }

    private void ring(double cx, double cy, double cz, double r, int n, int color) {
        double phase = rnd.nextDouble() * Math.PI * 2;
        for (int i = 0; i < n; i++) {
            if (!Fx.canSpawn()) return;
            double a = phase + Math.PI * 2 * i / n;
            double px = cx + Math.cos(a) * r, pz = cz + Math.sin(a) * r;
            Fx.spawn(SpotifySyncMain.GLOW, px, groundY(px, pz, cy), pz, 0, 0.02, 0, color, 1.0f, 7);
        }
    }

    /** Hoehe des Bodens an (x,z), solange sie nahe an fallbackY liegt (verhindert Ringe auf Daechern). */
    private double groundY(double x, double z, double fallbackY) {
        if (!cfg.groundRings || mcRef == null || mcRef.level == null) return fallbackY;
        try {
            int h = mcRef.level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            return Math.abs(h - fallbackY) <= 2.5 ? h + 0.15 : fallbackY;
        } catch (Throwable t) {
            return fallbackY;
        }
    }
}
