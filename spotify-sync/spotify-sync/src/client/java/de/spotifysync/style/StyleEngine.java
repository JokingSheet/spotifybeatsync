package de.spotifysync.style;

import de.spotifysync.audio.AudioFeatures;
import de.spotifysync.config.ModConfig;
import de.spotifysync.effects.Preset;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Erkennt Tempo (BPM), Stimmung und Genre aus dem Audio und waehlt daraus automatisch einen Stil.
 *
 * Wichtig: Das ist eine lokale HEURISTIK, keine KI und keine Spotify-Metadaten. Spotifys Genre-Felder und
 * Audio-Analyse sind fuer neue Apps nicht mehr verfuegbar. Als Verstaerkung kann optional ein Last.fm-API-Key
 * eingetragen werden; dann werden Last.fm-Tags des Songs bevorzugt fuer das Genre genutzt.
 *
 * Eingabe: die Audio-Features (pro Client-Tick). Ohne Loopback-Audio (Simulation) sind BPM/Stimmung nicht
 * aussagekraeftig; dann bleibt nur der Last.fm-Tag-Weg oder das manuell gewaehlte Preset.
 */
public final class StyleEngine {
    public enum Mood { NEUTRAL, CALM, DARK, UPLIFTING, DANCE, AGGRESSIVE }
    public enum Genre { UNKNOWN, ELECTRONIC, HIPHOP, ROCK, METAL, POP, CHILL, CLASSICAL }

    private final ModConfig cfg = ModConfig.get();

    private long lastBeatId = -1;
    private long lastBeatMs;
    private final long[] intervals = new long[24];
    private int intervalCount, intervalIdx;
    private float bpm;
    private float regularity = 1f;      // Variationskoeffizient der Beat-Abstaende (klein = sehr regelmaessig)
    private float brightness;           // Spektralschwerpunkt 0..1
    private float bassRatio;
    private float energy;
    private float dynamics;             // Schwankung der Lautstaerke
    private final float[] levelHist = new float[160];
    private int levelIdx;

    private Mood mood = Mood.NEUTRAL;
    private Genre genre = Genre.UNKNOWN;
    private Genre tagGenre = Genre.UNKNOWN;
    private Preset suggested;
    private long trackStartMs = System.currentTimeMillis();
    private long lastEvalMs;
    private Mood candidateMood = Mood.NEUTRAL;
    private Genre candidateGenre = Genre.UNKNOWN;
    private int candidateVotes;

    public Mood mood() { return mood; }
    public Genre genre() { return tagGenre != Genre.UNKNOWN ? tagGenre : genre; }
    public float bpm() { return bpm; }
    /** Vorgeschlagenes Preset oder null, solange noch zu wenig Daten vorliegen. */
    public Preset suggestedPreset() { return suggested; }
    public boolean tagBased() { return tagGenre != Genre.UNKNOWN; }

    public void reset() {
        lastBeatId = -1;
        intervalCount = 0;
        intervalIdx = 0;
        bpm = 0;
        mood = Mood.NEUTRAL;
        genre = Genre.UNKNOWN;
        tagGenre = Genre.UNKNOWN;
        suggested = null;
        candidateVotes = 0;
        Arrays.fill(levelHist, 0f);
        trackStartMs = System.currentTimeMillis();
    }

