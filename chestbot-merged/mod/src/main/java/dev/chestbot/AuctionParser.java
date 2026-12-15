package dev.chestbot;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Парсер аукциона: открывает /ah, листает страницы и запоминает минимальную цену за 1 шт. по каждому предмету.
 * Результат сохраняется в config/chestbot-prices.properties и используется автоселлом
 * (выставить чуть дешевле самого дешёвого лота).
 */
public final class AuctionParser {
    private enum Phase { OPEN, READ, NEXT }

    private static final String[] NEXT_WORDS = {"след", "вперёд", "вперед", "далее", "next", "→", "»", ">>"};

    private static Phase phase = Phase.OPEN;
    private static int ticks, page, lots, sameCount;
    private static String lastSignature = "";
    private static final Map<String, Long> scan = new HashMap<>();
    private static final Map<String, Long> prices = new HashMap<>();
    private static boolean loaded;

    private AuctionParser() {}

    /** Ключ предмета: «minecraft:diamond» или «name:сфера бога», если у предмета своё название. */
    public static String key(ItemStack st) {
        if (st.contains(DataComponentTypes.CUSTOM_NAME)) {
            return "name:" + st.getName().getString().replaceAll("§.", "").trim().toLowerCase(Locale.ROOT);
        }
        return Registries.ITEM.getId(st.getItem()).toString();
    }

    /** Минимальная цена за 1 шт. с последнего парса, или -1. */
    public static long price(ItemStack st) {
        load();
        Long v = prices.get(key(st));
        return v == null ? -1 : v;
    }

    public static int known() { load(); return prices.size(); }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("chestbot-prices.properties");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        Path f = file();
        if (!Files.exists(f)) return;
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            Properties p = new Properties();
            p.load(r);
            for (String k : p.stringPropertyNames()) {
                try { prices.put(k, Long.parseLong(p.getProperty(k).trim())); } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
    }

    private static void save() {
        try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) {
            Properties p = new Properties();
            for (Map.Entry<String, Long> e : prices.entrySet()) p.setProperty(e.getKey(), "" + e.getValue());
            p.store(w, "ChestBot: мин. цена за 1 шт. на аукционе");
        } catch (Exception ignored) { }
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

    private static void finish(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        load();
        prices.putAll(scan); // свежие цены поверх старых
        save();
        ChestBotConfig.parser = false;
        if (p != null) {
            if (container(mc) != null) p.closeHandledScreen();
            p.sendMessage(Text.literal("§bParser§f: страниц " + page + ", лотов " + lots + ", предметов " + scan.size()), false);
            List<Map.Entry<String, Long>> list = new ArrayList<>(scan.entrySet());
            list.sort(Map.Entry.<String, Long>comparingByValue().reversed());
            int n = 0;
            for (Map.Entry<String, Long> e : list) {
                if (n++ >= 10) { p.sendMessage(Text.literal("§7…полный список: config/chestbot-prices.properties"), false); break; }
                p.sendMessage(Text.literal("§7 " + e.getKey().replace("minecraft:", "") + " §f— §a" + e.getValue() + " §7/шт."), false);
            }
        }
        reset();
    }

    private static void reset() {
        phase = Phase.OPEN; ticks = 0; page = 0; lots = 0; sameCount = 0;
        lastSignature = "";
        scan.clear();
    }

    public static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (!ChestBotConfig.parser || p == null || mc.interactionManager == null || mc.getNetworkHandler() == null) {
            if (page > 0 || !scan.isEmpty()) reset();
            return;
        }
        if (mc.currentScreen != null && container(mc) == null) return; // открыт чат/меню
        ticks++;
        String me = p.getGameProfile().getName();

        switch (phase) {
            case OPEN -> {
                if (container(mc) != null && ticks > 2) { phase = Phase.READ; ticks = 0; return; }
                if (ticks == 1) p.networkHandler.sendChatCommand(ChestBotConfig.autobuyCommand.replaceFirst("^/", ""));
                if (ticks > 80) {
                    ChestBotConfig.parser = false;
                    p.sendMessage(Text.literal("Parser: аукцион не открылся (команда /" + ChestBotConfig.autobuyCommand + ")"), false);
                    reset();
                }
            }
            case READ -> {
                HandledScreen<?> s = container(mc);
                if (s == null) { finish(mc); return; }
                if (ticks < 6) return; // ждём прогрузки страницы
                ScreenHandler h = s.getScreenHandler();
                StringBuilder sig = new StringBuilder();
                Slot next = null;
                int found = 0;
                Map<String, Long> pageMin = new HashMap<>();
                for (Slot sl : h.slots) {
                    if (sl.inventory instanceof PlayerInventory || !sl.hasStack()) continue;
                    ItemStack st = sl.getStack();
                    long price = AutoBuy.lotPrice(st);
                    if (price <= 0) {
                        if (next == null && nameHas(st, NEXT_WORDS)) next = sl;
                        continue;
                    }
                    if (AutoBuy.loreContains(st, me)) continue; // свои лоты не считаем
                    long per = Math.max(1, price / Math.max(1, st.getCount()));
                    String k = key(st);
                    pageMin.merge(k, per, Math::min);
                    sig.append(sl.id).append(k).append(price).append(';');
                    found++;
                }
                String signature = sig.toString();
                if (signature.equals(lastSignature)) {
                    // страница не сменилась
                    if (++sameCount >= 3) { finish(mc); return; }
                    phase = Phase.NEXT; ticks = 0;
                    return;
                }
                sameCount = 0;
                lastSignature = signature;
                page++;
                lots += found;
                for (Map.Entry<String, Long> e : pageMin.entrySet()) scan.merge(e.getKey(), e.getValue(), Math::min);
                if (p != null) p.sendMessage(Text.literal("Parser: стр. " + page + ", лотов " + lots + ", предметов " + scan.size()), true);
                if (next == null || page >= ChestBotConfig.parserPages) { finish(mc); return; }
                mc.interactionManager.clickSlot(h.syncId, next.id, 0, SlotActionType.PICKUP, p);
                phase = Phase.NEXT; ticks = 0;
            }
            case NEXT -> {
                if (ticks < ChestBotConfig.parserDelay) return;
                phase = Phase.READ; ticks = 6; // сразу читаем
                if (container(mc) == null) finish(mc);
            }
        }
    }
}
