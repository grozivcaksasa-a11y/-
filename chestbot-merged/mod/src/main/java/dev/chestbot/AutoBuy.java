package dev.chestbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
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
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AutoBuy для Fabric 1.21.4: более плавная работа с аукционом при серверных задержках,
 * проверкой смены экрана/слотов, анти-спамом и защитой по бюджету/слотам.
 */
public final class AutoBuy {
    private enum Phase { OPEN, SCAN, CONFIRM, WAIT }

    private static final Pattern NUM = Pattern.compile(
            "(\\d[\\d\\s.,]*)\\s*((?:кк|kk|к|k|м|m)(?![\\p{L}]))?",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final String[] PRICE_WORDS = {"цен", "стоим", "price", "cost", "$", "⛃", "монет", "coins", "руб"};
    private static final String[] CONFIRM_WORDS = {"подтверд", "купить лот", "confirm", "buy", "yes", "✔"};
    private static final String[] CANCEL_WORDS = {"отмен", "назад", "cancel", "back", "✖"};
    private static final String[] REFRESH_WORDS = {"обнов", "refresh", "reload"};

    private static final Random RND = new Random();
    private static final Set<String> tried = new HashSet<>();

    private static Phase phase = Phase.OPEN;
    private static int ticks;
    private static int cooldown;
    private static long spent;
    private static int bought;
    private static long pendingPrice;
    private static int clickedSync = -1;
    private static int openAttempts;

    private AutoBuy() {}

    public static long spent() { return spent; }
    public static int bought() { return bought; }

    private record Rule(String key, boolean byName, long maxPrice) {}

    private static List<Rule> rules() {
        List<Rule> out = new ArrayList<>();
        if (ChestBotConfig.autobuyItems == null || ChestBotConfig.autobuyItems.isBlank()) return out;
        for (String part : ChestBotConfig.autobuyItems.split(",")) {
            int eq = part.lastIndexOf('=');
            if (eq <= 0) continue;
            String key = part.substring(0, eq).trim();
            long price = parsePrice(part.substring(eq + 1));
            if (key.isEmpty() || price <= 0) continue;
            boolean byName = key.toLowerCase(Locale.ROOT).startsWith("name:");
            if (byName) key = key.substring(5).trim();
            else if (!key.contains(":")) key = "minecraft:" + key;
            out.add(new Rule(key.toLowerCase(Locale.ROOT), byName, price));
        }
        return out;
    }

    static long parsePrice(String raw) {
        if (raw == null || raw.isBlank()) return -1;
        String t = raw.replaceAll("§.", "");
        Matcher m = NUM.matcher(t);
        long best = -1;
        while (m.find()) {
            String digits = m.group(1).trim();
            String suf = m.group(2) == null ? "" : m.group(2).toLowerCase(Locale.ROOT);
            try {
                double v;
                if (!suf.isEmpty()) {
                    v = Double.parseDouble(digits.replace(" ", "").replace(',', '.'));
                    v *= switch (suf) {
                        case "к", "k" -> 1_000.0;
                        case "кк", "kk", "м", "m" -> 1_000_000.0;
                        default -> 1.0;
                    };
                } else {
                    String d = digits.replaceAll("[\\s.,]", "");
                    if (d.isEmpty() || d.length() > 15) continue;
                    v = Double.parseDouble(d);
                }
                if (v > 0) best = Math.max(best, (long) v);
            } catch (Exception ignored) { }
        }
        return best;
    }

    static long lotPrice(ItemStack st) {
        LoreComponent lore = st.get(DataComponentTypes.LORE);
        if (lore == null) return -1;
        for (Text line : lore.lines()) {
            String s = line.getString();
            String low = s.toLowerCase(Locale.ROOT);
            for (String w : PRICE_WORDS) {
                if (low.contains(w)) {
                    long p = parsePrice(s);
                    if (p > 0) return p;
                }
            }
        }
        return -1;
    }

    static boolean loreContains(ItemStack st, String what) {
        if (what == null || what.isBlank()) return false;
        LoreComponent lore = st.get(DataComponentTypes.LORE);
        if (lore == null) return false;
        String w = what.toLowerCase(Locale.ROOT);
        for (Text line : lore.lines()) {
            if (line.getString().toLowerCase(Locale.ROOT).contains(w)) return true;
        }
        return false;
    }

    private static Rule match(ItemStack st, List<Rule> rules) {
        String id = Registries.ITEM.getId(st.getItem()).toString().toLowerCase(Locale.ROOT);
        String name = st.getName().getString().toLowerCase(Locale.ROOT);
        for (Rule r : rules) {
            if (r.byName() ? name.contains(r.key()) : id.equals(r.key())) return r;
        }
        return null;
    }

    private static HandledScreen<?> container(MinecraftClient mc) {
        if (mc.currentScreen instanceof HandledScreen<?> hs && !(hs instanceof InventoryScreen)) return hs;
        return null;
    }

    private static boolean nameHas(ItemStack st, String[] words) {
        String n = st.getName().getString().toLowerCase(Locale.ROOT);
        for (String w : words) if (n.contains(w)) return true;
        return false;
    }

    private static void msg(MinecraftClient mc, String s) {
        if (mc.player != null) mc.player.sendMessage(Text.literal(s), true);
    }

    public static void stop(MinecraftClient mc, String why) {
        ChestBotConfig.autobuy = false;
        ChestBotConfig.save();
        phase = Phase.OPEN;
        ticks = 0;
        cooldown = 0;
        openAttempts = 0;
        pendingPrice = 0;
        clickedSync = -1;
        if (mc.player != null) mc.player.sendMessage(Text.literal(why), false);
    }

    public static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (!ChestBotConfig.autobuy || p == null || mc.interactionManager == null || mc.getNetworkHandler() == null) {
            phase = Phase.OPEN;
            ticks = 0;
            cooldown = 0;
            openAttempts = 0;
            return;
        }
        if (ChestBotConfig.parser) return;
        if (mc.currentScreen != null && container(mc) == null) return;

        if (ChestBotConfig.autobuyBudget > 0 && spent >= ChestBotConfig.autobuyBudget) {
            stop(mc, "AutoBuy: бюджет потрачен (" + spent + "), выключен");
            return;
        }
        if (p.getInventory().getEmptySlot() == -1) {
            stop(mc, "AutoBuy: инвентарь полон, выключен");
            return;
        }
        if (cooldown > 0) {
            cooldown--;
            return;
        }

        ticks++;

        switch (phase) {
            case OPEN -> {
                if (container(mc) != null) {
                    phase = Phase.SCAN;
                    ticks = 0;
                    openAttempts = 0;
                    return;
                }
                if (ticks == 1) {
                    if (++openAttempts > 8) {
                        stop(mc, "AutoBuy: не удалось открыть аукцион, выключен");
                        return;
                    }
                    String cmd = ChestBotConfig.autobuyCommand.replaceFirst("^/", "").trim();
                    if (!cmd.isEmpty()) p.networkHandler.sendChatCommand(cmd);
                }
                if (ticks > 80 + RND.nextInt(30)) {
                    ticks = 0;
                }
            }

            case SCAN -> {
                HandledScreen<?> s = container(mc);
                if (s == null) {
                    phase = Phase.OPEN;
                    ticks = 0;
                    return;
                }
                // Даём слотам аукциона прогрузиться после открытия/обновления
                if (ticks < 7 + RND.nextInt(4)) return;

                ScreenHandler h = s.getScreenHandler();
                List<Rule> rules = rules();
                if (rules.isEmpty()) {
                    stop(mc, "AutoBuy: список предметов пуст, выключен");
                    return;
                }

                String me = p.getName().getString();
                Slot refresh = null;

                for (Slot sl : h.slots) {
                    if (sl.inventory instanceof PlayerInventory || !sl.hasStack()) continue;
                    ItemStack st = sl.getStack();
                    if (refresh == null && nameHas(st, REFRESH_WORDS)) refresh = sl;

                    Rule r = match(st, rules);
                    if (r == null) continue;

                    long price = lotPrice(st);
                    if (price <= 0) continue;

                    int count = Math.max(1, st.getCount());
                    long perItem = price / count;
                    if (perItem > r.maxPrice()) continue;
                    if (ChestBotConfig.autobuyBudget > 0 && spent + price > ChestBotConfig.autobuyBudget) continue;
                    if (loreContains(st, me)) continue;

                    String lotKey = Registries.ITEM.getId(st.getItem()) + "|" + st.getName().getString() + "|" + count + "|" + price;
                    if (tried.contains(lotKey)) continue;
                    tried.add(lotKey);

                    msg(mc, "AutoBuy: беру " + st.getName().getString() + " x" + count + " за " + price);
                    mc.interactionManager.clickSlot(h.syncId, sl.id, 0, SlotActionType.PICKUP, p);
                    pendingPrice = price;
                    clickedSync = h.syncId;
                    phase = Phase.CONFIRM;
                    ticks = 0;
                    return;
                }

                int refreshTicks = Math.max(1, ChestBotConfig.autobuyRefresh) * 20 + RND.nextInt(10);
                if (ticks >= refreshTicks) {
                    tried.clear();
                    if (refresh != null) {
                        mc.interactionManager.clickSlot(h.syncId, refresh.id, 0, SlotActionType.PICKUP, p);
                        ticks = 0;
                    } else {
                        p.closeHandledScreen();
                        phase = Phase.OPEN;
                        ticks = 0;
                        cooldown = 10 + RND.nextInt(8);
                    }
                }
            }

            case CONFIRM -> {
                if (ticks < 6 + RND.nextInt(4)) return;
                HandledScreen<?> s = container(mc);
                if (s != null) {
                    ScreenHandler h = s.getScreenHandler();
                    boolean newWindow = h.syncId != clickedSync;
                    if (newWindow) {
                        for (Slot sl : h.slots) {
                            if (sl.inventory instanceof PlayerInventory || !sl.hasStack()) continue;
                            ItemStack st = sl.getStack();
                            if (nameHas(st, CANCEL_WORDS)) continue;

                            boolean green = st.isOf(Items.LIME_STAINED_GLASS_PANE)
                                    || st.isOf(Items.GREEN_STAINED_GLASS_PANE)
                                    || st.isOf(Items.LIME_CONCRETE)
                                    || st.isOf(Items.GREEN_CONCRETE)
                                    || st.isOf(Items.LIME_DYE)
                                    || st.isOf(Items.LIME_WOOL)
                                    || st.isOf(Items.EMERALD_BLOCK);

                            if (green || nameHas(st, CONFIRM_WORDS)) {
                                mc.interactionManager.clickSlot(h.syncId, sl.id, 0, SlotActionType.PICKUP, p);
                                spent += pendingPrice;
                                bought++;
                                msg(mc, "AutoBuy: куплено (" + bought + " шт., потрачено " + spent + ")");
                                phase = Phase.WAIT;
                                ticks = 0;
                                cooldown = 6 + RND.nextInt(6);
                                return;
                            }
                        }
                    }
                }

                // Если окно подтверждения не открылось — даём больше времени перед следующим циклом
                if (ticks > 35) {
                    pendingPrice = 0;
                    phase = Phase.WAIT;
                    ticks = 0;
                    cooldown = 8 + RND.nextInt(6);
                }
            }

            case WAIT -> {
                if (ticks < 16 + RND.nextInt(10)) return;
                phase = container(mc) != null ? Phase.SCAN : Phase.OPEN;
                ticks = 0;
            }
        }
    }
}
