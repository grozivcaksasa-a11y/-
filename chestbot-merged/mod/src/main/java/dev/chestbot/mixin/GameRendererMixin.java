package dev.chestbot.mixin;

import dev.chestbot.ChestBotConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.util.Window;
import dev.chestbot.Zoom;
import net.minecraft.client.render.Camera;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Fullbright: сила «ночного зрения» всегда максимальная. */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "getNightVisionStrength", at = @At("HEAD"), cancellable = true, require = 0)
    private static void chestbot$fullbright(LivingEntity entity, float tickDelta, CallbackInfoReturnable<Float> cir) {
        if (ChestBotConfig.fullbright) cir.setReturnValue(1.0f);
    }

    /** Растяжка экрана: рисуем мир в выбранном соотношении сторон и растягиваем на всё окно. */
    @Inject(method = "getBasicProjectionMatrix", at = @At("RETURN"), require = 0)
    private void chestbot$aspect(float fovDegrees, CallbackInfoReturnable<Matrix4f> cir) {
        float target = ChestBotConfig.aspectRatio();
        if (target <= 0) return;
        Window w = MinecraftClient.getInstance().getWindow();
        if (w.getFramebufferHeight() <= 0) return;
        float real = w.getFramebufferWidth() / (float) w.getFramebufferHeight();
        cir.getReturnValue().scaleLocal(real / target, 1f, 1f);
    }

    /** Zoom: уменьшаем угол обзора. */
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true, require = 0)
    private void chestbot$zoom(Camera camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Double> cir) {
        float z = Zoom.factor();
        if (z > 1.001f) cir.setReturnValue(cir.getReturnValue() / z);
    }

    /** NoHurtCam: без тряски камеры при уроне. */
    @Inject(method = "tiltViewWhenHurt", at = @At("HEAD"), cancellable = true, require = 0)
    private void chestbot$noHurt(MatrixStack matrices, float tickDelta, CallbackInfo ci) {
        if (ChestBotConfig.noHurtCam) ci.cancel();
    }
}
