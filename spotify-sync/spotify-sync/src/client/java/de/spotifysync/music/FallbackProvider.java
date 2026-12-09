package de.spotifysync.music;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lokaler Fallback ohne Login:
 *  - Windows: Fenstertitel von Spotify.exe ("Kuenstler - Titel"), Album/Position/Dauer unbekannt
 *  - macOS:   AppleScript (Titel, Kuenstler, Album, Position, Dauer, Status)
 *  - Linux:   playerctl (MPRIS)
 * Gibt null zurueck, wenn Spotify nicht gefunden wird.
 */
public final class FallbackProvider {
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]*)\"");
    private final String os = System.getProperty("os.name", "").toLowerCase();

    public Snapshot poll() {
        try {
            if (os.contains("win")) return windows();
            if (os.contains("mac")) return mac();
            return linux();
        } catch (Exception e) {
            return null;
        }
    }

    private Snapshot windows() throws Exception {
        List<String> lines = run(new String[]{"tasklist", "/v", "/fo", "csv", "/nh", "/fi", "IMAGENAME eq Spotify.exe"},
                Charset.forName(System.getProperty("native.encoding", Charset.defaultCharset().name())));
        boolean found = false;
        for (String line : lines) {
            if (!line.toLowerCase().contains("spotify.exe")) continue;
            found = true;
            List<String> f = new ArrayList<>();
            Matcher m = QUOTED.matcher(line);
            while (m.find()) f.add(m.group(1));
            if (f.isEmpty()) continue;
            String title = f.get(f.size() - 1).trim();
            int i = title.indexOf(" - ");
            if (i > 0 && !title.equalsIgnoreCase("N/A")) {
                String artist = title.substring(0, i).trim();
                String song = title.substring(i + 3).trim();
                return new Snapshot(new TrackInfo(artist + "|" + song, song, artist, "", 0), true, -1);
            }
        }
        // Spotify laeuft, aber kein "Kuenstler - Titel" im Fenstertitel => pausiert
        return found ? new Snapshot(null, false, 0) : null;
    }

    private Snapshot mac() throws Exception {
        String script = "if application \"Spotify\" is running then tell application \"Spotify\" to "
                + "(name of current track) & \"|\" & (artist of current track) & \"|\" & (album of current track) & \"|\" & "
                + "(player position as string) & \"|\" & (duration of current track as string) & \"|\" & (player state as string)";
        List<String> out = run(new String[]{"osascript", "-e", script}, Charset.defaultCharset());
        if (out.isEmpty()) return null;
        return parsePipe(out.get(0), 1000.0, 1.0, "playing");
    }

    private Snapshot linux() throws Exception {
        List<String> out = run(new String[]{"playerctl", "-p", "spotify", "metadata", "--format",
                "{{title}}|{{artist}}|{{album}}|{{position}}|{{mpris:length}}|{{status}}"}, Charset.defaultCharset());
        if (out.isEmpty()) return null;
        return parsePipe(out.get(0), 0.001, 0.001, "playing");
    }

    /** posFactor/durFactor rechnen die Rohwerte in ms um. */
    private Snapshot parsePipe(String line, double posFactor, double durFactor, String playingWord) {
        String[] p = line.split("\\|", -1);
        if (p.length < 6 || p[0].isBlank()) return new Snapshot(null, false, 0);
        double pos = parse(p[3]);
        double dur = parse(p[4]);
        boolean playing = p[5].trim().equalsIgnoreCase(playingWord);
        return new Snapshot(new TrackInfo(p[1] + "|" + p[0], p[0], p[1], p[2], (long) (dur * durFactor)),
                playing, (long) (pos * posFactor));
    }

    private static double parse(String s) {
        try { return Double.parseDouble(s.trim().replace(',', '.')); } catch (Exception e) { return 0; }
    }

    private List<String> run(String[] cmd, Charset cs) throws Exception {
        Process pr = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(pr.getInputStream(), cs))) {
            String l;
            while ((l = r.readLine()) != null) if (!l.isBlank()) lines.add(l);
        }
        if (!pr.waitFor(4, TimeUnit.SECONDS)) pr.destroyForcibly();
        return lines;
    }
}
