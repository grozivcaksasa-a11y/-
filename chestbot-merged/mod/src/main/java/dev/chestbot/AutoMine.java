package dev.chestbot;

import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.EnderChestBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AutoMine для Fabric 1.21.4:
 * - сам находит границы шахты (Угол 1 и Угол 2), если они не заданы вручную;
 * - переходит по анархиям / на /warp mine, проверяет заполненность и копает без ручной разметки.
 */
public final class AutoMine {
    private enum State { HOP, WARP, CHECK, MINE, STORE, WAIT_RESET }

    private static State state = State.HOP;
    private static int ticks, idleTicks, stuck, idx, junkCooldown, eatTicks, warpRetries, detectAttempts;
    private static String current;
    private static final Map<String, Long> readyAt = new HashMap<>();
    private static ClientWorld lastWorld;
    private static int worldChangedTick, tickCount;
    private static BlockPos breaking;
    private static List<BlockPos> path;
    private static Vec3d lastPos = Vec3d.ZERO;
    private static Vec3d warpStartPos = Vec3d.ZERO;
    private static List<BlockPos> remaining = new ArrayList<>();
    private static int remainingScan;
    private static final Set<BlockPos> unreachable = new HashSet<>();

    // склад в шалкер
    private static int storePhase;
    private static BlockPos shulkerPos;
    private static int shulkerCountBefore;

    private AutoMine() {}

    private static void msg(MinecraftClient mc, String s, boolean bar) {
        if (mc.player != null) mc.player.sendMessage(Text.literal("§bAutoMine§f: " + s), bar);
    }

    private static void release(MinecraftClient mc) {
        mc.options.forwardKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
        mc.options.sprintKey.setPressed(false);
        mc.options.useKey.setPressed(false);
        mc.options.sneakKey.setPressed(false);
        if (breaking != null && mc.interactionManager != null) mc.interactionManager.cancelBlockBreaking();
        breaking = null;
    }

    public static void stop(MinecraftClient mc, String why) {
        ChestBotConfig.autoMine = false;
        release(mc);
        state = State.HOP;
        ticks = 0;
        warpRetries = 0;
        detectAttempts = 0;
        path = null;
        storePhase = 0;
        msg(mc, why, false);
    }

    private static boolean regionSet() {
        return !(ChestBotConfig.mineX1 == 0 && ChestBotConfig.mineY1 == 0 && ChestBotConfig.mineZ1 == 0
                && ChestBotConfig.mineX2 == 0 && ChestBotConfig.mineY2 == 0 && ChestBotConfig.mineZ2 == 0);
    }

    public static void resetRegion(MinecraftClient mc) {
        ChestBotConfig.mineX1 = ChestBotConfig.mineY1 = ChestBotConfig.mineZ1 = 0;
        ChestBotConfig.mineX2 = ChestBotConfig.mineY2 = ChestBotConfig.mineZ2 = 0;
        ChestBotConfig.save();
        msg(mc, "границы сброшены — при включении найду шахту автоматически", false);
    }

    private static int minX() { return Math.min(ChestBotConfig.mineX1, ChestBotConfig.mineX2); }
    private static int maxX() { return Math.max(ChestBotConfig.mineX1, ChestBotConfig.mineX2); }
    private static int minY() { return Math.min(ChestBotConfig.mineY1, ChestBotConfig.mineY2); }
    private static int maxY() { return Math.max(ChestBotConfig.mineY1, ChestBotConfig.mineY2); }
    private static int minZ() { return Math.min(ChestBotConfig.mineZ1, ChestBotConfig.mineZ2); }
    private static int maxZ() { return Math.max(ChestBotConfig.mineZ1, ChestBotConfig.mineZ2); }

    private static Vec3d center() {
        return new Vec3d((minX() + maxX()) / 2.0 + 0.5, (minY() + maxY()) / 2.0, (minZ() + maxZ()) / 2.0 + 0.5);
    }

    private static boolean nearMine(ClientPlayerEntity p) {
        if (!regionSet()) return false;
        Vec3d c = center();
        double dx = p.getX() - c.x;
        double dz = p.getZ() - c.z;
        double dy = Math.abs(p.getY() - c.y);
        double rad = Math.max(24.0, Math.max(maxX() - minX(), maxZ() - minZ()) * 0.75 + 12.0);
        return Math.sqrt(dx * dx + dz * dz) <= rad && dy <= 32.0;
    }