    /** Last.fm-Tags (oder andere Tag-Listen) auf ein Genre abbilden. */
    public void setTags(List<String> tags) {
        tagGenre = Genre.UNKNOWN;
        if (tags == null) return;
        for (String raw : tags) {
            String t = raw.toLowerCase(Locale.ROOT);
            Genre g = Genre.UNKNOWN;
            if (has(t, "metal", "hardcore", "grindcore")) g = Genre.METAL;
            else if (has(t, "hip-hop", "hip hop", "hiphop", "rap", "trap", "drill")) g = Genre.HIPHOP;
            else if (has(t, "electronic", "edm", "house", "techno", "trance", "dubstep", "drum and bass", "dnb", "electro", "synthwave", "dance")) g = Genre.ELECTRONIC;
            else if (has(t, "rock", "punk", "grunge", "alternative", "indie rock")) g = Genre.ROCK;
            else if (has(t, "classical", "orchestra", "soundtrack", "score", "piano")) g = Genre.CLASSICAL;
            else if (has(t, "chill", "ambient", "lo-fi", "lofi", "downtempo", "relax", "sleep", "new age")) g = Genre.CHILL;
            else if (has(t, "pop", "k-pop", "synthpop", "r&b", "rnb", "soul")) g = Genre.POP;
            if (g != Genre.UNKNOWN) { tagGenre = g; return; }
        }
    }

    private static boolean has(String t, String... keys) {
        for (String k : keys) if (t.contains(k)) return true;
        return false;
    }

    /** Pro Client-Tick aufrufen. */
    public void tick(AudioFeatures f, boolean playing, boolean liveAudio) {
        if (!playing) return;
        long now = System.currentTimeMillis();

        // Beat-Abstaende sammeln
        if (f.beatId() != lastBeatId) {
            if (lastBeatId >= 0 && lastBeatMs > 0) {
                long d = now - lastBeatMs;
                if (d > 250 && d < 1500) {
                    intervals[intervalIdx] = d;
                    intervalIdx = (intervalIdx + 1) % intervals.length;
                    intervalCount = Math.min(intervals.length, intervalCount + 1);
                }
            }
            lastBeatId = f.beatId();
            lastBeatMs = now;
        }

        // Spektralschwerpunkt, Bass-Verhaeltnis, Lautstaerke-Dynamik
        float[] sp = f.spectrum();
        float sum = 0, weighted = 0;
        for (int i = 0; i < sp.length; i++) { sum += sp[i]; weighted += sp[i] * i; }
        if (sum > 0.05f) {
            float centroid = weighted / sum / (sp.length - 1);
            brightness += (centroid - brightness) * 0.05f;
        }
        bassRatio += (f.bass() / (f.mid() + f.high() + 0.15f) - bassRatio) * 0.05f;
        energy += (f.intensity() - energy) * 0.1f;
        levelHist[levelIdx] = f.level();
        levelIdx = (levelIdx + 1) % levelHist.length;

        if (now - lastEvalMs < 2000) return;
        lastEvalMs = now;
        evaluate(liveAudio, now);
    }

    private void evaluate(boolean liveAudio, long now) {
        // BPM aus dem Median der Abstaende, in 70..180 gefaltet
        if (intervalCount >= 8) {
            long[] copy = Arrays.copyOf(intervals, intervalCount);
            Arrays.sort(copy);
            double med = copy[copy.length / 2];
            double b = 60000.0 / med;
            while (b < 70) b *= 2;
            while (b > 180) b /= 2;
            bpm += (float) ((b - bpm) * (bpm == 0 ? 1.0 : 0.4));
            double mean = 0;
            for (long v : copy) mean += v;
            mean /= copy.length;
            double var = 0;
            for (long v : copy) var += (v - mean) * (v - mean);
            regularity = (float) (Math.sqrt(var / copy.length) / mean);
        }
        // Dynamik: Standardabweichung der Lautstaerke der letzten ~8 s
        float m = 0;
        for (float v : levelHist) m += v;
        m /= levelHist.length;
        float v2 = 0;
        for (float v : levelHist) v2 += (v - m) * (v - m);
        dynamics = (float) Math.sqrt(v2 / levelHist.length);

        if (!liveAudio && !tagBased()) return;      // Simulation sagt nichts ueber den Song
        if (bpm == 0 || now - trackStartMs < 8000) {
            if (tagBased()) suggested = styleFor(tagGenre, Mood.NEUTRAL);
            return;
        }

        Mood nm = classifyMood();
        Genre ng = classifyGenre();
        // Hysterese: Wechsel erst, wenn derselbe Kandidat zweimal hintereinander gewinnt
        if (nm == candidateMood && ng == candidateGenre) candidateVotes++;
        else { candidateMood = nm; candidateGenre = ng; candidateVotes = 1; }
        if (candidateVotes >= 2 || suggested == null) {
            mood = nm;
            genre = ng;
            suggested = styleFor(genre(), mood);
        }
    }

