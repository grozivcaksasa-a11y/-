package dev.chestbot.mixin;

import dev.chestbot.ChestBotConfig;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ViewModel: сдвиг, поворот и размер руки/предмета от первого лица. */
@Mixin(HeldItemRenderer.class)
public class HeldItemRendererMixin {

    @Inject(method = "renderFirstPersonItem", at = @At("HEAD"), require = 0)
    private void chestbot$viewModelStart(AbstractClientPlayerEntity player, float tickDelta, float pitch, Hand hand,
                                         float swingProgress, ItemStack item, float equipProgress, MatrixStack matrices,
                                         VertexConsumerProvider vertexConsumers, int light, CallbackInfo ci) {
        matrices.push();
        if (ChestBotConfig.viewModel) {
            float side = hand == Hand.MAIN_HAND ? 1f : -1f; // вторую руку зеркалим
            matrices.translate(ChestBotConfig.vmX * 0.05f * side, ChestBotConfig.vmY * 0.05f, ChestBotConfig.vmZ * 0.05f);
            if (ChestBotConfig.vmRot != 0) matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(ChestBotConfig.vmRot * 5f * side));
            float s = ChestBotConfig.vmScale / 100f;
            matrices.scale(s, s, s);
        }
        if (ChestBotConfig.swingMode != 0 && hand == player.preferredHand) customSwing(player, tickDelta, hand, matrices);
    }

    /** Своя анимация взмаха вместо ванильной (ванильную обнуляем ниже). */
    private static void customSwing(AbstractClientPlayerEntity player, float tickDelta, Hand hand, MatrixStack m) {
        float s = player.getHandSwingProgress(tickDelta);
        if (s <= 0f) return;
        Arm arm = hand == Hand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        float side = arm == Arm.RIGHT ? 1f : -1f;
        float f = MathHelper.sin(MathHelper.sqrt(s) * (float) Math.PI); // быстрый старт, плавный конец
        float g = MathHelper.sin(s * (float) Math.PI);                  // ровная дуга
        // крутим вокруг руки, а не вокруг камеры
        float px = 0.56f * side, py = -0.52f, pz = -0.72f;
        m.translate(px, py, pz);
        switch (ChestBotConfig.swingMode) {
            case 1 -> { // Плавная
                m.translate(0f, -0.08f * g, -0.1f * g);
                m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-35f * f));
                m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(15f * f * side));
            }
            case 2 -> { // Слайд
                m.translate(-0.3f * f * side, 0.04f * g, -0.05f * g);
                m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-25f * f * side));
            }
            case 3 -> { // Рубка сверху вниз
                m.translate(0f, 0.12f * g, 0f);
                m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-80f * f));
            }
            case 4 -> // Вращение
                    m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(360f * s * side));
            case 5 -> { // Старая 1.7
                m.translate(0.04f * side, 0.06f * g, 0f);
                m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-30f * g * side));
                m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-20f * f * side));
                m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-60f * f));
            }
            case 6 -> { // Тычок вперёд
                m.translate(-0.1f * f * side, 0.05f * g, -0.35f * g);
                m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-15f * f));
            }
            case 7 -> { // Нормальная: замах назад, удар вперёд-вниз, плавный возврат (ease in-out)
                float e = s < 0.5f ? 2f * s * s : 1f - (float) Math.pow(-2f * s + 2f, 2) / 2f;
                float arc = MathHelper.sin(e * (float) Math.PI);
                float hit = MathHelper.sin(MathHelper.sqrt(s) * (float) Math.PI);
                m.translate(-0.12f * hit * side, -0.04f * arc, -0.22f * arc);
                m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-55f * hit));
                m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(22f * arc * side));
                m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-14f * hit * side));
            }
            case 8 -> { // Дуга: широкий взмах сбоку вниз
                m.translate(-0.2f * f * side, 0.06f * g, -0.12f * g);
                m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45f * f * side));
                m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-30f * f));
                m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(30f * g * side));
            }
            default -> {}
        }
        m.translate(-px, -py, -pz);
    }

    /** При своей анимации ванильный взмах отключаем (swingProgress = 0). */
    @ModifyVariable(method = "renderFirstPersonItem", at = @At("HEAD"), argsOnly = true, ordinal = 2, require = 0)
    private float chestbot$noVanillaSwing(float swingProgress) {
        return ChestBotConfig.swingMode != 0 ? 0f : swingProgress;
    }

    @Inject(method = "renderFirstPersonItem", at = @At("RETURN"), require = 0)
    private void chestbot$viewModelEnd(AbstractClientPlayerEntity player, float tickDelta, float pitch, Hand hand,
                                       float swingProgress, ItemStack item, float equipProgress, MatrixStack matrices,
                                       VertexConsumerProvider vertexConsumers, int light, CallbackInfo ci) {
        matrices.pop();
    }
}
