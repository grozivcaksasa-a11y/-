package dev.chestbot;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.EnderChestBlockEntity;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexRendering;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.List;

/**
 * ESP: обводка (свечение) игроков/мобов/предметов сквозь стены и рамки вокруг сундуков/шалкеров.
 * Fullbright и FastEXP тоже тут.
 */
public final class Esp {
    private Esp() {}

    private static final List<BlockEntity> storages = new ArrayList<>();
    private static int scanTicks;

    /** Должна ли сущность светиться (вызывается из MinecraftClientMixin.hasOutline). */
    public static boolean glows(Entity e) {
        if (!ChestBotConfig.esp) return false;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (e == mc.player || e == mc.getCameraEntity()) return false;
        if (e instanceof PlayerEntity) return ChestBotConfig.espPlayers;
        if (e instanceof LivingEntity) return ChestBotConfig.espMobs && !(e instanceof net.minecraft.entity.decoration.ArmorStandEntity);
        if (e instanceof ItemEntity) return ChestBotConfig.espItems;
        return false;
    }

    /** Цвет обводки, или -1 — оставить ванильный. */
    public static int color(Entity e) {
        if (!glows(e)) return -1;
        if (e instanceof PlayerEntity pe) {
            if (ChestBotConfig.isFriend(pe.getName().getString())) return 0x55FF55;
            return pe.isInvisible() ? 0xFF55FF : Theme.a() & 0xFFFFFF;
        }
        if (e instanceof Monster) return 0xFF5544;
        if (e instanceof LivingEntity) return 0x66DD66;
        if (e instanceof ItemEntity ie) {
            Item it = ie.getStack().getItem();
            boolean rare = it == Items.TOTEM_OF_UNDYING || it == Items.ELYTRA || it == Items.NETHERITE_INGOT
                    || it == Items.ENCHANTED_GOLDEN_APPLE || it == Items.DIAMOND || it.toString().contains("netherite")
                    || it.toString().contains("shulker_box");
            return rare ? 0x55FFFF : 0xFFDD55;
        }
        return -1;
    }

    // ---------- тик: FastEXP + поиск сундуков ----------

    public static void tick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) { storages.clear(); return; }

        // FastEXP: убираем задержку правой кнопки, пока в руке пузырёк опыта
        if (ChestBotConfig.fastExp && mc.options.useKey.isPressed() && mc.currentScreen == null
                && (mc.player.getMainHandStack().isOf(Items.EXPERIENCE_BOTTLE) || mc.player.getOffHandStack().isOf(Items.EXPERIENCE_BOTTLE))) {
            mc.itemUseCooldown = 0;
        }

        if (!ChestBotConfig.esp || !ChestBotConfig.espChests) { storages.clear(); return; }
        if (++scanTicks < 20) return;
        scanTicks = 0;
        storages.clear();
        int r = Math.min(mc.options.getClampedViewDistance(), 8);
        int cx = mc.player.getChunkPos().x, cz = mc.player.getChunkPos().z;
        for (int x = cx - r; x <= cx + r; x++) {
            for (int z = cz - r; z <= cz + r; z++) {
                if (!mc.world.getChunkManager().isChunkLoaded(x, z)) continue;
                WorldChunk ch = mc.world.getChunk(x, z);
                for (BlockEntity be : ch.getBlockEntities().values()) {
                    if (be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity
                            || be instanceof ShulkerBoxBlockEntity || be instanceof EnderChestBlockEntity) storages.add(be);
                }
            }
        }
    }

    // ---------- рамки сундуков ----------

    private static void line(MatrixStack.Entry en, VertexConsumer v, Vec3d a, Vec3d b, int rgb, int alpha) {
        Vec3d d = b.subtract(a);
        double len = Math.max(1.0e-4, d.length());
        float nx = (float) (d.x / len), ny = (float) (d.y / len), nz = (float) (d.z / len);
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, bl = rgb & 255;
        v.vertex(en, (float) a.x, (float) a.y, (float) a.z).color(r, g, bl, alpha).normal(en, nx, ny, nz);
        v.vertex(en, (float) b.x, (float) b.y, (float) b.z).color(r, g, bl, alpha).normal(en, nx, ny, nz);
    }

    public static void render(WorldRenderContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!ChestBotConfig.esp || mc.world == null || mc.player == null) return;
        MatrixStack m = ctx.matrixStack();
        VertexConsumerProvider consumers = ctx.consumers();
        Camera cam = ctx.camera();
        if (m == null || consumers == null || cam == null) return;
        Vec3d cp = cam.getPos();
        VertexConsumer lines = consumers.getBuffer(RenderLayer.getLines());

        if (ChestBotConfig.espBoxes || ChestBotConfig.espTracers) {
            float td = ctx.tickCounter().getTickDelta(true);
            Vec3d start = Vec3d.fromPolar(cam.getPitch(), cam.getYaw()).multiply(0.6);
            for (Entity e : mc.world.getEntities()) {
                int c = color(e);
                if (c == -1) continue;
                Vec3d off = e.getLerpedPos(td).subtract(e.getPos());
                Box b = e.getBoundingBox().offset(off).offset(-cp.x, -cp.y, -cp.z);
                if (ChestBotConfig.espBoxes) {
                    VertexRendering.drawBox(m, lines, b, ((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f, 1f);
                }
                if (ChestBotConfig.espTracers && e instanceof LivingEntity) {
                    line(m.peek(), lines, start, b.getCenter(), c, 200);
                }
            }
        }

        if (!ChestBotConfig.espChests || storages.isEmpty()) return;
        for (BlockEntity be : storages) {
            if (be.isRemoved()) continue;
            BlockPos p = be.getPos();
            int c;
            if (be instanceof ShulkerBoxBlockEntity) c = 0xFF55FF;
            else if (be instanceof EnderChestBlockEntity) c = 0xAA55FF;
            else if (be instanceof BarrelBlockEntity) c = 0xC08040;
            else c = 0xFFAA00;
            Box b = new Box(p).contract(0.0625).offset(-cp.x, -cp.y, -cp.z);
            VertexRendering.drawBox(m, lines, b, ((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f, 1f);
        }
    }
}
