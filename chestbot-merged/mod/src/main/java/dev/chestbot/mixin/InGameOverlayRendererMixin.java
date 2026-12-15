package dev.chestbot.mixin;

import dev.chestbot.ChestBotConfig;
import net.minecraft.client.gui.hud.InGameOverlayRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NoOverlay: убирает с экрана огонь (когда горишь) и «блок в лице». */
@Mixin(InGameOverlayRenderer.class)
public class InGameOverlayRendererMixin {
    @Inject(method = "renderFireOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private static void chestbot$noFire(CallbackInfo ci) {
        if (ChestBotConfig.noFireOverlay) ci.cancel();
    }

    @Inject(method = "renderInWallOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private static void chestbot$noWall(CallbackInfo ci) {
        if (ChestBotConfig.noWallOverlay) ci.cancel();
    }
}
