package dev.chestbot.mixin;

import dev.chestbot.BypassCombatController;
import dev.chestbot.ChestBotConfig;
import dev.chestbot.KillAura;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import net.minecraft.util.math.Vec2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends Input {

    @Unique
    private static final BypassCombatController moveFixController = new BypassCombatController();

    @Inject(method = "tick", at = @At("TAIL"))
    private void onTickEnd(CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;

        if (ChestBotConfig.aura && ChestBotConfig.auraMoveFix && KillAura.hasServerRotation) {
            Vec2f fixed = moveFixController.computeFixedMovement(
                mc.player,
                KillAura.serverYaw,
                this.movementForward,
                this.movementSideways
            );
            this.movementSideways = fixed.x;
            this.movementForward = fixed.y;
        }
    }
}
