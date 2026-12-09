package de.spotifysync.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.RandomSource;

/** Erzeugt {@link SyncParticle} mit dem Verhalten, das zum Partikeltyp gehoert. */
public final class SyncParticleProvider implements ParticleProvider<SimpleParticleType> {
    private final SpriteSet sprites;
    private final SyncParticle.Mode mode;

    public SyncParticleProvider(SpriteSet sprites, SyncParticle.Mode mode) {
        this.sprites = sprites;
        this.mode = mode;
    }

    @Override
    public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                   double vx, double vy, double vz, RandomSource random) {
        return new SyncParticle(level, x, y, z, vx, vy, vz, sprites.get(random), mode);
    }
}
