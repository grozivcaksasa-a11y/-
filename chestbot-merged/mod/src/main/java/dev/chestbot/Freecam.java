package dev.chestbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.input.Input;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

/**
 * Freecam: камера отделяется от тела и летает свободно (только на клиенте).
 * Тело при этом стоит на месте: ввод движения подменяется пустым.
 */
public final class Freecam {
    private static final int FAKE_ID = -424242;

    private static boolean active;
    private static OtherClientPlayerEntity cam;
    private static Input savedInput;
    private static Entity savedCamera;

    private Freecam() {}

    public static boolean isActive() { return active; }

    public static void toggle(MinecraftClient mc) {
        if (active) stop(mc); else start(mc);
    }

    private static void start(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return;
        try {
            cam = new OtherClientPlayerEntity(mc.world, p.getGameProfile());
            cam.setId(FAKE_ID);
            cam.copyPositionAndRotation(p);
            cam.setHeadYaw(p.getYaw());
            mc.world.addEntity(cam);
            savedCamera = mc.getCameraEntity();
            savedInput = p.input;
            p.input = new Input();
            mc.setCameraEntity(cam);
            active = true;
            p.sendMessage(Text.literal("Freecam: включена"), true);
        } catch (Throwable t) {
            cleanup(mc);
            p.sendMessage(Text.literal("Freecam: не удалось включить"), true);
        }
    }

    public static void stop(MinecraftClient mc) {
        if (!active && cam == null) return;
        cleanup(mc);
        if (mc.player != null) mc.player.sendMessage(Text.literal("Freecam: выключена"), true);
    }

    private static void cleanup(MinecraftClient mc) {
        active = false;
        try {
            if (mc.player != null && savedInput != null) mc.player.input = savedInput;
            if (mc.player != null) mc.setCameraEntity(mc.player);
            if (mc.world != null && cam != null) mc.world.removeEntity(FAKE_ID, Entity.RemovalReason.DISCARDED);
        } catch (Throwable ignored) { }
        cam = null;
        savedInput = null;
        savedCamera = null;
    }

    public static void tick(MinecraftClient mc) {
        if (!active) return;
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || cam == null || !p.isAlive() || cam.isRemoved()) {
            cleanup(mc);
            return;
        }
        // поворот камеры = поворот мыши (мышь крутит тело, камера смотрит туда же)
        cam.setYaw(p.getYaw());
        cam.setPitch(p.getPitch());
        cam.setHeadYaw(p.getYaw());
        cam.prevYaw = p.getYaw();
        cam.prevPitch = p.getPitch();

        double speed = ChestBotConfig.freecamSpeed / 10.0;   // блоков/тик
        if (mc.options.sprintKey.isPressed()) speed *= 2.5;
        Vec3d look = Vec3d.fromPolar(0f, p.getYaw());          // горизонтальный вектор «вперёд»
        Vec3d right = new Vec3d(-look.z, 0, look.x);
        Vec3d move = Vec3d.ZERO;
        if (mc.options.forwardKey.isPressed()) move = move.add(Vec3d.fromPolar(p.getPitch(), p.getYaw()));
        if (mc.options.backKey.isPressed()) move = move.subtract(Vec3d.fromPolar(p.getPitch(), p.getYaw()));
        if (mc.options.leftKey.isPressed()) move = move.add(right.multiply(-1));
        if (mc.options.rightKey.isPressed()) move = move.add(right);
        if (mc.options.jumpKey.isPressed()) move = move.add(0, 1, 0);
        if (mc.options.sneakKey.isPressed()) move = move.add(0, -1, 0);
        if (move.lengthSquared() > 1.0e-6) move = move.normalize().multiply(speed);
        cam.prevX = cam.getX(); cam.prevY = cam.getY(); cam.prevZ = cam.getZ();
        cam.setPosition(cam.getX() + move.x, cam.getY() + move.y, cam.getZ() + move.z);
    }
}
