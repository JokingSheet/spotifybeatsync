# Spotify Sync - Music Experience (Fabric, Minecraft 1.21.11)

Client-Mod, die Minecraft mit Spotify synchronisiert: Lyrics als Partikel, Beat-Effekte,
Chorus-/Drop-Explosionen und ein Cinematic Mode, der Minecraft wie ein Musikvideo filmt.

## Bauen

**Per GitHub Actions (empfohlen):** Repo pushen, unter *Actions -> build -> Artifacts* liegt die JAR
(`build/libs/spotify-sync-4.1.0.jar`, **nicht** die `-sources`-JAR).

**Lokal:** JDK 25 (wie im Fabric-Beispielprojekt fuer 1.21.11), dann
`./gradlew build` (Windows: `gradlew.bat build`). Die JAR liegt danach in `build/libs/`.

Voraussetzungen im Spiel: Fabric Loader >= 0.20.1, Fabric API (0.141.6+1.21.11), Java 21+.
JAR in den `mods`-Ordner legen. Die Mod ist rein clientseitig und laeuft auch auf Servern.

> Hinweis: Der Code wurde ohne Zugriff auf die Minecraft-Jars geschrieben und konnte daher
> nicht kompiliert werden. Falls der Build Fehler meldet (am ehesten Mojang-Mapping-Namen bei
> Kamera, Keybind-Kategorie oder GUI), den Log an den Entwickler schicken.

## Neu in V2
- **Eigene Partikel** (glow, star, dot, ring) mit eigenen Texturen unter `assets/spotifysync/textures/particle/`.
- **Lesbare Lyrics:** Stil `READABLE` zeigt die ganze Zeile gross und ruhig vor dir (1-2 Zeilen). Stile `FLOAT` und `AURA` im Menue umschaltbar.
- **Neue Effekte:** Equalizer-Saeulen (16 Frequenzbaender), Laser-Show, Helix, Licht-Saeulen, Halo-Puls bei Beats, Feuerwerk bei Chorus/Drop, Preset-spezifische Ambient-Effekte (Galaxy-Sterne, Cyberpunk-Neonstreifen, Festival-Konfetti).

## Qualitaet (V4.1)
- Die Logik (FFT, Beat-/Hi-Hat-/Snare-Erkennung, BPM-Schaetzung, LRC-Parser, Chorus-Erkennung, Config-Validierung) wurde mit
  automatischen Tests geprueft, u. a. mit einem synthetischen 120-BPM-Signal in Echtzeit (28 von 28 Beats erkannt, BPM 122).
- Der gesamte Quellcode wurde gegen Platzhalter der Minecraft-Klassen kompiliert (prueft die Stimmigkeit meiner Klassen untereinander,
  nicht die echten Minecraft-Namen).
- Config-Werte werden beim Laden korrigiert; eine kaputte Config faellt auf Standardwerte zurueck.
- Jeder Effekt laeuft einzeln abgesichert: faellt einer aus, laufen die anderen weiter (Fehler stehen begrenzt im Log).
- Stimmungs- und Genre-Schwellen sind Schaetzwerte und noch nicht an echter Musik kalibriert.

## Neu in V4
- **Eigene Partikel-Klassen mit eigenem Verhalten** (`SyncParticle`): Leuchtballs pulsieren im Beat, Sterne funkeln und drehen sich, Punkte bilden ruhigen lesbaren Text, Ringe expandieren, Energiebaelle (ORB) kreisen um dich. Immer volle Helligkeit, eigene Alpha-Kurven.
- **Auto-Stil:** Erkennt Tempo (BPM), Stimmung (ruhig, dunkel, froehlich, Dance, aggressiv) und eine Genre-Tendenz (Electronic, Hip-Hop, Rock, Metal, Pop, Chill, Klassik) und waehlt Preset, Effektstaerke und Kamera-Tempo passend.
  Das ist eine lokale Heuristik auf dem Audio (braucht Loopback-Audio). Optional verbessern Last.fm-Tags die Genre-Erkennung (kostenloser API-Key im Menue, Seite 2).
- **Praezisere Beats:** getrennte Erkennung von Hi-Hat und Snare, Taktanfang (jeder 4. Beat) bekommt einen Akzent. Genre gewichtet die Effekte (z. B. Hi-Hat-Funken bei Electronic/Pop, Snare-Wellen bei Rock/Hip-Hop).
- **Aura-Orbs:** kreisende Energiebaelle um den Spieler, Tempo folgt der Musik.
- HUD zeigt Genre / Stimmung / BPM.