    private Mood classifyMood() {
        if (energy < 0.3f && bpm < 105) return Mood.CALM;
        if (energy > 0.55f && bpm > 140 && brightness > 0.45f) return Mood.AGGRESSIVE;
        if (bassRatio > 0.9f && brightness < 0.4f && energy > 0.45f) return Mood.DARK;
        if (bpm >= 115 && bpm <= 140 && energy > 0.4f && regularity < 0.1f) return Mood.DANCE;
        if (brightness > 0.5f && energy > 0.3f) return Mood.UPLIFTING;
        if (energy < 0.4f) return Mood.CALM;
        return Mood.NEUTRAL;
    }

    private Genre classifyGenre() {
        if (energy < 0.3f && bpm < 100 && dynamics > 0.12f) return Genre.CLASSICAL;
        if (energy < 0.35f && bpm < 110) return Genre.CHILL;
        if (regularity < 0.06f && bpm >= 118 && bpm <= 180) return Genre.ELECTRONIC;
        if (bpm < 105 && bassRatio > 0.8f && regularity < 0.14f) return Genre.HIPHOP;
        if (energy > 0.65f && brightness > 0.5f && regularity > 0.08f && bpm > 130) return Genre.METAL;
        if (regularity > 0.09f && brightness > 0.35f && energy > 0.45f) return Genre.ROCK;
        return Genre.POP;
    }

    /** Abbildung (Genre, Stimmung) -> Preset. */
    public static Preset styleFor(Genre g, Mood m) {
        switch (g) {
            case ELECTRONIC: return m == Mood.DANCE ? Preset.FESTIVAL : Preset.CYBERPUNK;
            case HIPHOP: return m == Mood.UPLIFTING ? Preset.EPIC : Preset.INFERNO;
            case METAL: return Preset.INFERNO;
            case ROCK: return m == Mood.DARK ? Preset.INFERNO : Preset.EPIC;
            case POP: return m == Mood.UPLIFTING || m == Mood.DANCE ? Preset.FESTIVAL : Preset.GALAXY;
            case CHILL: return m == Mood.CALM ? Preset.AURORA : Preset.CHILL;
            case CLASSICAL: return Preset.CINEMATIC;
            default:
                switch (m) {
                    case CALM: return Preset.CHILL;
                    case DARK: case AGGRESSIVE: return Preset.INFERNO;
                    case DANCE: return Preset.CYBERPUNK;
                    case UPLIFTING: return Preset.GALAXY;
                    default: return Preset.EPIC;
                }
        }
    }

    /** Multiplikator fuer die Kamerageschwindigkeit aus dem Tempo (0.6 .. 1.6). */
    public float tempoMultiplier() {
        if (bpm <= 0) return 1f;
        return Math.max(0.6f, Math.min(1.6f, bpm / 120f));
    }

    /** Multiplikator fuer die Effektstaerke aus der Stimmung. */
    public float moodIntensity() {
        switch (mood) {
            case CALM: return 0.7f;
            case DARK: return 1.0f;
            case UPLIFTING: return 1.05f;
            case DANCE: return 1.15f;
            case AGGRESSIVE: return 1.3f;
            default: return 1f;
        }
    }

    public String describe() {
        List<String> parts = new ArrayList<>();
        parts.add(genre().name());
        parts.add(mood.name());
        if (bpm > 0) parts.add(Math.round(bpm) + " BPM");
        return String.join(" / ", parts) + (tagBased() ? " (Last.fm)" : "");
    }
}
