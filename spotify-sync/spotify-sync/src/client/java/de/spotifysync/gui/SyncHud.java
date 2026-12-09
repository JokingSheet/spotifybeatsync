package de.spotifysync.gui;

import de.spotifysync.RuntimeFlags;
import de.spotifysync.SpotifySyncClient;
import de.spotifysync.audio.AudioFeatures;
import de.spotifysync.camera.CinematicCamera;
import de.spotifysync.config.ModConfig;
import de.spotifysync.effects.Perf;
import de.spotifysync.music.MusicState;
import de.spotifysync.music.TrackInfo;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** HUD: Songinfo, Fortschritt, Modus, Beat-Anzeige, Mini-Spektrum, Lyrics-Zeile und Bildschirm-Blitz. */
public final class SyncHud implements HudElement {
    private long lastBeatId;
    private float beatGlow;

    @Override
    public void render(GuiGraphics g, DeltaTracker tracker) {
        Perf.frame();
        Minecraft mc = Minecraft.getInstance();
        ModConfig cfg = ModConfig.get();
        MusicState st = SpotifySyncClient.state();
        if (st == null || mc.player == null || SpotifySyncClient.effects() == null) return;
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();

        float flash = SpotifySyncClient.effects().consumeFlash(0.02f);
        if (flash > 0.01f && !RuntimeFlags.effectsDisabled && !cfg.safeMode) {
            int a = Math.min(90, (int) (flash * 255));
            g.fill(0, 0, sw, sh, (a << 24) | 0xFFFFFF);
        }

        AudioFeatures f = SpotifySyncClient.audio() == null ? AudioFeatures.IDLE : SpotifySyncClient.audio().features();
        if (f.beatId() != lastBeatId) { lastBeatId = f.beatId(); beatGlow = 1f; }
        beatGlow *= 0.9f;

        String lyric = cfg.hudLyricLine ? SpotifySyncClient.effects().lyrics().currentLine() : null;
        boolean particlesOk = SpotifySyncClient.effects().lyrics().available() && cfg.lyricsEnabled && !RuntimeFlags.effectsDisabled;
        if (lyric != null && !particlesOk) {
            int tw = mc.font.width(lyric);
            g.drawString(mc.font, lyric, (sw - tw) / 2, sh - 70, 0xFFFFFFFF);
        }

        if (!cfg.hudEnabled) return;
        TrackInfo t = st.track;
        int w = 190;
        boolean styleLine = cfg.adaptiveMode && SpotifySyncClient.effects().style().suggestedPreset() != null;
        int h = 46 + (cfg.hudProgress ? 10 : 0) + (cfg.hudSpectrum ? 20 : 0) + (styleLine ? 11 : 0);
        String corner = cfg.hudCorner == null ? "TOP_LEFT" : cfg.hudCorner;
        int x = corner.endsWith("RIGHT") ? sw - w - 10 : 8;
        int y = corner.startsWith("BOTTOM") ? sh - h - 30 : 8;

        g.fill(x - 4, y - 4, x + w + 4, y + h, 0x99101018);
        g.fill(x - 4, y - 4, x - 2, y + h, 0xFF00E5FF);

        String title = t == null ? "Kein Song erkannt" : t.title();
        String artist = t == null ? st.status : t.artist();
        g.drawString(mc.font, trim(mc, title, w), x + 2, y, 0xFFFFFFFF);
        g.drawString(mc.font, trim(mc, artist, w), x + 2, y + 11, 0xFFB0B8C8);

        String shot = CinematicCamera.INSTANCE.isActive() ? " | " + CinematicCamera.INSTANCE.shotName() : "";
        String mode = SpotifySyncClient.effects().preset().label
                + (CinematicCamera.INSTANCE.isActive() ? " | Cinematic" + shot : "")
                + (RuntimeFlags.effectsDisabled ? " | Effekte AUS" : "")
                + (cfg.safeMode ? " | Schutz" : "")
                + (st.playing ? "" : " | pausiert");
        int dot = ((int) (beatGlow * 255) << 24) | 0x00E5FF;
        g.fill(x + 2, y + 23, x + 8, y + 29, 0xFF1A2230);
        g.fill(x + 2, y + 23, x + 8, y + 29, dot);
        g.drawString(mc.font, trim(mc, mode, w - 12), x + 12, y + 22, 0xFF00E5FF);

        int cy = y + 33;
        if (cfg.hudProgress && t != null) {
            long pos = st.positionMs();
            long dur = t.durationMs();
            g.fill(x + 2, cy, x + w, cy + 3, 0xFF2A2F3A);
            if (dur > 0) {
                int fill = (int) ((w - 2) * Math.min(1.0, (double) pos / dur));
                g.fill(x + 2, cy, x + 2 + fill, cy + 3, 0xFF00E5FF);
            }
            g.drawString(mc.font, fmt(pos) + (dur > 0 ? " / " + fmt(dur) : ""), x + 2, cy + 5, 0xFF8890A0);
            cy += 16;
        }

        if (styleLine) {
            g.drawString(mc.font, trim(mc, styleText(), w), x + 2, y + h - 12, 0xFF9AA4B8);
        }

        if (cfg.hudSpectrum) {
            float[] sp = f.spectrum();
            int bw = (w - 2) / sp.length;
            for (int i = 0; i < sp.length; i++) {
                int bh = Math.max(1, (int) (sp[i] * 16));
                int bx = x + 2 + i * bw;
                int c = 0xFF000000 | (0x00E5FF + ((i * 8) << 16));
                g.fill(bx, cy + 16 - bh, bx + bw - 2, cy + 16, c);
            }
        }
    }

    private static String styleText() {
        return "Auto: " + SpotifySyncClient.effects().style().describe();
    }

    private static String trim(Minecraft mc, String s, int w) {
        if (mc.font.width(s) <= w) return s;
        String out = s;
        while (out.length() > 1 && mc.font.width(out + "...") > w) out = out.substring(0, out.length() - 1);
        return out + "...";
    }

    private static String fmt(long ms) {
        long s = ms / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }
}
