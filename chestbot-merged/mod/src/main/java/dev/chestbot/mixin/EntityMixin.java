package dev.chestbot.mixin;

import dev.chestbot.Esp;
import dev.chestbot.ChestBotConfig;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ESP: цвет обводки. */
@Mixin(Entity.class)
public class EntityMixin {
    @Inject(method = "getTeamColorValue", at = @At("RETURN"), cancellable = true, require = 0)
    private void chestbot$espColor(CallbackInfoReturnable<Integer> cir) {
        int c = Esp.color((Entity) (Object) this);
        if (c != -1) cir.setReturnValue(c);
    }

    /** SeeInvisible: невидимок рисуем полупрозрачными (как союзников из своей команды). Стойки для брони не трогаем — это голограммы. */
    @Inject(method = "isInvisibleTo", at = @At("RETURN"), cancellable = true, require = 0)
    private void chestbot$seeInvis(PlayerEntity player, CallbackInfoReturnable<Boolean> cir) {
        if (!ChestBotConfig.seeInvis || !cir.getReturnValueZ()) return;
        Object self = this;
        if (self instanceof LivingEntity && !(self instanceof ArmorStandEntity)) cir.setReturnValue(false);
    }

    /** Nametags: к нику игрока добавляем здоровье и дистанцию. */
    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true, require = 0)
    private void chestbot$nametag(CallbackInfoReturnable<Text> cir) {
        if (!ChestBotConfig.nametags) return;
        Object self = this;
        if (!(self instanceof PlayerEntity pe)) return;
        net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
        if (mc.player == null || pe == mc.player) return;
        net.minecraft.text.MutableText out = cir.getReturnValue().copy();
        if (ChestBotConfig.ntHealth) {
            float hp = pe.getHealth() + pe.getAbsorptionAmount();
            int col = hp > 14 ? 0x55FF55 : hp > 7 ? 0xFFDD55 : 0xFF5555;
            out.append(Text.literal(String.format(" %.0f\u2764", hp)).styled(s -> s.withColor(col)));
        }
        if (ChestBotConfig.ntDistance) {
            out.append(Text.literal(String.format(" %.0fм", pe.distanceTo(mc.player))).styled(s -> s.withColor(0xAAAAAA)));
        }
        cir.setReturnValue(out);
    }
}
