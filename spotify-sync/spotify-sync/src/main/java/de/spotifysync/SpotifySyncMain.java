package de.spotifysync;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/**
 * Registriert die eigenen Partikeltypen. Das muss im "main"-Entrypoint passieren
 * (vor dem Einfrieren der Registries). Die Darstellung wird clientseitig registriert.
 */
public final class SpotifySyncMain implements ModInitializer {
    public static final String MOD_ID = "spotifysync";

    /** Weicher Leuchtball. */
    public static final SimpleParticleType GLOW = FabricParticleTypes.simple(true);
    /** Vierzackiger Funke. */
    public static final SimpleParticleType STAR = FabricParticleTypes.simple(true);
    /** Scharfer Punkt, Baustein fuer lesbaren Partikeltext. */
    public static final SimpleParticleType DOT = FabricParticleTypes.simple(true);
    /** Duenner Ring. */
    public static final SimpleParticleType RING = FabricParticleTypes.simple(true);

    /** Kreisender Energieball (Aura um den Spieler). */
    public static final SimpleParticleType ORB = FabricParticleTypes.simple(true);

    @Override
    public void onInitialize() {
        reg("glow", GLOW);
        reg("star", STAR);
        reg("dot", DOT);
        reg("ring", RING);
        reg("orb", ORB);
    }

    private static void reg(String name, SimpleParticleType type) {
        Registry.register(BuiltInRegistries.PARTICLE_TYPE, Identifier.fromNamespaceAndPath(MOD_ID, name), type);
    }
}
