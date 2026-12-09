package de.spotifysync.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Alle Einstellungen der Mod. Wird als JSON unter config/spotifysync.json gespeichert. */
public final class ModConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("spotifysync");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static ModConfig instance;

    // Spotify
    public String spotifyClientId = "";

    // Module (jedes Feature einzeln abschaltbar)
    public boolean lyricsEnabled = true;
    public boolean explosionsEnabled = true;
    public boolean beatDetectionEnabled = true;
    public boolean cameraShake = true;
    public boolean screenFlash = true;
    public boolean auraMode = false;           // veraltet, ersetzt durch lyricStyle
    public boolean equalizerEnabled = true;
    public boolean lasersEnabled = true;
    public boolean fireworksEnabled = true;
    public boolean auraOrbs = true;
    public String lyricStyle = "READABLE";    // READABLE, FLOAT, AURA
    public boolean songIntro = true;           // Songtitel-Karte aus Partikeln bei neuem Song
    public boolean groundRings = true;         // Ringe folgen dem Gelaende
    public boolean autoPreset = false;         // wechselt das Preset bei jedem Chorus/Drop
    public boolean safeMode = false;           // Schutzmodus: kein Blitz, keine Laser, kein Wackeln, kein Feuerwerk
    public boolean hudSpectrum = true;
    public String hudCorner = "TOP_LEFT";     // TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
    public String audioDevice = "AUTO";       // AUTO oder exakter Name eines Eingabegeraets
    public float beatSensitivity = 1.0f;      // 0.5 - 2.0
    public boolean adaptiveMode = true;       // waehlt Preset automatisch nach Genre/Stimmung/Tempo
    public String lastfmApiKey = "";           // optional: Last.fm-Tags fuer die Genre-Erkennung

    // HUD
    public boolean hudEnabled = true;
    public boolean hudProgress = true;
    public boolean hudLyricLine = true;

    // Regler
    public float effectIntensity = 1.0f;  // 0.1 - 2.0
    public float particleDensity = 1.0f;  // 0.1 - 2.0
    public float cameraSpeed = 1.0f;      // 0.2 - 3.0
    public float lyricSpeed = 1.0f;       // 0.3 - 3.0
    public int lyricCount = 6;            // gleichzeitige Woerter
    public int lyricDistance = 6;         // Spawn-Distanz in Bloecken
    public int simulatedBpm = 120;        // nur wenn kein Loopback-Audio verfuegbar ist

    // Auswahl
    public String preset = "EPIC";        // CHILL, EPIC, CYBERPUNK, GALAXY, FESTIVAL, CINEMATIC
    public String colorMode = "PRESET";   // PRESET, RAINBOW, CYAN, MAGENTA, GOLD, GREEN
    public String fpsMode = "AUTO";       // OFF, AUTO, LOW

    public static synchronized ModConfig get() {
        if (instance == null) instance = load();
        return instance;
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("spotifysync.json");
    }

    private static ModConfig load() {
        Path p = path();
        try {
            if (Files.exists(p)) {
                ModConfig c = GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), ModConfig.class);
                if (c != null) { c.sanitize(); return c; }
            }
        } catch (Exception e) {
            LOGGER.warn("Config konnte nicht gelesen werden, nutze Standardwerte: {}", e.toString());
        }
        ModConfig c = new ModConfig();
        c.save();
        return c;
    }

    private static float clamp(float v, float lo, float hi) { return Float.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v)); }
    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
    private static String oneOf(String v, String def, String... allowed) {
        if (v != null) for (String a : allowed) if (a.equals(v)) return v;
        return def;
    }

    /** Korrigiert ungueltige oder fehlende Werte (z. B. nach manueller Bearbeitung oder bei alten Config-Dateien). */
    public void sanitize() {
        effectIntensity = clamp(effectIntensity, 0.1f, 2f);
        particleDensity = clamp(particleDensity, 0.1f, 2f);
        cameraSpeed = clamp(cameraSpeed, 0.2f, 3f);
        lyricSpeed = clamp(lyricSpeed, 0.3f, 3f);
        beatSensitivity = clamp(beatSensitivity, 0.5f, 2f);
        lyricCount = clamp(lyricCount, 1, 12);
        lyricDistance = clamp(lyricDistance, 3, 16);
        simulatedBpm = clamp(simulatedBpm, 40, 240);
        if (spotifyClientId == null) spotifyClientId = "";
        if (lastfmApiKey == null) lastfmApiKey = "";
        if (audioDevice == null || audioDevice.isBlank()) audioDevice = "AUTO";
        preset = oneOf(preset, "EPIC", "CHILL", "EPIC", "CYBERPUNK", "GALAXY", "FESTIVAL", "CINEMATIC", "INFERNO", "AURORA");
        colorMode = oneOf(colorMode, "PRESET", "PRESET", "RAINBOW", "CYAN", "MAGENTA", "GOLD", "GREEN");
        fpsMode = oneOf(fpsMode, "AUTO", "OFF", "AUTO", "LOW");
        lyricStyle = oneOf(lyricStyle, "READABLE", "READABLE", "FLOAT", "AURA");
        hudCorner = oneOf(hudCorner, "TOP_LEFT", "TOP_LEFT", "TOP_RIGHT", "BOTTOM_LEFT", "BOTTOM_RIGHT");
    }

    public synchronized void save() {
        try {
            Files.writeString(path(), GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Config konnte nicht gespeichert werden: {}", e.toString());
        }
    }
}
