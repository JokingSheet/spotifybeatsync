package de.spotifysync.gui;

import de.spotifysync.RuntimeFlags;
import de.spotifysync.SpotifySyncClient;
import de.spotifysync.audio.AudioAnalyzer;
import de.spotifysync.camera.CinematicCamera;
import de.spotifysync.config.ModConfig;
import de.spotifysync.effects.Preset;
import de.spotifysync.music.MusicState;
import de.spotifysync.music.TrackInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Mod-Menue (RSHIFT) mit zwei Seiten. Das Spiel wird nicht pausiert. */
public final class SyncScreen extends Screen {
    private static final String[] COLORS = {"PRESET", "RAINBOW", "CYAN", "MAGENTA", "GOLD", "GREEN"};
    private static final String[] FPS = {"OFF", "AUTO", "LOW"};
    private static final String[] STYLES = {"READABLE", "FLOAT", "AURA"};
    private static final String[] CORNERS = {"TOP_LEFT", "TOP_RIGHT", "BOTTOM_LEFT", "BOTTOM_RIGHT"};
    private static int page = 0;

    private final ModConfig cfg = ModConfig.get();
    private int left, top, total;
    private final int bw = 104, gap = 4, rowH = 21;

    public SyncScreen() {
        super(Component.literal("Spotify Sync"));
    }

    private int colX(int c) { return left + c * (bw + gap); }

