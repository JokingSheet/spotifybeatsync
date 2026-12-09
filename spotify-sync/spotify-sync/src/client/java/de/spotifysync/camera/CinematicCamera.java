package de.spotifysync.camera;

import de.spotifysync.config.ModConfig;
import de.spotifysync.effects.Preset;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

/**
 * Cinematic Mode: Musikvideo-Kamera in der dritten Person mit weich ueberblendeten Einstellungen.
 *
 * Funktionsweise: Die Kamera wird jeden Frame im Camera-Mixin nach dem normalen Kamera-Setup
 * ueberschrieben. Es gibt eine Liste von "Shots" (Radius, Hoehe, Orbit-Geschwindigkeit, Dolly-Rate).
 * Beim Wechsel wird zwischen altem und neuem Shot per smoothstep ueberblendet. Der Orbit-Winkel wird
 * kontinuierlich integriert, daher gibt es keine Spruenge. Beats erzeugen kurze Zoom-Pulse und
 * Schwenk-Impulse, Climax-Momente einen dramatischen Push-in mit visueller "Zeitlupe"
 * (die Kamera wird kurz langsamer, die Spielgeschwindigkeit bleibt unveraendert).
 * Ein- und Ausstieg werden ueber 'blendIn' weich uebergeblendet.
 */
public final class CinematicCamera {
    private record Shot(String name, float radius, float height, float orbitSpeed, float radiusRate, float heightRate, float lookHeight) {}

    private static final Shot[] CALM = {
            new Shot("Weite Umkreisung", 7.5f, 1.8f, 9f, 0f, 0f, 0.6f),
            new Shot("Pull-Out", 3.5f, 1.2f, 6f, 0.55f, 0.05f, 0.7f),
            new Shot("Kran nach oben", 6f, 0.2f, 7f, 0f, 0.35f, 0.5f),
            new Shot("Low Angle", 5f, -0.9f, 5f, 0f, 0f, 1.2f),
    };
    private static final Shot[] ACTIVE = {
            new Shot("Nahe Umkreisung", 4f, 1.2f, 24f, 0f, 0f, 0.8f),
            new Shot("Push-In", 9f, 1.5f, 14f, -0.9f, 0f, 0.8f),
            new Shot("Vogelperspektive", 3.5f, 6.5f, 18f, 0f, 0f, 0.4f),
            new Shot("Schnelle Fahrt", 6f, 0.6f, 38f, 0f, 0.1f, 0.7f),
    };
    private static final Shot DRAMATIC = new Shot("Dramatischer Push-In", 10f, 1.0f, 46f, -2.0f, 0.1f, 0.9f);

    // Muss NACH den statischen Shot-Listen stehen, sonst sind sie im Konstruktor noch null.
    public static final CinematicCamera INSTANCE = new CinematicCamera();

    private final Random rnd = new Random();
    private boolean wantActive;
    private float blendIn;            // 0..1: Ein-/Ausblendung der Kamera
    private Shot prev = CALM[0], cur = CALM[0];
    private float prevT, curT, shotLen = 10f, shotBlend = 1f;
    private float orbit;              // Grad
    private float swingVel;           // Grad/s, Beat-Schwenk
    private float pulse;              // Zoom-Puls 0..1
    private float slow = 1f;          // visuelle Zeitlupe
    private float shakeAmp, shakeTime;
    private float intensity = 0.4f;
    private float cameraMul = 1f;
    private float shakeMul = 1f;
    private float tempoMul = 1f;
    private long lastNs;
    private String shotName = "";
    /** Zaehlt Aufrufe aus dem Camera-Mixin (Diagnose: bleibt 0, wenn der Mixin nicht greift). */
    public volatile long updateCalls;

    private final double[] out = new double[6]; // x,y,z,yaw,pitch,mode (0 nichts,1 voll,2 Rotationsoffset)

    private CinematicCamera() {}

    public boolean isWanted() { return wantActive; }
    public boolean isActive() { return blendIn > 0.001f; }
    public String shotName() { return shotName; }

    public void setActive(boolean on) {
        if (on && !wantActive) {
            Shot s = new Shot("Intro", 0.5f, 0f, 14f, 1.6f, 0.2f, 0.9f);
            prev = cur = s;
            prevT = curT = 0;
            shotBlend = 1f;
            shotLen = 5f;
            lastNs = 0;
        }
        wantActive = on;
    }

    public void toggle() { setActive(!wantActive); }

    /** Vom EffectManager pro Tick aktualisiert. */
    public void setMusic(float intensity, Preset preset) {
        this.intensity = intensity;
        this.cameraMul = preset.camera;
        this.shakeMul = preset.shake;
    }

    /** Tempo-Faktor aus der BPM-Erkennung (0.6 .. 1.6). */
    public void setTempo(float m) { this.tempoMul = m; }

    public void onBeat(float strength) {
        pulse = Math.max(pulse, strength);
        if (strength > 0.75f) swingVel += (rnd.nextBoolean() ? 1 : -1) * 18f * strength;
    }

    public void kick(float power) {
        if (!ModConfig.get().cameraShake || ModConfig.get().safeMode) return;
        shakeAmp = Math.max(shakeAmp, 1.4f * power * shakeMul);
    }

    public void onClimax() {
        if (!wantActive) return;
        startShot(DRAMATIC, 3.0f);
        slow = 0.25f;
        pulse = 1f;
    }

    private void startShot(Shot s, float blendSeconds) {
        prev = cur;
        prevT = curT;
        cur = s;
        curT = 0;
        shotBlend = 0f;
        shotLen = (s == DRAMATIC) ? 6f : (8f + rnd.nextFloat() * 6f) / (0.7f + intensity * 0.6f);
        shotName = s.name();
        this.blendSeconds = blendSeconds;
    }

