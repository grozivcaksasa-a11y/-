package dev.chestbot.mixin;

import dev.chestbot.ChestBotConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.entry.RegistryEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Скорость анимации взмаха (только визуально и только для себя; 6 тиков = как в ванилле). */
@Mixin(LivingEntity.class)
public class LivingEntityMixin {

    @Inject(method = "getHandSwingDuration", at = @At("RETURN"), cancellable = true, require = 0)
    private void chestbot$swingSpeed(CallbackInfoReturnable<Integer> cir) {
        if (ChestBotConfig.swingSpeed == 6) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || (Object) this != mc.player) return;
        // сохраняем влияние спешки/усталости: масштабируем результат ванильного расчёта
        cir.setReturnValue(Math.max(1, Math.round(cir.getReturnValue() * ChestBotConfig.swingSpeed / 6f)));
    }

    /** Fullbright: для своего игрока считаем, что ночное зрение есть всегда (только визуально). */
    @Inject(method = "hasStatusEffect", at = @At("HEAD"), cancellable = true, require = 0)
    private void chestbot$fullbright(RegistryEntry<StatusEffect> effect, CallbackInfoReturnable<Boolean> cir) {
        if (!ChestBotConfig.fullbright || effect != StatusEffects.NIGHT_VISION) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null && (Object) this == mc.player) cir.setReturnValue(true);
    }
}
