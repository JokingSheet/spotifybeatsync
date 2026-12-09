package de.spotifysync.effects;

/** Visuelle Presets: Multiplikatoren plus Farbpalette (RGB). */
public enum Preset {
    CHILL("Chill", 0.5f, 0.6f, 0.4f, 0.2f, new int[]{0x7FD8FF, 0xB9A6FF, 0xFFFFFF}),
    EPIC("Epic", 1.2f, 1.0f, 1.0f, 1.0f, new int[]{0xFFB347, 0xFF5E3A, 0xFFFFFF}),
    CYBERPUNK("Cyberpunk", 1.0f, 1.1f, 1.1f, 0.8f, new int[]{0xFF00E5, 0x00F0FF, 0xFCEE0A}),
    GALAXY("Galaxy", 0.9f, 1.2f, 0.7f, 0.5f, new int[]{0x8A5CFF, 0x3D7BFF, 0xE8D7FF}),
    FESTIVAL("Festival", 1.5f, 1.3f, 1.3f, 1.2f, new int[]{0xFF3B3B, 0x39FF14, 0xFFE600, 0x00BFFF}),
    CINEMATIC("Cinematic", 0.9f, 0.8f, 0.8f, 0.6f, new int[]{0xFFFFFF, 0xC9A86A, 0x6AA9C9}),
    INFERNO("Inferno", 1.3f, 1.1f, 1.1f, 1.1f, new int[]{0xFF3D00, 0xFF9100, 0xFFD740}),
    AURORA("Aurora", 0.8f, 1.0f, 0.6f, 0.3f, new int[]{0x00E676, 0x1DE9B6, 0x7C4DFF});

    public final String label;
    public final float intensity;
    public final float density;
    public final float camera;
    public final float shake;
    public final int[] palette;

    Preset(String label, float intensity, float density, float camera, float shake, int[] palette) {
        this.label = label;
        this.intensity = intensity;
        this.density = density;
        this.camera = camera;
        this.shake = shake;
        this.palette = palette;
    }

    public Preset next() {
        Preset[] v = values();
        return v[(ordinal() + 1) % v.length];
    }

    public static Preset byName(String name) {
        try { return valueOf(name); } catch (Exception e) { return EPIC; }
    }
}
