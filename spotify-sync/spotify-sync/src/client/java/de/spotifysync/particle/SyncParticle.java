package de.spotifysync.particle;

import de.spotifysync.effects.BeatBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.player.LocalPlayer;

/**
 * Eigene Partikel-Klasse mit eigenem Verhalten (kein Vanilla-Partikel-Verhalten).
 * Die Verhaltensweisen sind ueber {@link Mode} gewaehlt:
 *  GLOW: pulsiert im Beat, driftet sanft, weiches Ein-/Ausblenden
 *  STAR: funkelt (Alpha-Flackern) und dreht sich
 *  DOT:  scharfer, ruhiger Punkt fuer lesbaren Text (volle Deckkraft bis kurz vor Ende)
 *  RING: waechst schnell und blendet aus (Schockwellen-Halo)
 *  ORB:  kreist um den Spieler; Radius pulsiert mit dem Beat (Aura)
 * Farbe, Groesse und Lebensdauer werden nach dem Erzeugen ueber die Basisklassen-Setter gesetzt.
 */
public final class SyncParticle extends SingleQuadParticle {
    public enum Mode { GLOW, STAR, DOT, RING, ORB }

    private final Mode mode;
    private final float phase;
    private final float spin;
    // ORB
    private double angle, radius, yOffset;

    public SyncParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
                        TextureAtlasSprite sprite, Mode mode) {
        super(level, x, y, z, vx, vy, vz, sprite);
        this.mode = mode;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.hasPhysics = false;
        this.gravity = 0f;
        this.quadSize = 0.1125f;
        this.lifetime = 30;
        this.phase = (float) (Math.random() * Math.PI * 2);
        this.spin = (float) ((Math.random() - 0.5) * 0.35);
        switch (mode) {
            case GLOW: this.friction = 0.95f; break;
            case STAR: this.friction = 0.93f; this.roll = this.oRoll = (float) (Math.random() * Math.PI * 2); break;
            case ORB: {
                this.friction = 1f;
                LocalPlayer p = Minecraft.getInstance().player;
                if (p != null) {
                    double dx = x - p.getX(), dz = z - p.getZ();
                    this.angle = Math.atan2(dz, dx);
                    this.radius = Math.max(0.8, Math.sqrt(dx * dx + dz * dz));
                    this.yOffset = y - p.getY();
                }
                break;
            }
            default: this.friction = 1f;
        }
    }

    @Override
    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        this.oRoll = this.roll;
        if (this.age++ >= this.lifetime) {
            this.remove();
            return;
        }
        float t = (float) this.age / (float) this.lifetime;
        float pulse = BeatBus.pulse;

        switch (mode) {
            case ORB: {
                LocalPlayer p = Minecraft.getInstance().player;
                if (p == null) { this.remove(); return; }
                this.angle += this.xd;                       // vx = Winkelgeschwindigkeit (rad/Tick)
                this.yOffset += this.yd;                     // vy = Aufstieg pro Tick
                double r = this.radius * (1.0 + 0.22 * pulse);
                this.setPos(p.getX() + Math.cos(this.angle) * r, p.getY() + this.yOffset + Math.sin(this.age * 0.15 + phase) * 0.08,
                        p.getZ() + Math.sin(this.angle) * r);
                break;
            }
            case STAR:
                this.roll += spin;
                this.move(this.xd, this.yd, this.zd);
                this.xd *= friction; this.yd *= friction; this.zd *= friction;
                break;
            default:
                this.move(this.xd, this.yd, this.zd);
                this.xd *= friction; this.yd *= friction; this.zd *= friction;
        }

        // Deckkraft-Kurve je Verhalten
        float a;
        switch (mode) {
            case DOT:
                a = t < 0.88f ? 1f : (1f - t) / 0.12f;
                break;
            case RING:
                a = (1f - t) * (1f - t);
                break;
            case STAR:
                a = fade(t, 0.1f, 0.35f) * (0.65f + 0.35f * (float) Math.sin(this.age * 0.9f + phase));
                break;
            case ORB:
                a = fade(t, 0.12f, 0.25f);
                break;
            default:
                a = fade(t, 0.15f, 0.4f);
        }
        this.alpha = Math.max(0f, Math.min(1f, a));
    }

    private static float fade(float t, float in, float out) {
        float a = 1f;
        if (t < in) a = t / in;
        if (t > 1f - out) a = Math.min(a, (1f - t) / out);
        return a;
    }

    @Override
    public float getQuadSize(float partialTick) {
        float t = ((float) this.age + partialTick) / (float) this.lifetime;
        switch (mode) {
            case RING: return this.quadSize * (0.35f + 1.65f * t);
            case GLOW: return this.quadSize * (1f + 0.4f * BeatBus.pulse);
            case ORB: return this.quadSize * (1f + 0.5f * BeatBus.pulse);
            case STAR: return this.quadSize * (0.8f + 0.4f * (float) Math.sin(this.age * 0.7f + phase));
            default: return this.quadSize;
        }
    }

    @Override
    protected int getLightColor(float partialTick) {
        return 0xF000F0; // immer volle Helligkeit, leuchtet auch in Hoehlen und nachts
    }

    @Override
    protected SingleQuadParticle.Layer getLayer() {
        return SingleQuadParticle.Layer.TRANSLUCENT;
    }
}