    private static boolean inRegion(BlockPos p) {
        return p.getX() >= minX() && p.getX() <= maxX() && p.getY() >= minY() && p.getY() <= maxY()
                && p.getZ() >= minZ() && p.getZ() <= maxZ();
    }

    private static boolean isProtectedContainer(Block b) {
        return b instanceof ChestBlock || b instanceof BarrelBlock || b instanceof ShulkerBoxBlock || b instanceof EnderChestBlock;
    }

    private static boolean mineable(ClientWorld w, BlockPos p) {
        BlockState s = w.getBlockState(p);
        if (s.isAir() || !s.getFluidState().isEmpty()) return false;
        if (isProtectedContainer(s.getBlock())) return false;
        float hard = s.getHardness(w, p);
        return hard >= 0 && hard < 50;
    }

    /** Блоки, характерные для шахт (руды, камень, сланец, незерак, обсидиан, древние обломки и т.д.). */
    private static boolean isMineBlock(ClientWorld w, BlockPos p) {
        if (!mineable(w, p)) return false;
        BlockState s = w.getBlockState(p);
        Block b = s.getBlock();
        String id = Registries.BLOCK.getId(b).getPath();
        if (id.contains("ore") || id.contains("debris") || id.contains("raw_") || id.contains("obsidian")) return true;
        return s.isIn(BlockTags.BASE_STONE_OVERWORLD)
                || s.isIn(BlockTags.BASE_STONE_NETHER)
                || b == Blocks.COBBLESTONE || b == Blocks.COBBLED_DEEPSLATE
                || b == Blocks.END_STONE || b == Blocks.SANDSTONE || b == Blocks.RED_SANDSTONE
                || b == Blocks.GRAVEL || b == Blocks.CLAY;
    }

    /**
     * Автоматически определяет Угол 1 и Угол 2 шахты вокруг игрока или голограммы шахты.
     */
    private static boolean detectMineRegion(MinecraftClient mc, ClientPlayerEntity p) {
        ClientWorld w = mc.world;
        if (w == null) return false;

        Vec3d anchor = p.getPos();
        // Если рядом есть голограмма шахты — центрируем поиск ближе к ней
        for (Entity e : w.getEntities()) {
            if (e.getPos().squaredDistanceTo(p.getPos()) > 48 * 48) continue;
            String t = ChestBotClient.entityText(e);
            if (t == null) continue;
            String low = t.toLowerCase(Locale.ROOT);
            if (low.contains("шахт") || low.contains("обнов") || low.contains("mine") || low.contains("reset")) {
                anchor = e.getPos();
                break;
            }
        }

        BlockPos base = BlockPos.ofFloored(anchor);
        BlockPos seed = null;
        double bestDist = Double.MAX_VALUE;
        int rx = 20, ry = 18;

        for (int dx = -rx; dx <= rx; dx++) {
            for (int dy = -ry; dy <= 6; dy++) {
                for (int dz = -rx; dz <= rx; dz++) {
                    BlockPos pos = base.add(dx, dy, dz);
                    if (!isMineBlock(w, pos)) continue;
                    // Предпочитаем блоки с рудой или уходящие вглубь, чтобы не схватить случайный камень декора
                    String id = Registries.BLOCK.getId(w.getBlockState(pos).getBlock()).getPath();
                    boolean isOre = id.contains("ore") || id.contains("debris") || id.contains("raw_");
                    double score = pos.getSquaredDistance(base) - (isOre ? 60.0 : 0.0);
                    if (score < bestDist) {
                        bestDist = score;
                        seed = pos;
                    }
                }
            }
        }
        if (seed == null) return false;

        // Заливка связной области шахтных блоков (ограничена радиусом 24 блока от стартовой точки)
        Set<BlockPos> visited = new HashSet<>();
        Queue<BlockPos> q = new ArrayDeque<>();
        q.add(seed);
        visited.add(seed);

        int x1 = seed.getX(), y1 = seed.getY(), z1 = seed.getZ();
        int x2 = seed.getX(), y2 = seed.getY(), z2 = seed.getZ();

        while (!q.isEmpty() && visited.size() < 25000) {
            BlockPos cur = q.poll();
            if (cur.getX() < x1) x1 = cur.getX();
            if (cur.getY() < y1) y1 = cur.getY();
            if (cur.getZ() < z1) z1 = cur.getZ();
            if (cur.getX() > x2) x2 = cur.getX();
            if (cur.getY() > y2) y2 = cur.getY();
            if (cur.getZ() > z2) z2 = cur.getZ();

            for (Direction dir : Direction.values()) {
                BlockPos nxt = cur.offset(dir);
                if (visited.contains(nxt)) continue;
                if (Math.abs(nxt.getX() - seed.getX()) > 24
                        || Math.abs(nxt.getY() - seed.getY()) > 24
                        || Math.abs(nxt.getZ() - seed.getZ()) > 24) continue;
                if (isMineBlock(w, nxt)) {
                    visited.add(nxt);
                    q.add(nxt);
                }
            }
        }

        // Отсекаем мелкие декоративные кучки камня: настоящая шахта хотя бы 4x3x4
        if ((x2 - x1 + 1) < 4 || (y2 - y1 + 1) < 3 || (z2 - z1 + 1) < 4 || visited.size() < 40) {
            return false;
        }

        ChestBotConfig.mineX1 = x1;
        ChestBotConfig.mineY1 = y1;
        ChestBotConfig.mineZ1 = z1;
        ChestBotConfig.mineX2 = x2;
        ChestBotConfig.mineY2 = y2;
        ChestBotConfig.mineZ2 = z2;
        ChestBotConfig.save();

        msg(mc, "авто-углы шахты: (" + x1 + ", " + y1 + ", " + z1 + ") → (" + x2 + ", " + y2 + ", " + z2 + ")", false);
        return true;
    }

