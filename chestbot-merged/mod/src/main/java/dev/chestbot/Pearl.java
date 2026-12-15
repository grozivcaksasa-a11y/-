package dev.chestbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;

/**
 * Бросок эндер-перла: по бинду (Управление → ChestBot → «Бросить перл») и, если включена функция Pearl,
 * по нажатию колёсика мыши. Перл берётся из второй руки, хотбара или рюкзака; потом всё возвращается как было.
 */
public final class Pearl {
    private static boolean requested;
    private static int restoreSlot = -1, swapBack = -1, wait;

    private Pearl() {}

    /** Запросить бросок (из бинда или миксина колёсика). */
    public static void request() { requested = true; }

    public static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) { requested = false; restoreSlot = swapBack = -1; return; }
        PlayerInventory inv = p.getInventory();

        // вторая фаза: вернуть слот / предмет
        if (restoreSlot >= 0 || swapBack >= 0) {
            if (--wait > 0) return;
            if (swapBack >= 0) {
                mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, swapBack, inv.selectedSlot, SlotActionType.SWAP, p);
                swapBack = -1;
            }
            if (restoreSlot >= 0) { inv.selectedSlot = restoreSlot; restoreSlot = -1; }
            return;
        }
        if (!requested) return;
        requested = false;
        if (mc.currentScreen != null || p.isUsingItem()) return;

        if (p.getOffHandStack().isOf(Items.ENDER_PEARL) && !p.getMainHandStack().isOf(Items.ENDER_PEARL)) {
            mc.interactionManager.interactItem(p, Hand.OFF_HAND);
            p.swingHand(Hand.OFF_HAND);
            return;
        }
        if (p.getMainHandStack().isOf(Items.ENDER_PEARL)) {
            mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
            p.swingHand(Hand.MAIN_HAND);
            return;
        }
        for (int i = 0; i < 9; i++) {
            if (inv.getStack(i).isOf(Items.ENDER_PEARL)) {
                restoreSlot = inv.selectedSlot;
                inv.selectedSlot = i;
                mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                p.swingHand(Hand.MAIN_HAND);
                wait = 2;
                return;
            }
        }
        for (int i = 9; i < 36; i++) {
            if (inv.getStack(i).isOf(Items.ENDER_PEARL)) {
                // меняем местами с выбранной ячейкой, бросаем, меняем обратно
                mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, i, inv.selectedSlot, SlotActionType.SWAP, p);
                mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                p.swingHand(Hand.MAIN_HAND);
                swapBack = i;
                wait = 2;
                return;
            }
        }
        p.sendMessage(Text.literal("§bPearl§f: нет эндер-перлов"), true);
    }
}
