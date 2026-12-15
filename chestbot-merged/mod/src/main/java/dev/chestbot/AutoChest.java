package dev.chestbot;

import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.EnderChestBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.block.TrappedChestBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Переработанный AutoChest для Fabric 1.21.4:
 * плавный обход сундуков/бочек/шалкеров, учёт КД голограмм, защита от зависаний и быстрый лут.
 */
public final class AutoChest {
    private enum Phase { PICK, MOVE, OPEN, LOOT }

    private static final Random RND = new Random();
    private static final Map<BlockPos, Long> chestCooldownUntil = new HashMap<>();
    private static final Set<BlockPos> blacklisted = new HashSet<>();

    private static Phase phase = Phase.PICK;
    private static BlockPos targetPos;
    private static List<BlockPos> path;
    private static int pathIndex;
    private static int phaseTicks;
    private static int lootedChests;
    private static int stuckTicks;
    private static Vec3d lastPos = Vec3d.ZERO;
    private static int openCooldown;
    private static boolean active;

    private AutoChest() {}

    public static boolean isRunning() {
        return active;
    }

    public static int lootedCount() {
        return lootedChests;
    }

    public static void start(MinecraftClient mc) {
        active = true;
        lootedChests = 0;
        blacklisted.clear();
        resetGoal();
        msg(mc, "AutoChest запущен");
    }

    public static void stop(MinecraftClient mc, String reason) {
        active = false;
        releaseControls(mc);
        resetGoal();
        if (reason != null && !reason.isBlank()) {
            msg(mc, reason);
        }
    }

    private static void resetGoal() {
        phase = Phase.PICK;
        targetPos = null;
        path = null;
        pathIndex = 0;
        phaseTicks = 0;
        stuckTicks = 0;
    }

    private static void releaseControls(MinecraftClient mc) {
        mc.options.forwardKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
        mc.options.sprintKey.setPressed(false);
    }

    private static void msg(MinecraftClient mc, String text) {
        if (mc.player != null) {
            mc.player.sendMessage(Text.literal("§6AutoChest§f: " + text), true);
        }
    }

    private static boolean isContainerBlock(BlockState state) {
        Block b = state.getBlock();
        return b instanceof ChestBlock || b instanceof TrappedChestBlock || b instanceof BarrelBlock || b instanceof ShulkerBoxBlock;
    }

    private static HandledScreen<?> openContainerScreen(MinecraftClient mc) {
        if (mc.currentScreen instanceof HandledScreen<?> hs && !(hs instanceof InventoryScreen)) {
            return hs;
        }
        return null;
    }

    private static boolean isJunkItem(ItemStack stack) {
        if (stack.isEmpty() || !ChestBotConfig.skipJunk) return false;
        String path = Registries.ITEM.getId(stack.getItem()).getPath().toLowerCase(Locale.ROOT);
        for (String raw : ChestBotConfig.junkItems.split("[,;\\s]+")) {
            String token = raw.trim().replace("minecraft:", "").toLowerCase(Locale.ROOT);
            if (!token.isEmpty() && path.contains(token)) return true;
        }
        return false;
    }

    private static void syncHologramTimers(ClientWorld world, ClientPlayerEntity player) {
        if (!ChestBotConfig.serverTimers) return;
        long now = System.currentTimeMillis();
        double maxDistSq = (ChestBotConfig.radius + 16) * (ChestBotConfig.radius + 16);

        for (Entity e : world.getEntities()) {
            if (e.squaredDistanceTo(player) > maxDistSq) continue;
            String text = ChestBotClient.entityText(e);
            if (text == null) continue;
            long sec = ChestBotClient.parseSeconds(text);
            if (sec <= 0) continue;

            BlockPos near = findNearestContainer(world, BlockPos.ofFloored(e.getPos()), 4);
            if (near != null) {
                chestCooldownUntil.put(near, now + sec * 1000L);
            }
        }
    }

