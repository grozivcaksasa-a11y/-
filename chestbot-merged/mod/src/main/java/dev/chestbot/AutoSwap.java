package dev.chestbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;

/**
 * AutoTotem / AutoSwap:
 *  - если во второй руке нет тотема (сработал) — кладёт туда новый тотем из инвентаря («тотем на тотем»);
 *  - по клавише меняет вторую руку: тотем -> голова игрока, голова -> тотем.
 */
public final class AutoSwap {
    private static boolean swapRequested;
    private static int cooldown;

    private AutoSwap() {}

    public static void request() { swapRequested = true; }

    private static boolean isTotem(ItemStack s) { return s.isOf(Items.TOTEM_OF_UNDYING); }
    private static boolean isHead(ItemStack s) { return s.isOf(Items.PLAYER_HEAD); }

    /** Первый слот инвентаря (хотбар и основной) с подходящим предметом, или -1. */
    private static int find(PlayerInventory inv, boolean head) {
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (head ? isHead(s) : isTotem(s)) return i;
        }
        return -1;
    }

    /** Меняем предмет из слота инвентаря с предметом второй руки. */
    private static void swapOffhand(MinecraftClient mc, ClientPlayerEntity p, int invIndex) {
        int slotId = invIndex < 9 ? 36 + invIndex : invIndex;
        mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, slotId, 40, SlotActionType.SWAP, p);
    }

    public static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null || mc.getNetworkHandler() == null || !p.isAlive()) {
            swapRequested = false;
            return;
        }
        if (cooldown > 0) { cooldown--; return; }
        if (mc.currentScreen != null) return;

        PlayerInventory inv = p.getInventory();
        ItemStack off = p.getOffHandStack();

        // ручной обмен: тотем <-> голова
        if (swapRequested) {
            swapRequested = false;
            boolean wantHead = isTotem(off) || !isHead(off);
            if (isHead(off)) wantHead = false;
            int idx = find(inv, wantHead);
            if (idx < 0) {
                p.sendMessage(Text.literal(wantHead ? "AutoSwap: нет головы игрока в инвентаре" : "AutoSwap: нет тотема в инвентаре"), true);
                return;
            }
            swapOffhand(mc, p, idx);
            cooldown = 2;
            return;
        }

        // авто-тотем: во второй руке пусто или не тотем — возвращаем тотем (голову, выбранную вручную, не трогаем)
        if (ChestBotConfig.autoTotem && !isTotem(off) && !(isHead(off) && ChestBotConfig.swapKeepHead)) {
            int idx = find(inv, false);
            if (idx >= 0) {
                swapOffhand(mc, p, idx);
                cooldown = 2;
            }
        }
    }

    /** AutoSprint: бежим, пока зажат «вперёд». */
    public static void sprint(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (!ChestBotConfig.autoSprint || p == null || ChestBotClient.running) return;
        if (mc.currentScreen != null || p.isSneaking() || p.isUsingItem() || p.isTouchingWater()) return;
        if (p.getHungerManager().getFoodLevel() <= 6 && !p.getAbilities().allowFlying) return;
        if (mc.options.forwardKey.isPressed() && !p.horizontalCollision) p.setSprinting(true);
    }
}