    private float blendSeconds = 2.5f;

    private void pickNext() {
        Shot[] pool = (intensity < 0.35f) ? CALM : (intensity > 0.6f ? ACTIVE : (rnd.nextBoolean() ? CALM : ACTIVE));
        Shot next;
        int guard = 0;
        do { next = pool[rnd.nextInt(pool.length)]; } while (next == cur && guard++ < 5);
        startShot(next, 2.5f);
    }

    /**
     * Wird pro Frame aus dem Camera-Mixin aufgerufen. Liefert null, wenn nichts zu aendern ist,
     * sonst ein (wiederverwendetes) Array. Der Aufruf ist allokationsfrei.
     */
    public double[] update(Minecraft mc) {
        updateCalls++;
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        long now = System.nanoTime();
        float dt = lastNs == 0 ? 0.016f : Math.min(0.1f, (now - lastNs) / 1e9f);
        lastNs = now;

        if (de.spotifysync.RuntimeFlags.effectsDisabled) { wantActive = false; shakeAmp = 0; }
        // Kamera-Wackeln auch ausserhalb des Cinematic Mode
        shakeAmp *= (float) Math.exp(-4.0 * dt);
        shakeTime += dt;
        pulse *= (float) Math.exp(-6.0 * dt);

        if (player == null || level == null) {
            blendIn = 0;
            wantActive = false;
            return null;
        }
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);

        // Ein-/Ausblenden
        float target = wantActive ? 1f : 0f;
        if (blendIn < target) blendIn = Math.min(target, blendIn + dt / 2.0f);
        else if (blendIn > target) blendIn = Math.max(target, blendIn - dt / 1.2f);

        if (blendIn <= 0.001f) {
            if (shakeAmp > 0.01f) {
                out[3] = shakeAmp * Math.sin(shakeTime * 47.0);
                out[4] = shakeAmp * 0.7 * Math.cos(shakeTime * 53.0);
                out[5] = 2;
                return out;
            }
            return null;
        }

        // Shot-Verwaltung
        float speed = ModConfig.get().cameraSpeed * cameraMul;
        slow += (1f - slow) * Math.min(1f, dt * 1.2f);
        float timeScale = speed * slow * (0.55f + 0.9f * intensity) * tempoMul;
        curT += dt * Math.max(0.2f, speed * slow);
        prevT += dt * Math.max(0.2f, speed * slow);
        if (shotBlend < 1f) shotBlend = Math.min(1f, shotBlend + dt / blendSeconds);
        if (curT > shotLen && wantActive) pickNext();
        float s = shotBlend * shotBlend * (3f - 2f * shotBlend);

        float radius = lerp(shotRadius(prev, prevT), shotRadius(cur, curT), s);
        float height = lerp(prev.height() + prev.heightRate() * prevT, cur.height() + cur.heightRate() * curT, s);
        float orbitSpeed = lerp(prev.orbitSpeed(), cur.orbitSpeed(), s);
        float lookH = lerp(prev.lookHeight(), cur.lookHeight(), s);

        swingVel *= (float) Math.exp(-3.0 * dt);
        orbit += (orbitSpeed * timeScale + swingVel) * dt;

        radius *= 1f - 0.06f * pulse;   // Bass-Zoom
        height += 0.10f * pulse;        // kleiner Impuls

        Vec3 eye = player.getEyePosition(pt);
        Vec3 look = new Vec3(eye.x, eye.y - 0.6 + lookH, eye.z); // allokiert 1 Objekt pro Frame - vernachlaessigbar
        double ang = Math.toRadians(orbit);
        double hx = Math.cos(ang), hz = Math.sin(ang);
        double cx = look.x + hx * radius;
        double cy = eye.y + height;
        double cz = look.z + hz * radius;

        // Kollision: Kamera nicht durch Bloecke fahren lassen
        Vec3 from = new Vec3(look.x, look.y, look.z);
        Vec3 to = new Vec3(cx, cy, cz);
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.MISS) {
            Vec3 loc = hit.getLocation();
            Vec3 dir = to.subtract(from);
            double len = dir.length();
            if (len > 1e-4) {
                Vec3 back = dir.scale(-0.25 / len);
                cx = loc.x + back.x; cy = loc.y + back.y; cz = loc.z + back.z;
            }
        }

        double dx = look.x - cx, dy = look.y - cy, dz = look.z - cz;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));

        // Shake obendrauf
        yaw += (float) (shakeAmp * Math.sin(shakeTime * 47.0));
        pitch += (float) (shakeAmp * 0.7 * Math.cos(shakeTime * 53.0));

        // Weiche Ein-/Ausblendung gegenueber der normalen Spielerkamera
        float b = blendIn * blendIn * (3f - 2f * blendIn);
        float baseYaw = player.getViewYRot(pt);
        float basePitch = player.getViewXRot(pt);
        out[0] = eye.x + (cx - eye.x) * b;
        out[1] = eye.y + (cy - eye.y) * b;
        out[2] = eye.z + (cz - eye.z) * b;
        out[3] = baseYaw + wrap(yaw - baseYaw) * b;
        out[4] = basePitch + (pitch - basePitch) * b;
        out[5] = 1;
        return out;
    }

    private static float shotRadius(Shot s, float t) {
        float r = s.radius() + s.radiusRate() * t;
        return Math.max(1.8f, Math.min(14f, r));
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private static float wrap(float deg) {
        deg %= 360f;
        if (deg > 180f) deg -= 360f;
        if (deg < -180f) deg += 360f;
        return deg;
    }
}