    private static BlockPos findNearestContainer(ClientWorld world, BlockPos center, int r) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos pos = center.add(dx, dy, dz);
                    if (!isContainerBlock(world.getBlockState(pos))) continue;
                    double d = pos.getSquaredDistance(center);
                    if (d < bestDist) {
                        bestDist = d;
                        best = pos;
                    }
                }
            }
        }
        return best;
    }

    private static boolean isContainerReady(BlockPos pos, long now) {
        if (blacklisted.contains(pos)) return false;
        Long until = chestCooldownUntil.get(pos);
        if (until == null) return true;
        long aheadMs = Math.max(0, ChestBotConfig.aheadSeconds) * 1000L;
        return now >= (until - aheadMs);
    }

    private static BlockPos findNextTarget(ClientWorld world, ClientPlayerEntity player) {
        int r = Math.max(6, Math.min(64, ChestBotConfig.radius));
        BlockPos origin = player.getBlockPos();
        long now = System.currentTimeMillis();
        List<BlockPos> candidates = new ArrayList<>();

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -Math.min(12, r); dy <= Math.min(12, r); dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos pos = origin.add(dx, dy, dz);
                    if (!isContainerBlock(world.getBlockState(pos))) continue;
                    if (!isContainerReady(pos, now)) continue;
                    if (player.getEyePos().distanceTo(Vec3d.ofCenter(pos)) > r + 2.0) continue;
                    candidates.add(pos);
                }
            }
        }

        if (candidates.isEmpty()) return null;
        candidates.sort(Comparator.comparingDouble(pos -> pos.getSquaredDistance(player.getPos())));
        return candidates.get(0);
    }

    private static void facePoint(ClientPlayerEntity p, Vec3d target) {
        Vec3d d = target.subtract(p.getEyePos());
        double horiz = Math.sqrt(d.x * d.x + d.z * d.z);
        float targetYaw = (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f;
        float targetPitch = MathHelper.clamp((float) -Math.toDegrees(Math.atan2(d.y, horiz)), -90f, 90f);

        float dyaw = MathHelper.wrapDegrees(targetYaw - p.getYaw());
        float dpitch = targetPitch - p.getPitch();
        p.setYaw(p.getYaw() + MathHelper.clamp(dyaw, -28f, 28f));
        p.setPitch(MathHelper.clamp(p.getPitch() + dpitch * 0.5f, -90f, 90f));
    }

    private static Direction hitSide(ClientPlayerEntity p, BlockPos pos) {
        Vec3d dir = p.getEyePos().subtract(Vec3d.ofCenter(pos));
        if (Math.abs(dir.y) > Math.abs(dir.x) && Math.abs(dir.y) > Math.abs(dir.z)) {
            return dir.y > 0 ? Direction.UP : Direction.DOWN;
        }
        if (Math.abs(dir.x) > Math.abs(dir.z)) {
            return dir.x > 0 ? Direction.EAST : Direction.WEST;
        }
        return dir.z > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    public static void tick(MinecraftClient mc) {
        if (!active) return;
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        if (p == null || w == null || mc.interactionManager == null || !p.isAlive()) {
            stop(mc, null);
            return;
        }

        if (ChestBotConfig.maxChests > 0 && lootedChests >= ChestBotConfig.maxChests) {
            stop(mc, "лимит сундуков достигнут (" + lootedChests + ")");
            return;
        }
        if (p.getInventory().getEmptySlot() == -1) {
            stop(mc, "инвентарь полон");
            return;
        }
        if (openCooldown > 0) {
            openCooldown--;
            return;
        }

        syncHologramTimers(w, p);
        phaseTicks++;

        switch (phase) {
            case PICK -> {
                releaseControls(mc);
                targetPos = findNextTarget(w, p);
                if (targetPos == null) {
                    if (phaseTicks > 60) {
                        blacklisted.clear();
                        phaseTicks = 0;
                    }
                    return;
                }
                path = ChestBotConfig.smartRoute
                        ? PathFinder.findBest(w, p.getBlockPos(), Vec3d.ofCenter(targetPos), 2500)
                        : null;
                pathIndex = 0;
                stuckTicks = 0;
                lastPos = p.getPos();
                phase = Phase.MOVE;
                phaseTicks = 0;
            }

            case MOVE -> {
                if (targetPos == null || !isContainerBlock(w.getBlockState(targetPos))) {
                    resetGoal();
                    return;
                }
                double dist = p.getEyePos().distanceTo(Vec3d.ofCenter(targetPos));
                if (dist <= 4.1) {
                    releaseControls(mc);
                    phase = Phase.OPEN;
                    phaseTicks = 0;
                    return;
                }
                if (phaseTicks > 180) {
                    blacklisted.add(targetPos);
                    resetGoal();
                    return;
                }

                if (p.getPos().squaredDistanceTo(lastPos) < 0.0009) {
                    stuckTicks++;
                } else {
                    stuckTicks = 0;
                    lastPos = p.getPos();
                }
                if (stuckTicks > 35) {
                    blacklisted.add(targetPos);
                    resetGoal();
                    return;
                }

                Vec3d stepTarget = Vec3d.ofCenter(targetPos);
                if (path != null && pathIndex < path.size()) {
                    BlockPos node = path.get(pathIndex);
                    stepTarget = new Vec3d(node.getX() + 0.5, node.getY(), node.getZ() + 0.5);
                    if (p.getPos().squaredDistanceTo(stepTarget) < 0.65) {
                        pathIndex++;
                    }
                }

                facePoint(p, stepTarget);
                mc.options.forwardKey.setPressed(true);
                mc.options.sprintKey.setPressed(ChestBotConfig.sprint && dist > 6.0 && !p.isUsingItem());
                mc.options.jumpKey.setPressed(p.isOnGround() && (stepTarget.y - p.getY() > 0.45 || stuckTicks > 12));
            }

            case OPEN -> {
                releaseControls(mc);
                if (targetPos == null || !isContainerBlock(w.getBlockState(targetPos))) {
                    resetGoal();
                    return;
                }
                if (openContainerScreen(mc) != null) {
                    phase = Phase.LOOT;
                    phaseTicks = 0;
                    return;
                }
                if (phaseTicks > 50) {
                    blacklisted.add(targetPos);
                    resetGoal();
                    return;
                }
                if (phaseTicks % 10 == 1) {
                    Vec3d center = Vec3d.ofCenter(targetPos);
                    facePoint(p, center);
                    BlockHitResult hit = new BlockHitResult(center, hitSide(p, targetPos), targetPos, false);
                    mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
                    p.swingHand(Hand.MAIN_HAND);
                }
            }

            case LOOT -> {
                HandledScreen<?> screen = openContainerScreen(mc);
                if (screen == null) {
                    if (phaseTicks > 25) {
                        if (targetPos != null && ChestBotConfig.cooldownSeconds > 0) {
                            chestCooldownUntil.put(targetPos, System.currentTimeMillis() + ChestBotConfig.cooldownSeconds * 1000L);
                        }
                        lootedChests++;
                        openCooldown = Math.max(2, ChestBotConfig.lootDelay) + RND.nextInt(3);
                        resetGoal();
                    }
                    return;
                }

                int delay = Math.max(1, ChestBotConfig.lootDelay) + RND.nextInt(2);
                if (phaseTicks < delay) return;

                ScreenHandler handler = screen.getScreenHandler();
                int containerSlots = handler.slots.size() - 36;
                boolean tookAny = false;

                for (int i = 0; i < Math.max(0, containerSlots); i++) {
                    if (p.getInventory().getEmptySlot() == -1) break;
                    Slot slot = handler.slots.get(i);
                    if (slot.inventory instanceof PlayerInventory || !slot.hasStack()) continue;
                    ItemStack st = slot.getStack();
                    if (isJunkItem(st)) continue;

                    mc.interactionManager.clickSlot(handler.syncId, slot.id, 0, SlotActionType.QUICK_MOVE, p);
                    tookAny = true;
                    phaseTicks = 0;
                    return;
                }

                if (!tookAny || p.getInventory().getEmptySlot() == -1) {
                    if (targetPos != null && ChestBotConfig.cooldownSeconds > 0) {
                        chestCooldownUntil.put(targetPos, System.currentTimeMillis() + ChestBotConfig.cooldownSeconds * 1000L);
                    }
                    lootedChests++;
                    p.closeHandledScreen();
                    openCooldown = Math.max(3, ChestBotConfig.lootDelay + 2) + RND.nextInt(3);
                    resetGoal();
                }
            }
        }
    }
}
