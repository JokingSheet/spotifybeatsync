package de.spotifysync.mixin;

import de.spotifysync.camera.CinematicCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Setzt nach dem normalen Kamera-Setup Position/Rotation fuer den Cinematic Mode und das Kamera-Wackeln.
 * Die Handler nehmen bewusst nur CallbackInfo entgegen, damit sie unabhaengig von der genauen
 * Parameterliste der Zielmethode bleiben.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    public abstract float getYRot();

    @Shadow
    public abstract float getXRot();

    @Inject(method = "setup", at = @At("RETURN"), require = 0)
    private void spotifysync$afterSetup(CallbackInfo ci) {
        double[] r = CinematicCamera.INSTANCE.update(Minecraft.getInstance());
        if (r == null) return;
        if (r[5] == 1) {
            setPosition(r[0], r[1], r[2]);
            setRotation((float) r[3], (float) r[4]);
        } else if (r[5] == 2) {
            setRotation(getYRot() + (float) r[3], getXRot() + (float) r[4]);
        }
    }
}
