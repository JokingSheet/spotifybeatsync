package de.spotifysync.effects;

import de.spotifysync.SpotifySyncMain;
import de.spotifysync.audio.AudioFeatures;
import de.spotifysync.config.ModConfig;
import de.spotifysync.music.LyricLine;
import de.spotifysync.music.MusicState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Lyrics als Partikeltext aus den eigenen "dot"-Partikeln.
 *
 * Stile (Config lyricStyle):
 *  READABLE: die ganze Zeile steht gross, ruhig und gut lesbar vor dir (wie ein Untertitel in der Welt),
 *            1-2 Zeilen, dreht sich beim Erscheinen zu dir, bleibt bis zur naechsten Zeile.
 *  FLOAT:    einzelne Woerter schweben verteilt um dich herum.
 *  AURA:     Woerter kreisen als magische Aura um dich.
 *
 * Jedes Wort/jede Zeile wird per Java2D in eine Punktwolke gerastert. Ist Java2D nicht verfuegbar
 * (keine Schriften), wird das Feature deaktiviert; das HUD zeigt die Zeile dann als normalen Text.
 */
public final class LyricParticles {
    private static final Logger LOGGER = LoggerFactory.getLogger("spotifysync");
    /** Basis-Halbgroesse eines EndRod-Partikels (Quad), wird fuer die Punktgroesse herausgerechnet. */
    private static final float BASE_HALF = 0.1125f;

    static {
        try { System.setProperty("java.awt.headless", "true"); } catch (Throwable ignored) { }
    }

    private record Glyph(float[] px, float[] py, float width, float step) {}

    private static final class Orbiter {
        Glyph glyph;
        double angle, radius, yOff, size;
        int age, life, color;
    }

