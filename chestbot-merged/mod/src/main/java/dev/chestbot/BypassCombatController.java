package dev.chestbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec2f;
import net.minecraft.util.math.Vec3d;

public class BypassCombatController {
    private int stallTicks = 0;
    private boolean sprintResetSent = false;

    private static final int MAX_STALL_TICKS = 3;

    public void onTickMovement(ClientPlayerEntity player, Entity target, boolean enableAirStuck) {
        if (player == null || target == null) {
            reset();
            return;
        }

        if (player.isOnGround() || player.isTouchingWater() || player.isInLava() || player.isClimbing()) {
            stallTicks = 0;
            return;
        }

        boolean isFalling = player.getVelocity().y < 0.0 && player.fallDistance > 0.05F;

        if (enableAirStuck && isFalling && stallTicks < MAX_STALL_TICKS) {
            Vec3d vel = player.getVelocity();
            player.setVelocity(vel.x * 0.92, -0.02, vel.z * 0.92);
            stallTicks++;
        }
    }

    public void preAttack(MinecraftClient mc, ClientPlayerEntity player) {
        if (mc.getNetworkHandler() == null || player == null) return;

        if (player.isSprinting()) {
            mc.getNetworkHandler().sendPacket(
                new ClientCommandC2SPacket(player, ClientCommandC2SPacket.Mode.STOP_SPRINTING)
            );
            player.setSprinting(false);
            sprintResetSent = true;
        }
    }

    public void postAttack(MinecraftClient mc, ClientPlayerEntity player) {
        if (mc.getNetworkHandler() == null || player == null) return;

        if (sprintResetSent) {
            mc.getNetworkHandler().sendPacket(
                new ClientCommandC2SPacket(player, ClientCommandC2SPacket.Mode.START_SPRINTING)
            );
            player.setSprinting(true);
            sprintResetSent = false;
        }
    }

    public Vec2f computeFixedMovement(ClientPlayerEntity player, float serverYaw, float forward, float strafe) {
        if (player == null || (forward == 0.0F && strafe == 0.0F)) {
            return new Vec2f(strafe, forward);
        }

        float deltaYaw = MathHelper.wrapDegrees(player.getYaw() - serverYaw) * ((float) Math.PI / 180.0F);
        float cos = MathHelper.cos(deltaYaw);
        float sin = MathHelper.sin(deltaYaw);

        float fixedForward = forward * cos + strafe * sin;
        float fixedStrafe = strafe * cos - forward * sin;

        return new Vec2f(Math.round(fixedStrafe), Math.round(fixedForward));
    }

    public void reset() {
        stallTicks = 0;
        sprintResetSent = false;
    }
}