Hinweis zu Spotify: Seit Februar 2026 braucht eine Spotify-Developer-App im Development Mode ein Premium-Konto des App-Besitzers, maximal 5 Nutzer, und Spotify liefert dort keine Genres mehr. Ohne Login laeuft der lokale Fallback.

## Neu in V3
- **Songtitel-Karte:** Bei jedem neuen Song erscheinen Titel und Kuenstler gross als Partikeltext (abschaltbar).
- **Audio-Geraeteauswahl** (Menue, Seite 2): Wenn es kein "Stereo Mix" gibt, kannst du ein beliebiges Eingabegeraet waehlen (z. B. ein Mikrofon, das die Musik hoert). Dazu ein **Beat-Empfindlichkeits-Regler**.
- **Neue Presets:** Inferno (Funken, Feuer) und Aurora (Polarlicht-Vorhaenge am Himmel).
- **Boden-Ringe:** Schockwellen folgen dem Gelaende. **Auto-Preset:** wechselt bei jedem Chorus/Drop.
- **Schutzmodus:** schaltet Blitz, Laser, Kamera-Wackeln und Feuerwerk ab (fuer lichtempfindliche Spieler).
- **HUD:** Beat-Anzeige, Mini-Spektrum, waehlbare Bildschirmecke, Kamera-Shot-Name.
- **Menue mit 2 Seiten**, Diagnosezeile fuer den Kamera-Hook.
- Kamera-Mixin in zwei unabhaengige Teile gesplittet, damit ein Fehler nicht beide Funktionen lahmlegt.

## Spotify verbinden

1. https://developer.spotify.com/dashboard -> *Create app*.
2. Redirect URI exakt: `http://127.0.0.1:8888/callback`, API: *Web API*.
3. Client-ID kopieren, im Spiel mit **RSHIFT** das Menue oeffnen, ID eintragen, *Verbinden* klicken.
4. Im Browser anmelden. Es wird nur ein Refresh-Token lokal in `config/spotifysync_token.json` gespeichert.

Ohne Login nutzt die Mod einen **Fallback**: Windows liest den Spotify-Fenstertitel (Titel + Kuenstler),
macOS AppleScript, Linux `playerctl`. Dann fehlen teils Album, Position und Dauer.
Alle Abfragen laufen in Hintergrund-Threads, nie im Render-Thread.

## Lyrics

Quelle: LRCLIB (https://lrclib.net), offene API fuer synchronisierte Lyrics, kein Scraping.
Gibt es keine Lyrics, werden die Partikel automatisch inaktiv. Chorus-Beginn wird aus
wiederholten Zeilen erkannt.

## Beat Detection

FFT-Analyse (Bass/Mitten/Hoehen, adaptive Beat-Schwelle, Drop-Erkennung) auf einem
**Loopback-Eingang** (Windows: "Stereo Mix" aktivieren; Linux: Monitor-Quelle). Java kann System-Audio
nicht direkt abgreifen. Ohne Loopback laeuft eine **Simulation** auf Basis von `simulatedBpm`
(Config), solange Spotify spielt. Das Menue zeigt die aktive Quelle.

## Keybinds (im Steuerungsmenue aenderbar)

| Taste | Funktion |
|---|---|
| RSHIFT | Mod-Menue |
| F8 | Cinematic Mode |
| F9 | Lyrics an/aus |
| F10 | Effektmodus (Preset) wechseln |
| F11 | Alle visuellen Effekte aus (kollidiert mit Vollbild: ggf. umbelegen) |

## Presets
Chill, Epic, Cyberpunk, Galaxy, Festival, Cinematic (Farben, Intensitaet, Dichte, Kamera, Wackeln).

## Performance
Partikel-Budget pro Tick, Dichte-Regler, FPS-Modus `AUTO` (reduziert Effekte bei niedrigen FPS), `LOW`, `OFF`.

## Bekannte Grenzen
- Kein Albumcover im HUD (noch nicht umgesetzt).
- Lyrics-Partikel nutzen Java2D; fehlt es, zeigt das HUD die Zeile als Text.
- Im Cinematic Mode wird die Hand evtl. weiterhin gerendert.
- Config: `config/spotifysync.json`.
