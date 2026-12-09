package de.spotifysync;

import com.mojang.blaze3d.platform.InputConstants;
import de.spotifysync.audio.AudioAnalyzer;
import de.spotifysync.camera.CinematicCamera;
import de.spotifysync.config.ModConfig;
import de.spotifysync.effects.EffectManager;
import de.spotifysync.effects.Preset;
import de.spotifysync.gui.SyncHud;
import de.spotifysync.gui.SyncScreen;
import de.spotifysync.music.MusicState;
import de.spotifysync.music.SpotifyService;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.minecraft.client.KeyMapping;
import de.spotifysync.particle.SyncParticle;
import de.spotifysync.particle.SyncParticleProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Einstiegspunkt (nur Client). Alle Systeme sind in try/catch gekapselt, damit Minecraft auch
 * ohne Spotify, ohne Audio-Loopback und bei Teilfehlern problemlos startet.
 */
public final class SpotifySyncClient implements ClientModInitializer {
    public static final String MOD_ID = "spotifysync";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static MusicState state;
    private static SpotifyService spotify;
    private static AudioAnalyzer audio;
    private static EffectManager effects;

    public static MusicState state() { return state; }
    public static SpotifyService spotify() { return spotify; }
    public static AudioAnalyzer audio() { return audio; }
    public static EffectManager effects() { return effects; }

    private int cameraCheck;
    private long cameraCallsAtF8;
    private KeyMapping keyMenu, keyCinematic, keyLyrics, keyMode, keyOff;

    @Override
    public void onInitializeClient() {
        ModConfig cfg = ModConfig.get();
        state = new MusicState();
        try {
            audio = new AudioAnalyzer(state);
            spotify = new SpotifyService(state);
            effects = new EffectManager(state, audio, cfg);
            audio.start();
            spotify.start();
        } catch (Throwable t) {
            LOGGER.error("Spotify Sync konnte nicht vollstaendig starten (Minecraft laeuft trotzdem weiter)", t);
        }

        // Eigene Partikel-Klassen mit eigenem Verhalten (siehe SyncParticle)
        ParticleFactoryRegistry reg = ParticleFactoryRegistry.getInstance();
        reg.register(SpotifySyncMain.GLOW, sprites -> new SyncParticleProvider(sprites, SyncParticle.Mode.GLOW));
        reg.register(SpotifySyncMain.STAR, sprites -> new SyncParticleProvider(sprites, SyncParticle.Mode.STAR));
        reg.register(SpotifySyncMain.DOT, sprites -> new SyncParticleProvider(sprites, SyncParticle.Mode.DOT));
        reg.register(SpotifySyncMain.RING, sprites -> new SyncParticleProvider(sprites, SyncParticle.Mode.RING));
        reg.register(SpotifySyncMain.ORB, sprites -> new SyncParticleProvider(sprites, SyncParticle.Mode.ORB));

        registerKeys();

        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS,
                Identifier.fromNamespaceAndPath(MOD_ID, "hud"), new SyncHud());
        ClientLifecycleEvents.CLIENT_STOPPING.register(c -> {
            ModConfig.get().save();
            if (spotify != null) spotify.stop();
            if (audio != null) audio.stop();
        });
        LOGGER.info("Spotify Sync geladen.");
    }

    private void registerKeys() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
        keyMenu = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.spotifysync.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, cat));
        keyCinematic = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.spotifysync.cinematic", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F8, cat));
        keyLyrics = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.spotifysync.lyrics", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F9, cat));
        keyMode = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.spotifysync.mode", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F10, cat));
        keyOff = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.spotifysync.off", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F11, cat));
    }

    private void onTick(Minecraft mc) {
        ModConfig cfg = ModConfig.get();
        while (keyMenu.consumeClick()) {
            if (mc.screen == null) mc.setScreen(new SyncScreen());
        }
        while (keyCinematic.consumeClick()) {
            CinematicCamera.INSTANCE.toggle();
            msg(mc, "Cinematic Mode: " + (CinematicCamera.INSTANCE.isWanted() ? "AN" : "AUS"));
            cameraCheck = 40;
            cameraCallsAtF8 = CinematicCamera.INSTANCE.updateCalls;
        }
        if (cameraCheck > 0 && --cameraCheck == 0 && CinematicCamera.INSTANCE.isWanted()
                && CinematicCamera.INSTANCE.updateCalls == cameraCallsAtF8) {
            msg(mc, "Kamera-Hook inaktiv (Mixin greift nicht) - bitte latest.log schicken");
            LOGGER.error("CameraMixin wurde nicht ausgefuehrt: Camera#setup wurde nie aufgerufen. Mixin-Fehler weiter oben im Log suchen.");
        }
        while (keyLyrics.consumeClick()) {
            cfg.lyricsEnabled = !cfg.lyricsEnabled;
            msg(mc, "Lyrics: " + (cfg.lyricsEnabled ? "AN" : "AUS"));
        }
        while (keyMode.consumeClick()) {
            cfg.preset = Preset.byName(cfg.preset).next().name();
            msg(mc, "Effektmodus: " + Preset.byName(cfg.preset).label);
        }
        while (keyOff.consumeClick()) {
            RuntimeFlags.effectsDisabled = !RuntimeFlags.effectsDisabled;
            msg(mc, RuntimeFlags.effectsDisabled ? "Alle visuellen Effekte: AUS" : "Visuelle Effekte: AN");
        }
        if (effects != null) {
            try {
                effects.tick(mc);
            } catch (Throwable t) {
                LOGGER.error("Fehler im Effekt-Tick", t);
            }
        }
    }

    private static void msg(Minecraft mc, String text) {
        if (mc.player != null) mc.player.displayClientMessage(Component.literal(text), true);
    }
}