    /** Угол шахты = блок под прицелом (ручная настройка при необходимости). */
    public static void setCorner(MinecraftClient mc, int which) {
        if (mc.crosshairTarget instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) {
            BlockPos p = bh.getBlockPos();
            if (which == 1) {
                ChestBotConfig.mineX1 = p.getX();
                ChestBotConfig.mineY1 = p.getY();
                ChestBotConfig.mineZ1 = p.getZ();
            } else {
                ChestBotConfig.mineX2 = p.getX();
                ChestBotConfig.mineY2 = p.getY();
                ChestBotConfig.mineZ2 = p.getZ();
            }
            ChestBotConfig.save();
            msg(mc, "угол " + which + " = " + p.getX() + " " + p.getY() + " " + p.getZ(), false);
        } else {
            msg(mc, "наведи прицел на блок или просто включи AutoMine — углы определятся сами", false);
        }
    }

    private static List<String> servers() {
        List<String> out = new ArrayList<>();
        for (String s : ChestBotConfig.mineServers.split("[,;\\s]+")) {
            s = s.trim().replaceFirst("^/", "");
            if (s.isEmpty()) continue;
            Matcher m = Pattern.compile("^(\\D*)(\\d+)-(\\d+)$").matcher(s);
            if (m.find()) {
                int a = Integer.parseInt(m.group(2)), b = Integer.parseInt(m.group(3));
                for (int i = Math.min(a, b); i <= Math.max(a, b) && out.size() < 200; i++) {
                    out.add(m.group(1) + i);
                }
            } else {
                out.add(s);
            }
        }
        return out;
    }

    private static String nextServer() {
        List<String> list = servers();
        if (list.isEmpty()) return null;
        long now = System.currentTimeMillis();
        long ahead = ChestBotConfig.mineAhead * 1000L;
        int start = current == null ? -1 : list.indexOf(current);
        for (int i = 1; i <= list.size(); i++) {
            String s = list.get(((start + i) % list.size() + list.size()) % list.size());
            if (s.equals(current) && list.size() > 1) continue;
            Long r = readyAt.get(s);
            if (r == null || r - ahead <= now) return s;
        }
        String best = null;
        long bestT = Long.MAX_VALUE;
        for (String s : list) {
            Long r = readyAt.get(s);
            if (r != null && r < bestT) {
                bestT = r;
                best = s;
            }
        }
        return best;
    }

    public static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        tickCount++;
        if (!ChestBotConfig.autoMine || p == null || mc.world == null || mc.interactionManager == null || mc.getNetworkHandler() == null) {
            if (state != State.HOP || breaking != null) {
                if (p != null) release(mc);
                state = State.HOP;
                ticks = 0;
                warpRetries = 0;
                detectAttempts = 0;
                storePhase = 0;
            }
            lastWorld = mc.world;
            return;
        }
        if (mc.world != lastWorld) {
            lastWorld = mc.world;
            worldChangedTick = tickCount;
            release(mc);
            path = null;
        }
        if (ChestBotClient.running) {
            stop(mc, "выключен: работает AutoChest");
            return;
        }
        if (mc.currentScreen != null && container(mc) == null) return;
        if (!p.isAlive()) return;
        ticks++;

