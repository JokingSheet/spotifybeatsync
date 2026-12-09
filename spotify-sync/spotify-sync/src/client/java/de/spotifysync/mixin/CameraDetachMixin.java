package de.spotifysync.mixin;

import de.spotifysync.camera.CinematicCamera;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Eigener Mixin, damit ein Fehler im Kamera-Hook (CameraMixin) dieses Verhalten nicht mitreisst:
 * Im Cinematic Mode wird die Kamera als "abgeloest" gemeldet, damit der Spieler selbst gerendert wird.
 */
@Mixin(Camera.class)
public abstract class CameraDetachMixin {
    @Inject(method = "isDetached", at = @At("HEAD"), cancellable = true, require = 0)
    private void spotifysync$detached(CallbackInfoReturnable<Boolean> cir) {
        if (CinematicCamera.INSTANCE.isActive()) cir.setReturnValue(true);
    }
}
