package dev.chestbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;

/**
 * Mace Helper: когда ты падаешь с высоты (удар булавой растёт с высотой падения) и цель под прицелом —
 * берёт булаву из хотбара, бьёт (если включено «Авто-удар») и возвращает прошлый слот.
 * Высоту падения считает сама: от самой высокой точки с момента отрыва от земли.
 */
public final class MaceHelper {
    private static boolean wasGround = true;
    private static double peakY;
    private static int prevSlot = -1;
    private static boolean hit;

    private MaceHelper() {}

    private static int maceSlot(ClientPlayerEntity p) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getStack(i).isOf(Items.MACE)) return i;
        return -1;
    }

    public static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (!ChestBotConfig.mace || p == null || mc.world == null || mc.interactionManager == null
                || mc.currentScreen != null || ChestBotClient.running) { prevSlot = -1; return; }

        boolean ground = p.isOnGround();
        if (ground) {
            if (!wasGround) hit = false;
            // приземлились — вернуть слот
            if (prevSlot >= 0 && ChestBotConfig.maceSwitchBack) { p.getInventory().selectedSlot = prevSlot; }
            prevSlot = -1;
            peakY = p.getY();
        } else {
            peakY = Math.max(peakY, p.getY());
        }
        wasGround = ground;
        if (ground || hit) return;

        double fall = peakY - p.getY();
        if (fall < ChestBotConfig.maceMinFall || p.getVelocity().y >= 0) return;

        Entity e = mc.targetedEntity;
        if (!(e instanceof LivingEntity le) || !le.isAlive()) return;
        if (e instanceof PlayerEntity pe && (ChestBotConfig.isFriend(pe.getName().getString()) || p.isTeammate(pe))) return;

        int slot = maceSlot(p);
        if (slot < 0) return;
        if (!p.getMainHandStack().isOf(Items.MACE)) {
            if (prevSlot < 0) prevSlot = p.getInventory().selectedSlot;
            p.getInventory().selectedSlot = slot;
            return; // удар на следующем тике — сервер узнает о смене слота
        }
        if (!ChestBotConfig.maceAuto) return;
        if (p.getAttackCooldownProgress(0.5f) < 0.9f) return;
        mc.interactionManager.attackEntity(p, e);
        p.swingHand(Hand.MAIN_HAND);
        hit = true;
    }
}