    @Override
    protected void init() {
        total = bw * 3 + gap * 2;
        left = (this.width - total) / 2;
        top = Math.max(4, (this.height - 236) / 2);
        int y = top + 68;

        if (page == 0) {
            EditBox id = new EditBox(this.font, left, top + 44, total - bw - gap, 18, Component.literal("Client-ID"));
            id.setMaxLength(64);
            id.setValue(cfg.spotifyClientId == null ? "" : cfg.spotifyClientId);
            id.setHint(Component.literal("Spotify Client-ID"));
            id.setResponder(v -> cfg.spotifyClientId = v.trim());
            addRenderableWidget(id);
            addRenderableWidget(Button.builder(Component.literal("Verbinden"), b -> {
                cfg.save();
                if (SpotifySyncClient.spotify() != null) SpotifySyncClient.spotify().connect();
            }).bounds(left + total - bw, top + 43, bw, 20).build());

            toggle(0, y, "Lyrics", () -> cfg.lyricsEnabled, v -> cfg.lyricsEnabled = v);
            toggle(1, y, "Explosionen", () -> cfg.explosionsEnabled, v -> cfg.explosionsEnabled = v);
            toggle(2, y, "Beat Detection", () -> cfg.beatDetectionEnabled, v -> cfg.beatDetectionEnabled = v);
            y += rowH;
            addRenderableWidget(label(colX(0), y, bw, "Cinematic", () -> CinematicCamera.INSTANCE.isWanted(), () -> CinematicCamera.INSTANCE.toggle()));
            toggle(1, y, "Equalizer", () -> cfg.equalizerEnabled, v -> cfg.equalizerEnabled = v);
            toggle(2, y, "Laser-Show", () -> cfg.lasersEnabled, v -> cfg.lasersEnabled = v);
            y += rowH;
            toggle(0, y, "Feuerwerk", () -> cfg.fireworksEnabled, v -> cfg.fireworksEnabled = v);
            toggle(1, y, "Boden-Ringe", () -> cfg.groundRings, v -> cfg.groundRings = v);
            toggle(2, y, "HUD", () -> cfg.hudEnabled, v -> cfg.hudEnabled = v);
            y += rowH + 3;
            slider(0, y, "Intensitaet", 0.1f, 2f, cfg.effectIntensity, v -> cfg.effectIntensity = v);
            slider(1, y, "Dichte", 0.1f, 2f, cfg.particleDensity, v -> cfg.particleDensity = v);
            slider(2, y, "Kamera", 0.2f, 3f, cfg.cameraSpeed, v -> cfg.cameraSpeed = v);
            y += rowH + 3;
            cycle(0, y, 1, () -> "Preset: " + Preset.byName(cfg.preset).label, () -> cfg.preset = Preset.byName(cfg.preset).next().name());
            cycle(1, y, 1, () -> "Farbe: " + cfg.colorMode, () -> cfg.colorMode = next(COLORS, cfg.colorMode));
            cycle(2, y, 1, () -> "FPS-Modus: " + cfg.fpsMode, () -> cfg.fpsMode = next(FPS, cfg.fpsMode));
            y += rowH;
            addRenderableWidget(Button.builder(Component.literal("Test-Explosion"), b -> {
                if (SpotifySyncClient.effects() != null) SpotifySyncClient.effects().triggerTest(Minecraft.getInstance());
            }).bounds(colX(0), y, bw, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Alle Effekte aus"), b -> {
                RuntimeFlags.effectsDisabled = !RuntimeFlags.effectsDisabled;
                b.setMessage(Component.literal(RuntimeFlags.effectsDisabled ? "Effekte: AUS" : "Alle Effekte aus"));
            }).bounds(colX(1), y, bw, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Seite 2 >"), b -> {
                cfg.save();
                page = 1;
                Minecraft.getInstance().setScreen(new SyncScreen());
            }).bounds(colX(2), y, bw, 20).build());
        } else {
            cycle(0, y, 1, () -> "Lyrics: " + cfg.lyricStyle, () -> cfg.lyricStyle = next(STYLES, cfg.lyricStyle));
            slider(1, y, "Lyric-Tempo", 0.3f, 3f, cfg.lyricSpeed, v -> cfg.lyricSpeed = v);
            slider(2, y, "Lyric-Distanz", 3f, 16f, cfg.lyricDistance, v -> cfg.lyricDistance = Math.round(v));
            y += rowH;
            slider(0, y, "Lyric-Anzahl", 1f, 12f, cfg.lyricCount, v -> cfg.lyricCount = Math.round(v));
            slider(1, y, "Beat-Empfindl.", 0.5f, 2f, cfg.beatSensitivity, v -> cfg.beatSensitivity = v);
            toggle(2, y, "Song-Intro", () -> cfg.songIntro, v -> cfg.songIntro = v);
            y += rowH;
            toggle(0, y, "Kamera-Wackeln", () -> cfg.cameraShake, v -> cfg.cameraShake = v);
            toggle(1, y, "Bildschirm-Blitz", () -> cfg.screenFlash, v -> cfg.screenFlash = v);
            toggle(2, y, "Schutzmodus", () -> cfg.safeMode, v -> cfg.safeMode = v);
            y += rowH;
            toggle(0, y, "Auto-Preset", () -> cfg.autoPreset, v -> cfg.autoPreset = v);
            toggle(1, y, "HUD-Fortschritt", () -> cfg.hudProgress, v -> cfg.hudProgress = v);
            toggle(2, y, "HUD-Spektrum", () -> cfg.hudSpectrum, v -> cfg.hudSpectrum = v);
            y += rowH;
            cycle(0, y, 1, () -> "HUD: " + cfg.hudCorner, () -> cfg.hudCorner = next(CORNERS, cfg.hudCorner));
            cycle(1, y, 2, () -> "Audio: " + shorten(cfg.audioDevice), this::nextAudioDevice);
            y += rowH;
            toggle(0, y, "Auto-Stil", () -> cfg.adaptiveMode, v -> cfg.adaptiveMode = v);
            toggle(1, y, "Aura-Orbs", () -> cfg.auraOrbs, v -> cfg.auraOrbs = v);
            EditBox lf = new EditBox(this.font, colX(2), y, bw, 20, Component.literal("Last.fm"));
            lf.setMaxLength(48);
            lf.setValue(cfg.lastfmApiKey == null ? "" : cfg.lastfmApiKey);
            lf.setHint(Component.literal("Last.fm API-Key"));
            lf.setResponder(v -> cfg.lastfmApiKey = v.trim());
            addRenderableWidget(lf);
            y += rowH + 3;
            addRenderableWidget(Button.builder(Component.literal("< Seite 1"), b -> {
                cfg.save();
                page = 0;
                Minecraft.getInstance().setScreen(new SyncScreen());
            }).bounds(colX(0), y, bw, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Fertig"), b -> onClose())
                    .bounds(colX(2), y, bw, 20).build());
        }
    }

    private String shorten(String s) {
        if (s == null) return "AUTO";
        return s.length() > 26 ? s.substring(0, 25) + "..." : s;
    }

    private void nextAudioDevice() {
        List<String> all = new ArrayList<>();
        all.add("AUTO");
        all.addAll(AudioAnalyzer.inputDevices());
        int i = all.indexOf(cfg.audioDevice);
        cfg.audioDevice = all.get((i + 1) % all.size());
        if (SpotifySyncClient.audio() != null) SpotifySyncClient.audio().reopen();
    }

    private void toggle(int col, int y, String name, Supplier<Boolean> get, Consumer<Boolean> set) {
        addRenderableWidget(Button.builder(Component.literal(name + ": " + (get.get() ? "AN" : "AUS")), b -> {
            set.accept(!get.get());
            b.setMessage(Component.literal(name + ": " + (get.get() ? "AN" : "AUS")));
        }).bounds(colX(col), y, bw, 20).build());
    }

    private Button label(int x, int y, int w, String name, Supplier<Boolean> get, Runnable action) {
        return Button.builder(Component.literal(name + ": " + (get.get() ? "AN" : "AUS")), b -> {
            action.run();
            b.setMessage(Component.literal(name + ": " + (get.get() ? "AN" : "AUS")));
        }).bounds(x, y, w, 20).build();
    }

    /** span = Anzahl Spalten, ueber die der Button reicht. */
    private void cycle(int col, int y, int span, Supplier<String> text, Runnable action) {
        int w = bw * span + gap * (span - 1);
        addRenderableWidget(Button.builder(Component.literal(text.get()), b -> {
            action.run();
            b.setMessage(Component.literal(text.get()));
        }).bounds(colX(col), y, w, 20).build());
    }

    private void slider(int col, int y, String label, float min, float max, float cur, Consumer<Float> setter) {
        addRenderableWidget(new Slider(colX(col), y, bw, 20, label, min, max, cur, setter));
    }

    private static String next(String[] arr, String cur) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(cur)) return arr[(i + 1) % arr.length];
        return arr[0];
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        super.renderBackground(g, mx, my, delta);
        g.fill(left - 8, top - 4, left + total + 8, top + 262 - 24, 0xC0101018);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        MusicState st = SpotifySyncClient.state();
        g.drawString(this.font, "SPOTIFY SYNC v4 - Seite " + (page + 1) + "/2", left, top, 0xFF00E5FF);
        if (st != null) {
            TrackInfo t = st.track;
            String song = t == null ? "Kein Song erkannt" : t.artist() + " - " + t.title();
            g.drawString(this.font, trim(song, total), left, top + 12, 0xFFFFFFFF);
            g.drawString(this.font, trim(st.status + " | Quelle: " + st.source, total), left, top + 23, 0xFFB0B8C8);
            String audio = SpotifySyncClient.audio() == null ? "-" : SpotifySyncClient.audio().sourceName();
            String cam = CinematicCamera.INSTANCE.updateCalls > 0 ? "Kamera-Hook OK" : "Kamera-Hook: noch kein Frame";
            g.drawString(this.font, trim("Audio: " + audio + " | " + cam + " | Lyrics: " + st.lyricsStatus, total), left, top + 33, 0xFF8890A0);
        }
        if (page == 0) {
            g.drawString(this.font, "Redirect-URI: http://127.0.0.1:8888/callback", left, top + 262 - 36, 0xFF6A7080);
        }
    }

    private String trim(String s, int w) {
        if (this.font.width(s) <= w) return s;
        String out = s;
        while (out.length() > 1 && this.font.width(out + "...") > w) out = out.substring(0, out.length() - 1);
        return out + "...";
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        cfg.save();
        super.onClose();
    }

    private static final class Slider extends AbstractSliderButton {
        private final String label;
        private final float min, max;
        private final Consumer<Float> setter;

        Slider(int x, int y, int w, int h, String label, float min, float max, float cur, Consumer<Float> setter) {
            super(x, y, w, h, Component.empty(), (cur - min) / (max - min));
            this.label = label;
            this.min = min;
            this.max = max;
            this.setter = setter;
            updateMessage();
        }

        private float v() { return (float) (min + (max - min) * this.value); }

        @Override
        protected void updateMessage() {
            if (label == null) return;
            setMessage(Component.literal(label + ": " + String.format("%.1f", v())));
        }

        @Override
        protected void applyValue() { setter.accept(v()); }
    }
}