    private final MusicState state;
    private final ModConfig cfg;
    private final Random rnd = new Random();
    private final List<Orbiter> orbiters = new ArrayList<>();
    private final Map<String, Glyph> cache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Glyph> e) { return size() > 120; }
    };
    private boolean glyphsAvailable = true;
    private List<LyricLine> lastLyrics = List.of();
    private int lastIdx = -1;

    public LyricParticles(MusicState state, ModConfig cfg) {
        this.state = state;
        this.cfg = cfg;
    }

    public boolean available() { return glyphsAvailable; }

    public void clear() { orbiters.clear(); }

    public String currentLine() {
        List<LyricLine> lines = state.lyrics;
        if (lines.isEmpty()) return null;
        int idx = indexAt(lines, state.positionMs());
        return idx < 0 ? null : lines.get(idx).text();
    }

    public void tick(Minecraft mc, AudioFeatures f, float budget, float beatEnv, Preset preset) {
        List<LyricLine> lines = state.lyrics;
        if (lines != lastLyrics) {
            lastLyrics = lines;
            lastIdx = -1;
            orbiters.clear();
        }
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || !glyphsAvailable) return;

        String style = cfg.lyricStyle == null ? "READABLE" : cfg.lyricStyle;

        if (!lines.isEmpty() && state.playing) {
            long pos = state.positionMs();
            int idx = indexAt(lines, pos);
            if (idx != lastIdx) {
                if (idx > lastIdx && idx >= 0 && pos - lines.get(idx).timeMs() < 1500) {
                    long next = idx + 1 < lines.size() ? lines.get(idx + 1).timeMs() : lines.get(idx).timeMs() + 4000;
                    int hold = (int) Math.max(30, Math.min(140, (next - pos) / 50 - 4));
                    spawnLine(lines.get(idx).text(), player, f, preset, style, hold, budget);
                }
                lastIdx = idx;
            }
        }

        if ("AURA".equals(style)) tickAura(player, beatEnv, f, budget);
        else orbiters.clear();
    }

    // ---------------------------------------------------------------- READABLE / FLOAT

    private void spawnLine(String text, LocalPlayer player, AudioFeatures f, Preset preset, String style, int hold, float budget) {
        if ("AURA".equals(style)) { spawnAuraWords(text, player, f, preset); return; }
        if ("FLOAT".equals(style)) { spawnFloatWords(text, player, f, preset, hold); return; }

        // READABLE: ggf. in 2 Zeilen umbrechen
        List<String> rows = wrap(text, 26);
        double yaw = Math.toRadians(player.getYRot());
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);
        double dist = Math.max(3, cfg.lyricDistance);
        double cx = player.getX() + fx * dist;
        double cz = player.getZ() + fz * dist;
        double rx = -fz, rz = fx;

        double rowH = 1.15 + 0.25 * Math.min(1.0, f.level());
        double widest = 0;
        List<Glyph> glyphs = new ArrayList<>();
        for (String r : rows) {
            Glyph g = glyph(r, rows.size() > 1 ? 440 : 600);
            if (g == null) return;
            glyphs.add(g);
            widest = Math.max(widest, g.width());
        }
        if (widest * rowH > 9.0) rowH = 9.0 / widest;

        double baseY = player.getEyeY() + 0.9 + (rows.size() - 1) * rowH * 0.62;
        float dotScale = (float) (glyphs.get(0).step() * rowH * 0.62 / BASE_HALF);
        int tint = Fx.pickColor(cfg, preset);
        int textColor = mix(0xFFFFFF, tint, 0.28f);
        for (int ri = 0; ri < glyphs.size(); ri++) {
            Glyph g = glyphs.get(ri);
            double cy = baseY - ri * rowH * 1.18;
            for (int i = 0; i < g.px().length; i++) {
                double ox = g.px()[i] * rowH;
                double oy = g.py()[i] * rowH;
                double x = cx + rx * ox, y = cy + oy, z = cz + rz * ox;
                Fx.spawnForced(SpotifySyncMain.DOT, x, y, z, 0, 0, 0, textColor, dotScale, hold);
                if (i % 7 == 0) {
                    // farbiger Leuchthof hinter dem Text
                    Fx.spawnForced(SpotifySyncMain.GLOW, x - fx * 0.05, y, z - fz * 0.05, 0, 0, 0, tint, dotScale * 3.2f, hold);
                }
            }
        }
    }

    private void spawnFloatWords(String text, LocalPlayer player, AudioFeatures f, Preset preset, int hold) {
        List<String> words = keyWords(text, Math.max(1, Math.min(cfg.lyricCount, 6)));
        double yaw = Math.toRadians(player.getYRot());
        double baseAngle = Math.atan2(Math.cos(yaw), -Math.sin(yaw));
        for (int i = 0; i < words.size(); i++) {
            Glyph g = glyph(words.get(i), 260);
            if (g == null) return;
            double a = baseAngle + (rnd.nextDouble() - 0.5) * Math.toRadians(140);
            double dist = cfg.lyricDistance * (0.7 + rnd.nextDouble() * 0.5);
            double x = player.getX() + Math.cos(a) * dist;
            double z = player.getZ() + Math.sin(a) * dist;
            double y = player.getEyeY() + (rnd.nextDouble() - 0.3) * 2.4;
            double size = 1.0 + rnd.nextDouble() * 0.6 + 0.4 * f.level();
            double dx = x - player.getX(), dz = z - player.getZ();
            double len = Math.max(1e-3, Math.sqrt(dx * dx + dz * dz));
            double rx = -dz / len, rz = dx / len;
            float dotScale = (float) (g.step() * size * 0.62 / BASE_HALF);
            int color = mix(0xFFFFFF, Fx.pickColor(cfg, preset), 0.4f);
            double vy = 0.004 + rnd.nextDouble() * 0.006;
            int life = (int) (hold * 0.8) + 20;
            for (int i2 = 0; i2 < g.px().length; i2++) {
                double ox = g.px()[i2] * size, oy = g.py()[i2] * size;
                Fx.spawnForced(SpotifySyncMain.DOT, x + rx * ox, y + oy, z + rz * ox, 0, vy, 0, color, dotScale, life);
            }
        }
    }

    /** Songtitel + Kuenstler als grosse Partikel-Karte (beim Songwechsel). */
    public void spawnTitleCard(LocalPlayer player, String title, String artist, AudioFeatures f, Preset preset) {
        if (!glyphsAvailable || title == null) return;
        String t = title.length() > 34 ? title.substring(0, 33) + "..." : title;
        String a = artist == null ? "" : (artist.length() > 40 ? artist.substring(0, 39) + "..." : artist);
        Glyph gt = glyph(t, 700);
        Glyph ga = a.isEmpty() ? null : glyph(a, 360);
        if (gt == null) return;
        double yaw = Math.toRadians(player.getYRot());
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);
        double dist = Math.max(4, cfg.lyricDistance + 1);
        double cx = player.getX() + fx * dist, cz = player.getZ() + fz * dist;
        double rx = -fz, rz = fx;
        double hT = 1.6;
        if (gt.width() * hT > 9.5) hT = 9.5 / gt.width();
        double hA = Math.min(0.85, ga == null ? 1 : 8.0 / Math.max(1, ga.width()));
        double baseY = player.getEyeY() + 1.9;
        int tint = Fx.pickColor(cfg, preset);
        int white = mix(0xFFFFFF, tint, 0.2f);
        int accent = mix(0xFFFFFF, tint, 0.7f);
        int hold = 100;
        emitRow(gt, hT, cx, baseY, cz, rx, rz, fx, fz, white, tint, hold);
        if (ga != null) emitRow(ga, hA, cx, baseY - hT * 0.95, cz, rx, rz, fx, fz, accent, tint, hold);
    }

    private void emitRow(Glyph g, double h, double cx, double cy, double cz, double rx, double rz, double fx, double fz,
                         int color, int halo, int life) {
        float dotScale = (float) (g.step() * h * 0.62 / BASE_HALF);
        for (int i = 0; i < g.px().length; i++) {
            double ox = g.px()[i] * h, oy = g.py()[i] * h;
            double x = cx + rx * ox, y = cy + oy, z = cz + rz * ox;
            Fx.spawnForced(SpotifySyncMain.DOT, x, y, z, 0, 0, 0, color, dotScale, life);
            if (i % 6 == 0) Fx.spawnForced(SpotifySyncMain.GLOW, x - fx * 0.05, y, z - fz * 0.05, 0, 0, 0, halo, dotScale * 3.4f, life);
        }
    }

    // ---------------------------------------------------------------- AURA

    private void spawnAuraWords(String text, LocalPlayer player, AudioFeatures f, Preset preset) {
        List<String> words = keyWords(text, Math.max(1, Math.min(cfg.lyricCount, 4)));
        double yaw = Math.toRadians(player.getYRot());
        double baseAngle = Math.atan2(Math.cos(yaw), -Math.sin(yaw));
        for (int i = 0; i < words.size(); i++) {
            Glyph g = glyph(words.get(i), 110);
            if (g == null) return;
            Orbiter o = new Orbiter();
            o.glyph = g;
            o.angle = baseAngle + Math.PI * 2 * i / Math.max(1, words.size());
            o.radius = 2.6 + rnd.nextDouble() * 1.0;
            o.yOff = 0.3 + rnd.nextDouble() * 1.6;
            o.size = 0.9 + rnd.nextDouble() * 0.4;
            o.life = 140 + rnd.nextInt(60);
            o.color = mix(0xFFFFFF, Fx.pickColor(cfg, preset), 0.5f);
            orbiters.add(o);
        }
        while (orbiters.size() > Math.max(1, cfg.lyricCount)) orbiters.remove(0);
    }

    private void tickAura(LocalPlayer player, float beatEnv, AudioFeatures f, float budget) {
        Iterator<Orbiter> it = orbiters.iterator();
        while (it.hasNext()) {
            Orbiter o = it.next();
            if (++o.age >= o.life) { it.remove(); continue; }
            o.angle += 0.04 * cfg.lyricSpeed * (1.0 + f.level());
            double x = player.getX() + Math.cos(o.angle) * o.radius;
            double z = player.getZ() + Math.sin(o.angle) * o.radius;
            double y = player.getY() + o.yOff + Math.sin(o.age * 0.06) * 0.15;
            // Das Wort zeigt nach aussen zum Betrachter (Tangenten-Richtung)
            double rx = -Math.sin(o.angle), rz = Math.cos(o.angle);
            double size = o.size * (1.0 + 0.25 * beatEnv);
            float dotScale = (float) (o.glyph.step() * size * 0.62 / BASE_HALF);
            float fade = Math.min(1f, Math.min(o.age / 10f, (o.life - o.age) / 20f));
            int stride = Math.max(1, Math.round(1f / Math.max(0.25f, budget * fade)));
            for (int i = 0; i < o.glyph.px().length; i += stride) {
                double ox = o.glyph.px()[i] * size, oy = o.glyph.py()[i] * size;
                Fx.spawnForced(SpotifySyncMain.DOT, x + rx * ox, y + oy, z + rz * ox, 0, 0, 0, o.color, dotScale, 3);
            }
        }
    }

    // ---------------------------------------------------------------- Hilfen

    private static List<String> wrap(String text, int max) {
        text = text.trim();
        if (text.length() <= max) return List.of(text);
        int mid = text.length() / 2;
        int best = -1;
        for (int d = 0; d < mid; d++) {
            if (mid - d > 0 && text.charAt(mid - d) == ' ') { best = mid - d; break; }
            if (mid + d < text.length() && text.charAt(mid + d) == ' ') { best = mid + d; break; }
        }
        if (best < 0) return List.of(text);
        return List.of(text.substring(0, best).trim(), text.substring(best + 1).trim());
    }

    private static List<String> keyWords(String text, int max) {
        List<String> chosen = new ArrayList<>();
        for (String w : text.trim().split("\\s+")) {
            String clean = w.replaceAll("[^\\p{L}\\p{N}'!?]", "");
            if (!clean.isEmpty()) chosen.add(clean);
        }
        if (chosen.size() > max) {
            List<String> sorted = new ArrayList<>(chosen);
            sorted.sort((a, b) -> Integer.compare(b.length(), a.length()));
            List<String> keep = new ArrayList<>(sorted.subList(0, max));
            List<String> ordered = new ArrayList<>();
            for (String w : chosen) if (keep.remove(w)) ordered.add(w);
            chosen = ordered;
        }
        return chosen;
    }

    private static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return (r << 16) | (g << 8) | bl;
    }

    private static int indexAt(List<LyricLine> lines, long pos) {
        int lo = 0, hi = lines.size() - 1, res = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).timeMs() <= pos) { res = mid; lo = mid + 1; } else hi = mid - 1;
        }
        return res;
    }

    private Glyph glyph(String text, int maxPoints) {
        String key = maxPoints + "|" + text;
        Glyph g = cache.get(key);
        if (g != null) return g;
        try {
            g = rasterize(text, maxPoints);
            cache.put(key, g);
            return g;
        } catch (Throwable t) {
            glyphsAvailable = false;
            LOGGER.warn("Lyrics-Partikel deaktiviert (Java2D/Schriften nicht verfuegbar): {}", t.toString());
            return null;
        }
    }

    /** Rastert Text in eine Punktwolke; die Schrittweite wird so gewaehlt, dass maxPoints nicht ueberschritten wird. */
    private Glyph rasterize(String text, int maxPoints) {
        Font font = new Font(Font.SANS_SERIF, Font.BOLD, 48);
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D pg = probe.createGraphics();
        FontMetrics fm = pg.getFontMetrics(font);
        int w = Math.max(4, fm.stringWidth(text) + 8);
        int h = fm.getHeight();
        int ascent = fm.getAscent();
        pg.dispose();

        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setFont(font);
        g2.setColor(Color.WHITE);
        g2.drawString(text, 4, ascent);
        g2.dispose();

        int step = 2;
        List<float[]> pts = new ArrayList<>();
        while (true) {
            pts.clear();
            for (int y = 0; y < h; y += step) {
                for (int x = 0; x < w; x += step) {
                    if (((img.getRGB(x, y) >>> 24) & 0xFF) > 110) {
                        pts.add(new float[]{(x - w / 2f) / h, (h / 2f - y) / h});
                    }
                }
            }
            if (pts.size() <= maxPoints || step >= 8) break;
            step++;
        }
        Collections.shuffle(pts, rnd);
        int n = Math.min(pts.size(), maxPoints);
        float[] px = new float[n], py = new float[n];
        for (int i = 0; i < n; i++) { px[i] = pts.get(i)[0]; py[i] = pts.get(i)[1]; }
        return new Glyph(px, py, (float) w / h, (float) step / h);
    }
}