        switch (state) {
            case HOP -> doHop(mc, p);
            case WARP -> doWarp(mc, p);
            case CHECK -> doCheck(mc, p);
            case MINE -> doMine(mc, p);
            case STORE -> doStore(mc, p);
            case WAIT_RESET -> doWaitReset(mc, p);
        }
    }

    private static void go(State s) {
        state = s;
        ticks = 0;
    }

    private static void doHop(MinecraftClient mc, ClientPlayerEntity p) {
        if (ticks == 1) {
            // Если углы не заданы, но мы уже стоим прямо у шахты — пробуем определить углы на месте
            if (!regionSet() && detectMineRegion(mc, p)) {
                warpRetries = 0;
                go(State.CHECK);
                return;
            }
            // Если углы уже известны и игрок рядом с шахтой — копаем сразу без лишнего перехода
            if (current == null && regionSet() && nearMine(p)) {
                warpRetries = 0;
                go(State.CHECK);
                return;
            }
            String next = nextServer();
            if (next == null) {
                // Если список серверов пуст, просто летим на /warp mine текущей анархии
                go(State.WARP);
                return;
            }
            Long r = readyAt.get(next);
            long wait = r == null ? 0 : r - ChestBotConfig.mineAhead * 1000L - System.currentTimeMillis();
            if (wait > 0 && next.equals(current)) {
                go(State.WAIT_RESET);
                return;
            }
            current = next;
            worldChangedTick = -1;
            warpRetries = 0;
            msg(mc, "перехожу на /" + next, true);
            p.networkHandler.sendChatCommand(next);
            return;
        }
        boolean switched = worldChangedTick > 0 && tickCount - worldChangedTick > 50;
        if (switched || ticks > Math.max(3, ChestBotConfig.mineHopWait) * 20) {
            go(State.WARP);
        }
    }

    private static void doWarp(MinecraftClient mc, ClientPlayerEntity p) {
        if (regionSet() && nearMine(p) && ticks > 15) {
            warpRetries = 0;
            go(State.CHECK);
            return;
        }
        if (ticks == 1) {
            warpStartPos = p.getPos();
            String warpCmd = ChestBotConfig.mineWarp.replaceFirst("^/", "").trim();
            if (!warpCmd.isEmpty()) {
                msg(mc, "телепортируюсь: /" + warpCmd, true);
                p.networkHandler.sendChatCommand(warpCmd);
            }
            return;
        }
        if (ticks < 240) {
            boolean teleported = p.getPos().squaredDistanceTo(warpStartPos) > 4.0;
            if (teleported && ticks > 25) {
                if (!regionSet() && detectMineRegion(mc, p)) {
                    warpRetries = 0;
                    go(State.CHECK);
                    return;
                }
                if (regionSet() && nearMine(p)) {
                    warpRetries = 0;
                    go(State.CHECK);
                    return;
                }
            }
            return;
        }

        if (++warpRetries < 2) {
            msg(mc, "повторяю /" + ChestBotConfig.mineWarp.replaceFirst("^/", ""), true);
            ticks = 0;
            return;
        }

        msg(mc, "не нашёл шахту после варпа, пробую следующую анархию", true);
        warpRetries = 0;
        go(State.HOP);
    }

    private static void doWaitReset(MinecraftClient mc, ClientPlayerEntity p) {
        Long r = readyAt.get(current);
        long left = r == null ? 0 : r - ChestBotConfig.mineAhead * 1000L - System.currentTimeMillis();
        if (ticks % 100 == 1) msg(mc, "жду обновления шахты: " + Math.max(0, left / 1000) + " с", true);
        if (left <= 0) go(State.CHECK);
        handleFood(mc, p);
    }

    private static long hologramSeconds(MinecraftClient mc) {
        Vec3d c = center();
        double range = Math.max(48, Math.max(maxX() - minX(), maxZ() - minZ()));
        long best = -1;
        boolean bestKeyword = false;
        for (Entity e : mc.world.getEntities()) {
            if (e.getPos().squaredDistanceTo(c) > range * range) continue;
            String t = ChestBotClient.entityText(e);
            if (t == null) continue;
            long s = ChestBotClient.parseSeconds(t);
            if (s <= 0) continue;
            String low = t.toLowerCase(Locale.ROOT);
            boolean kw = low.contains("шахт") || low.contains("обнов") || low.contains("mine") || low.contains("reset") || low.contains("респ");
            if (best < 0 || (kw && !bestKeyword)) {
                best = s;
                bestKeyword = kw;
            }
        }
        return best;
    }

    private static void doCheck(MinecraftClient mc, ClientPlayerEntity p) {
        if (!regionSet()) {
            if (ticks >= 20 && detectMineRegion(mc, p)) {
                detectAttempts = 0;
                ticks = 0;
                return;
            }
            if (ticks > 80) {
                if (++detectAttempts >= 3) {
                    stop(mc, "не удалось автоматически найти блоки шахты рядом");
                } else {
                    go(State.WARP);
                }
            }
            return;
        }

        if (!nearMine(p)) {
            if (ticks > 40) {
                msg(mc, "игрок далеко от шахты — возвращаюсь на варп", true);
                go(State.WARP);
            }
            return;
        }
        Vec3d c = center();
        if (!mc.world.getChunkManager().isChunkLoaded(MathHelper.floor(c.x) >> 4, MathHelper.floor(c.z) >> 4)) {
            if (ticks > 200) {
                msg(mc, "чанки шахты не прогрузились", true);
                go(State.HOP);
            }
            return;
        }
        if (ticks < 20) return;

        int total = 0, solid = 0;
        for (int x = minX(); x <= maxX(); x++) {
            for (int y = minY(); y <= maxY(); y++) {
                for (int z = minZ(); z <= maxZ(); z++) {
                    total++;
                    if (mineable(mc.world, new BlockPos(x, y, z))) solid++;
                }
            }
        }
        int pct = total == 0 ? 0 : solid * 100 / total;
        long holo = hologramSeconds(mc);

        if (pct >= ChestBotConfig.mineFull) {
            msg(mc, (current != null ? "/" + current + ": " : "") + "шахта целая (" + pct + "%), копаю", false);
            remaining.clear();
            remainingScan = 0;
            unreachable.clear();
            idleTicks = 0;
            path = null;
            go(State.MINE);
        } else {
            long sec = holo > 0 ? holo : ChestBotConfig.mineResetDefault;
            if (current != null) readyAt.put(current, System.currentTimeMillis() + sec * 1000L);
            msg(mc, "шахта выкопана (" + pct + "%), обновится через " + sec + " с — иду дальше", false);
            go(State.HOP);
        }
    }

    private static boolean isJunk(ItemStack st) {
        if (st.isEmpty()) return false;
        String id = Registries.ITEM.getId(st.getItem()).getPath();
        for (String j : ChestBotConfig.mineJunk.split("[,;\\s]+")) {
            j = j.trim().replace("minecraft:", "");
            if (!j.isEmpty() && j.equals(id)) return true;
        }
        return false;
    }

    private static boolean isShulker(ItemStack st) {
        return st.getItem() instanceof BlockItem bi && bi.getBlock() instanceof ShulkerBoxBlock;
    }

    private static int shulkerFill(ItemStack st) {
        ContainerComponent c = st.get(DataComponentTypes.CONTAINER);
        return c == null ? 0 : (int) c.streamNonEmpty().count();
    }

    private static boolean keep(ItemStack st) {
        return st.isEmpty() || isShulker(st) || st.isIn(ItemTags.PICKAXES) || st.isIn(ItemTags.SHOVELS)
                || st.isIn(ItemTags.AXES) || st.isIn(ItemTags.SWORDS) || st.isIn(ItemTags.HOES)
                || st.contains(DataComponentTypes.FOOD) || st.contains(DataComponentTypes.EQUIPPABLE)
                || st.isOf(Items.TOTEM_OF_UNDYING) || st.isOf(Items.ENDER_PEARL);
    }

    private static boolean dropJunk(MinecraftClient mc, ClientPlayerEntity p) {
        if (junkCooldown > 0) {
            junkCooldown--;
            return false;
        }
        if (mc.currentScreen != null) return false;
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            if (!isJunk(inv.getStack(i))) continue;
            int slotId = i < 9 ? 36 + i : i;
            mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, slotId, 1, SlotActionType.THROW, p);
            junkCooldown = 1;
            return true;
        }
        return false;
    }

    private static void handleFood(MinecraftClient mc, ClientPlayerEntity p) {
        if (eatTicks > 0) {
            eatTicks--;
            mc.options.useKey.setPressed(eatTicks > 0 && p.getHungerManager().getFoodLevel() < 20);
            return;
        }
        if (p.getHungerManager().getFoodLevel() > 12) return;
        for (int i = 0; i < 9; i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (st.contains(DataComponentTypes.FOOD)) {
                p.getInventory().selectedSlot = i;
                eatTicks = 45;
                return;
            }
        }
    }

    private static void selectTool(ClientPlayerEntity p, BlockState s) {
        PlayerInventory inv = p.getInventory();
        int best = inv.selectedSlot;
        float bestSpeed = inv.getStack(best).getMiningSpeedMultiplier(s);
        for (int i = 0; i < 9; i++) {
            float sp = inv.getStack(i).getMiningSpeedMultiplier(s);
            if (sp > bestSpeed + 0.01f) {
                bestSpeed = sp;
                best = i;
            }
        }
        inv.selectedSlot = best;
    }

    private static Direction faceTowards(Vec3d eye, BlockPos pos) {
        Vec3d d = eye.subtract(Vec3d.ofCenter(pos));
        double ax = Math.abs(d.x), ay = Math.abs(d.y), az = Math.abs(d.z);
        if (ay >= ax && ay >= az) return d.y > 0 ? Direction.UP : Direction.DOWN;
        if (ax >= az) return d.x > 0 ? Direction.EAST : Direction.WEST;
        return d.z > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private static void lookAt(ClientPlayerEntity p, Vec3d c) {
        Vec3d d = c.subtract(p.getEyePos());
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        p.setYaw((float) (MathHelper.atan2(d.z, d.x) * 57.29577951308232) - 90f);
        p.setPitch((float) -(MathHelper.atan2(d.y, h) * 57.29577951308232));
    }

    private static BlockPos pickInReach(ClientWorld w, ClientPlayerEntity p) {
        Vec3d eye = p.getEyePos();
        BlockPos feet = p.getBlockPos();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        int r = 5;
        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    BlockPos b = feet.add(x, y, z);
                    if (!inRegion(b) || !mineable(w, b)) continue;
                    if (Vec3d.ofCenter(b).distanceTo(eye) > 4.5) continue;
                    double score = Vec3d.ofCenter(b).distanceTo(eye) - b.getY() * 3.0;
                    if (b.equals(feet.down())) score += 1000;
                    if (score < bestScore) {
                        bestScore = score;
                        best = b;
                    }
                }
            }
        }
        return best;
    }

    private static void refreshRemaining(ClientWorld w) {
        remaining = new ArrayList<>();
        for (int x = minX(); x <= maxX(); x++) {
            for (int y = minY(); y <= maxY(); y++) {
                for (int z = minZ(); z <= maxZ(); z++) {
                    BlockPos b = new BlockPos(x, y, z);
                    if (mineable(w, b)) remaining.add(b);
                }
            }
        }
    }

    private static int countShulkers(ClientPlayerEntity p, boolean onlyFull) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (isShulker(st) && (!onlyFull || shulkerFill(st) >= 27)) n++;
        }
        return n;
    }

    private static void doMine(MinecraftClient mc, ClientPlayerEntity p) {
        ClientWorld w = mc.world;
        handleFood(mc, p);
        if (eatTicks > 0) {
            mc.options.forwardKey.setPressed(false);
            mc.options.jumpKey.setPressed(false);
            if (breaking != null) {
                mc.interactionManager.cancelBlockBreaking();
                breaking = null;
            }
            return;
        }

        if (countShulkers(p, true) >= ChestBotConfig.mineShulkers) {
            stop(mc, "заполнено шалкеров: " + ChestBotConfig.mineShulkers + " — продавай, потом включи снова");
            return;
        }
        if (dropJunk(mc, p)) return;
        if (p.getInventory().getEmptySlot() == -1) {
            release(mc);
            storePhase = 0;
            go(State.STORE);
            return;
        }

        if (breaking != null) {
            if (!mineable(w, breaking) || Vec3d.ofCenter(breaking).distanceTo(p.getEyePos()) > 5.0) {
                breaking = null;
            } else {
                BlockState s = w.getBlockState(breaking);
                selectTool(p, s);
                lookAt(p, Vec3d.ofCenter(breaking));
                mc.interactionManager.updateBlockBreakingProgress(breaking, faceTowards(p.getEyePos(), breaking));
                p.swingHand(Hand.MAIN_HAND);
                return;
            }
        }

        BlockPos next = pickInReach(w, p);
        if (next != null) {
            mc.options.forwardKey.setPressed(false);
            mc.options.jumpKey.setPressed(false);
            path = null;
            idleTicks = 0;
            breaking = next;
            selectTool(p, w.getBlockState(next));
            lookAt(p, Vec3d.ofCenter(next));
            mc.interactionManager.attackBlock(next, faceTowards(p.getEyePos(), next));
            p.swingHand(Hand.MAIN_HAND);
            return;
        }

        if (--remainingScan <= 0) {
            refreshRemaining(w);
            remainingScan = 40;
        }
        int total = (maxX() - minX() + 1) * (maxY() - minY() + 1) * (maxZ() - minZ() + 1);
        int left = 0;
        for (BlockPos b : remaining) if (!unreachable.contains(b)) left++;

        if (left == 0 || left * 100 / Math.max(1, total) < ChestBotConfig.mineDonePercent || idleTicks > 20 * 40) {
            release(mc);
            long holo = hologramSeconds(mc);
            long sec = holo > 0 ? holo : ChestBotConfig.mineResetDefault;
            if (current != null) readyAt.put(current, System.currentTimeMillis() + sec * 1000L);
            msg(mc, "шахта выкопана, обновится через " + sec + " с — дальше", false);
            go(State.HOP);
            return;
        }

        idleTicks++;
        if (path == null || idx >= path.size()) {
            BlockPos goal = null;
            double bd = Double.MAX_VALUE;
            for (BlockPos b : remaining) {
                if (unreachable.contains(b) || !mineable(w, b)) continue;
                double d = b.getSquaredDistance(p.getPos());
                if (d < bd) {
                    bd = d;
                    goal = b;
                }
            }
            if (goal == null) {
                remainingScan = 0;
                return;
            }
            path = PathFinder.findBest(w, p.getBlockPos(), Vec3d.ofCenter(goal), 4000);
            idx = 0;
            if (path == null || path.isEmpty()) {
                unreachable.add(goal);
                path = null;
                return;
            }
        }
        walk(mc, p);
    }

    private static void walk(MinecraftClient mc, ClientPlayerEntity p) {
        if (p.getPos().squaredDistanceTo(lastPos) < 0.0004) stuck++;
        else stuck = 0;
        lastPos = p.getPos();
        if (stuck > 30) {
            stuck = 0;
            path = null;
            release(mc);
            return;
        }
        BlockPos n = path.get(idx);
        double dx = n.getX() + 0.5 - p.getX(), dz = n.getZ() + 0.5 - p.getZ();
        if (dx * dx + dz * dz < 0.12 && Math.abs(p.getY() - n.getY()) < 1.2) {
            idx++;
            return;
        }
        p.setYaw((float) (MathHelper.atan2(dz, dx) * 57.29577951308232) - 90f);
        p.setPitch(10f);
        mc.options.forwardKey.setPressed(true);
        mc.options.jumpKey.setPressed(p.isOnGround() && (n.getY() > p.getBlockY() || stuck > 8));
    }

    private static HandledScreen<?> container(MinecraftClient mc) {
        if (mc.currentScreen instanceof HandledScreen<?> hs && !(hs instanceof InventoryScreen)) return hs;
        return null;
    }

    private static void doStore(MinecraftClient mc, ClientPlayerEntity p) {
        ClientWorld w = mc.world;
        PlayerInventory inv = p.getInventory();
        switch (storePhase) {
            case 0 -> {
                int slot = -1;
                for (int i = 0; i < 36; i++) {
                    ItemStack st = inv.getStack(i);
                    if (isShulker(st) && shulkerFill(st) < 27) {
                        slot = i;
                        break;
                    }
                }
                if (slot == -1) {
                    stop(mc, "нет пустых шалкеров, а инвентарь полон — продавай");
                    return;
                }
                shulkerCountBefore = countShulkers(p, false);
                if (slot < 9) {
                    inv.selectedSlot = slot;
                } else {
                    int hb = 8;
                    for (int i = 8; i >= 0; i--) {
                        ItemStack h = inv.getStack(i);
                        if (h.isEmpty() || !keep(h) || isShulker(h)) {
                            hb = i;
                            break;
                        }
                    }
                    mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, slot, hb, SlotActionType.SWAP, p);
                    inv.selectedSlot = hb;
                }
                storePhase = 1;
                ticks = 0;
            }
            case 1 -> {
                if (ticks < 4) return;
                BlockPos feet = p.getBlockPos();
                shulkerPos = null;
                for (Direction d : Direction.Type.HORIZONTAL) {
                    BlockPos c = feet.offset(d);
                    if (w.getBlockState(c).isAir() && w.getBlockState(c.up()).isAir()
                            && !w.getBlockState(c.down()).getCollisionShape(w, c.down()).isEmpty()
                            && !isProtectedContainer(w.getBlockState(c.down()).getBlock())) {
                        shulkerPos = c;
                        break;
                    }
                }
                if (shulkerPos == null) {
                    if (ticks % 20 == 0) {
                        p.setYaw(p.getYaw() + 45f);
                        mc.options.forwardKey.setPressed(true);
                    } else if (ticks % 20 == 8) {
                        mc.options.forwardKey.setPressed(false);
                    }
                    if (ticks > 160) {
                        release(mc);
                        stop(mc, "некуда безопасно поставить шалкер");
                    }
                    return;
                }
                if (!isShulker(p.getMainHandStack())) {
                    storePhase = 0;
                    return;
                }
                BlockPos below = shulkerPos.down();
                Vec3d hit = new Vec3d(below.getX() + 0.5, below.getY() + 1.0, below.getZ() + 0.5);
                lookAt(p, hit);
                mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(hit, Direction.UP, below, false));
                p.swingHand(Hand.MAIN_HAND);
                storePhase = 2;
                ticks = 0;
            }
            case 2 -> {
                if (ticks < 4) return;
                if (!(w.getBlockState(shulkerPos).getBlock() instanceof ShulkerBoxBlock)) {
                    if (ticks > 40) {
                        storePhase = 1;
                        ticks = 0;
                    }
                    return;
                }
                if (container(mc) != null) {
                    storePhase = 3;
                    ticks = 0;
                    return;
                }
                if (ticks % 20 == 5) {
                    Vec3d c = Vec3d.ofCenter(shulkerPos);
                    lookAt(p, c);
                    mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(c, Direction.UP, shulkerPos, false));
                }
                if (ticks > 120) {
                    storePhase = 4;
                    ticks = 0;
                }
            }
            case 3 -> {
                HandledScreen<?> s = container(mc);
                if (s == null) {
                    storePhase = 4;
                    ticks = 0;
                    return;
                }
                if (ticks < 3) return;
                ScreenHandler h = s.getScreenHandler();
                int moved = 0;
                for (Slot sl : h.slots) {
                    if (!(sl.inventory instanceof PlayerInventory) || !sl.hasStack()) continue;
                    ItemStack st = sl.getStack();
                    if (keep(st) || isJunk(st)) continue;
                    mc.interactionManager.clickSlot(h.syncId, sl.id, 0, SlotActionType.QUICK_MOVE, p);
                    if (++moved >= 6) break;
                }
                if (moved > 0 && ticks < 60) return;
                p.closeHandledScreen();
                storePhase = 4;
                ticks = 0;
            }
            case 4 -> {
                if (container(mc) != null) {
                    p.closeHandledScreen();
                    return;
                }
                if (!(w.getBlockState(shulkerPos).getBlock() instanceof ShulkerBoxBlock)) {
                    storePhase = 5;
                    ticks = 0;
                    return;
                }
                BlockState st = w.getBlockState(shulkerPos);
                selectTool(p, st);
                lookAt(p, Vec3d.ofCenter(shulkerPos));
                if (ticks == 1) mc.interactionManager.attackBlock(shulkerPos, faceTowards(p.getEyePos(), shulkerPos));
                else mc.interactionManager.updateBlockBreakingProgress(shulkerPos, faceTowards(p.getEyePos(), shulkerPos));
                p.swingHand(Hand.MAIN_HAND);
                if (ticks > 200) stop(mc, "не получается сломать шалкер");
            }
            case 5 -> {
                if (countShulkers(p, false) >= shulkerCountBefore) {
                    release(mc);
                    msg(mc, "сложил в шалкер (полных: " + countShulkers(p, true) + "/" + ChestBotConfig.mineShulkers + ")", true);
                    path = null;
                    go(State.MINE);
                    return;
                }
                ItemEntity item = null;
                for (Entity e : w.getEntities()) {
                    if (e instanceof ItemEntity ie && isShulker(ie.getStack()) && ie.squaredDistanceTo(Vec3d.ofCenter(shulkerPos)) < 16) {
                        item = ie;
                        break;
                    }
                }
                if (item != null) {
                    double dx = item.getX() - p.getX(), dz = item.getZ() - p.getZ();
                    p.setYaw((float) (MathHelper.atan2(dz, dx) * 57.29577951308232) - 90f);
                    mc.options.forwardKey.setPressed(dx * dx + dz * dz > 0.2);
                }
                if (ticks > 200) {
                    release(mc);
                    msg(mc, "шалкер не подобрался!", false);
                    go(State.MINE);
                }
            }
        }
    }
}
