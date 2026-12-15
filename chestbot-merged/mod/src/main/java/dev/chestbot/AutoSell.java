package dev.chestbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Автоселл: берёт из инвентаря предметы из списка, кладёт в руку и выставляет на аукцион командой
 * (по умолчанию «/ah sell {price}»). Если сервер открывает окно подтверждения — жмёт «Подтвердить».
 * Список в config/chestbot.properties:
 *   autosell_items=minecraft:diamond=1500, name:Сфера=20000
 * Цена — за 1 штуку (итог = цена × количество), или за весь лот, если autosell_per_item=false.
 */
public final class AutoSell {
    private enum Phase { FIND, HOLD, SELL, WAIT }

    private static final String[] CONFIRM_WORDS = {"подтверд", "выстав", "продать", "confirm", "sell", "yes", "✔"};

    private static Phase phase = Phase.FIND;
    private static int ticks, sold, fails, invIndex = -1;
    private static long price;
    private static ItemStack selling = ItemStack.EMPTY;
    private static final Set<Integer> failed = new HashSet<>();

    private AutoSell() {}

    private record Rule(String key, boolean byName, long price) {}

    private static List<Rule> rules() {
        List<Rule> out = new ArrayList<>();
        for (String part : ChestBotConfig.autosellItems.split(",")) {
            int eq = part.lastIndexOf('=');
            if (eq <= 0) continue;
            String key = part.substring(0, eq).trim();
            String val = part.substring(eq + 1).trim();
            long pr = val.equalsIgnoreCase("auto") ? 0 : AutoBuy.parsePrice(val); // auto = только по рынку
            if (key.isEmpty() || (pr <= 0 && !val.equalsIgnoreCase("auto"))) continue;
            boolean byName = key.toLowerCase(Locale.ROOT).startsWith("name:");
            if (byName) key = key.substring(5).trim();
            else if (!key.contains(":")) key = "minecraft:" + key;
            out.add(new Rule(key.toLowerCase(Locale.ROOT), byName, pr));
        }
        return out;
    }

    private static Rule match(ItemStack st, List<Rule> rules) {
        if (st.isEmpty()) return null;
        String id = Registries.ITEM.getId(st.getItem()).toString().toLowerCase(Locale.ROOT);
        String name = st.getName().getString().toLowerCase(Locale.ROOT);
        for (Rule r : rules) if (r.byName() ? name.contains(r.key()) : id.equals(r.key())) return r;
        return null;
    }

    private static void stop(MinecraftClient mc, String why) {
        ChestBotConfig.autosell = false;
        phase = Phase.FIND; failed.clear(); fails = 0; sold = 0;
        if (mc.player != null) mc.player.sendMessage(Text.literal(why), false);
    }

    private static void msg(MinecraftClient mc, String s) {
        if (mc.player != null) mc.player.sendMessage(Text.literal(s), true);
    }

    private static HandledScreen<?> container(MinecraftClient mc) {
        if (mc.currentScreen instanceof HandledScreen<?> hs && !(hs instanceof InventoryScreen)) return hs;
        return null;
    }

    public static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (!ChestBotConfig.autosell || p == null || mc.interactionManager == null || mc.getNetworkHandler() == null) {
            phase = Phase.FIND; ticks = 0; sold = 0; fails = 0; failed.clear();
            return;
        }
        if (ChestBotConfig.autobuy || ChestBotConfig.parser) return; // не мешаем автобаю и парсеру
        ticks++;
        PlayerInventory inv = p.getInventory();

