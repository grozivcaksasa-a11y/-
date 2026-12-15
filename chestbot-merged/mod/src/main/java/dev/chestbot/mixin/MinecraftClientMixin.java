package dev.chestbot.mixin;

import dev.chestbot.ChestBotConfig;
import dev.chestbot.Esp;
import dev.chestbot.Pearl;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ESP: включаем обводку (как у эффекта свечения) для нужных сущностей. */
@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {
    @Inject(method = "hasOutline", at = @At("RETURN"), cancellable = true, require = 0)
    private void chestbot$esp(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && Esp.glows(entity)) cir.setReturnValue(true);
    }

    /** Pearl: колёсико (выбор блока) бросает перл, обычное действие отменяем. */
    @Inject(method = "doItemPick", at = @At("HEAD"), cancellable = true, require = 0)
    private void chestbot$pearl(CallbackInfo ci) {
        if (!ChestBotConfig.pearlMiddle) return;
        Pearl.request();
        ci.cancel();
    }
}