        switch (phase) {
            case FIND -> {
                if (mc.currentScreen != null) return; // ждём, пока закроются окна
                if (ChestBotConfig.autosellMax > 0 && sold >= ChestBotConfig.autosellMax) {
                    stop(mc, "AutoSell: выставлено лотов: " + sold + ", выключен"); return;
                }
                List<Rule> rules = rules();
                // 0..8 хотбар, 9..35 рюкзак
                for (int i = 0; i < 36; i++) {
                    if (failed.contains(i)) continue;
                    ItemStack st = inv.getStack(i);
                    Rule r = match(st, rules);
                    if (r == null) continue;
                    long market = ChestBotConfig.autosellMarket ? AuctionParser.price(st) : -1;
                    if (market > 0) {
                        // на 1 шт. дешевле самого дешёвого лота (минимум — цена из списка)
                        long under = Math.max(1, market * ChestBotConfig.autosellUndercut / 100);
                        long per = Math.max(Math.max(1, r.price()), market - under);
                        price = per * st.getCount();
                    } else if (r.price() > 0) {
                        price = ChestBotConfig.autosellPerItem ? r.price() * st.getCount() : r.price();
                    } else {
                        failed.add(i); // «auto», но цены с рынка нет — пропускаем
                        continue;
                    }
                    selling = st.copy();
                    if (i < 9) {
                        inv.selectedSlot = i;
                        invIndex = i;
                    } else {
                        // меняем местами с выбранной ячейкой хотбара (в экране инвентаря рюкзак — те же номера 9..35)
                        mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, i, inv.selectedSlot, SlotActionType.SWAP, p);
                        invIndex = inv.selectedSlot;
                    }
                    phase = Phase.HOLD; ticks = 0;
                    return;
                }
                stop(mc, sold > 0 ? "AutoSell: всё выставлено (" + sold + " лотов), выключен" : "AutoSell: нечего продавать, выключен");
            }
            case HOLD -> { // ждём, пока предмет окажется в руке
                if (ticks < 4) return;
                ItemStack hand = p.getMainHandStack();
                if (hand.isEmpty() || !ItemStack.areItemsEqual(hand, selling)) {
                    failed.add(invIndex);
                    phase = Phase.FIND; ticks = 0;
                    return;
                }
                String cmd = ChestBotConfig.autosellCommand.replaceFirst("^/", "").replace("{price}", String.valueOf(price));
                msg(mc, "AutoSell: /" + cmd + "  (" + selling.getName().getString() + " x" + selling.getCount() + ")");
                p.networkHandler.sendChatCommand(cmd);
                phase = Phase.SELL; ticks = 0;
            }
            case SELL -> { // окно подтверждения, если сервер его открывает
                HandledScreen<?> s = container(mc);
                if (s != null && ticks >= 3) {
                    ScreenHandler h = s.getScreenHandler();
                    for (Slot sl : h.slots) {
                        if (sl.inventory instanceof PlayerInventory || !sl.hasStack()) continue;
                        ItemStack st = sl.getStack();
                        String n = st.getName().getString().toLowerCase(Locale.ROOT);
                        boolean green = st.isOf(Items.LIME_STAINED_GLASS_PANE) || st.isOf(Items.GREEN_STAINED_GLASS_PANE)
                                || st.isOf(Items.LIME_CONCRETE) || st.isOf(Items.GREEN_CONCRETE) || st.isOf(Items.LIME_DYE)
                                || st.isOf(Items.LIME_WOOL) || st.isOf(Items.EMERALD_BLOCK);
                        boolean word = false;
                        for (String w : CONFIRM_WORDS) if (n.contains(w)) { word = true; break; }
                        if (green || word) {
                            mc.interactionManager.clickSlot(h.syncId, sl.id, 0, SlotActionType.PICKUP, p);
                            phase = Phase.WAIT; ticks = 0;
                            return;
                        }
                    }
                }
                if (ticks > 20) { phase = Phase.WAIT; ticks = 0; }
            }
            case WAIT -> {
                if (ticks < ChestBotConfig.autosellDelay * 20) return;
                if (container(mc) != null) p.closeHandledScreen();
                // предмет ушёл из руки — значит выставился
                ItemStack hand = p.getMainHandStack();
                if (hand.isEmpty() || !ItemStack.areItemsEqual(hand, selling) || hand.getCount() < selling.getCount()) {
                    sold++; fails = 0;
                } else {
                    failed.add(invIndex);
                    if (++fails >= 3) { stop(mc, "AutoSell: сервер не принимает лоты (лимит лотов или неверная команда), выключен"); return; }
                }
                phase = Phase.FIND; ticks = 0;
            }
        }
    }
}
