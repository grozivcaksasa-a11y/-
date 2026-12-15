package dev.chestbot;

import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Команда в чате: .search [часть ника]
 * Показывает всех игроков онлайн (по списку игроков) и где они:
 *  - в зоне прогрузки — точные координаты, расстояние и сторона света (видны и невидимки);
 *  - вне зоны — где мы видели игрока в последний раз и сколько времени назад;
 *  - ни разу не видели — просто «вне зоны прогрузки» (сервер не отдаёт клиенту чужие координаты издалека).
 * Сообщение .search на сервер не уходит.
 */
public final class Search {
    private record Seen(double x, double y, double z, long time, String dim) {}

    private static final Map<String, Seen> seen = new HashMap<>();
    private static String lastServer = "";
    private static int tick;

    private Search() {}

    public static void init() {
        ClientSendMessageEvents.ALLOW_CHAT.register(msg -> {
            String m = msg.trim();
            if (!(m.equalsIgnoreCase(".search") || m.toLowerCase(Locale.ROOT).startsWith(".search "))) return true;
            run(MinecraftClient.getInstance(), m.length() > 7 ? m.substring(7).trim() : "");
            return false; // на сервер не отправляем
        });
    }

    /** Запоминаем, где видели игроков (раз в 10 тиков). */
    public static void tick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) { seen.clear(); return; }
        String server = mc.getCurrentServerEntry() == null ? "" : mc.getCurrentServerEntry().address;
        if (!server.equals(lastServer)) { seen.clear(); lastServer = server; }
        if (++tick % 10 != 0) return;
        String dim = mc.world.getRegistryKey().getValue().toString();
        long now = System.currentTimeMillis();
        for (AbstractClientPlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player) continue;
            seen.put(p.getName().getString(), new Seen(p.getX(), p.getY(), p.getZ(), now, dim));
        }
    }

    private static String dir(Vec3d from, double tx, double tz) {
        double dx = tx - from.x, dz = tz - from.z;
        double ang = Math.toDegrees(Math.atan2(dx, -dz)); // 0 = север (-Z), 90 = восток (+X)
        if (ang < 0) ang += 360;
        String[] n = {"север", "северо-восток", "восток", "юго-восток", "юг", "юго-запад", "запад", "северо-запад"};
        return n[(int) Math.round(ang / 45.0) % 8];
    }

    private static String ago(long ms) {
        long s = ms / 1000;
        if (s < 60) return s + " с";
        if (s < 3600) return s / 60 + " мин";
        return s / 3600 + " ч " + (s / 60 % 60) + " мин";
    }

    private static void say(MinecraftClient mc, String s) {
        if (mc.player != null) mc.player.sendMessage(Text.literal(s), false);
    }

    private static void run(MinecraftClient mc, String filter) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;
        String f = filter.toLowerCase(Locale.ROOT);
        String dim = mc.world.getRegistryKey().getValue().toString();
        Vec3d me = mc.player.getPos();
        long now = System.currentTimeMillis();

        // кто в зоне прогрузки (точно)
        Map<String, AbstractClientPlayerEntity> near = new HashMap<>();
        for (AbstractClientPlayerEntity p : mc.world.getPlayers()) near.put(p.getName().getString(), p);

        record Row(String name, double sort, String text) {}
        List<Row> rows = new ArrayList<>();
        int total = 0;
        for (PlayerListEntry e : mc.getNetworkHandler().getPlayerList()) {
            String name = e.getProfile().getName();
            if (name.equals(mc.player.getGameProfile().getName())) continue;
            total++;
            if (!f.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(f)) continue;
            AbstractClientPlayerEntity p = near.get(name);
            if (p != null) {
                double d = p.getPos().distanceTo(me);
                String inv = p.isInvisible() ? " §d[невидимка]" : "";
                rows.add(new Row(name, d, String.format("§a%s§f — §aрядом§f: %.0f %.0f %.0f, %.0f м, на %s%s",
                        name, p.getX(), p.getY(), p.getZ(), d, dir(me, p.getX(), p.getZ()), inv)));
                continue;
            }
            Seen s = seen.get(name);
            if (s != null && s.dim().equals(dim)) {
                double d = Math.sqrt((s.x() - me.x) * (s.x() - me.x) + (s.z() - me.z) * (s.z() - me.z));
                rows.add(new Row(name, 1_000_000 + d, String.format("§e%s§f — видел §e%s назад§f: ~%.0f %.0f %.0f (%.0f м на %s)",
                        name, ago(now - s.time()), s.x(), s.y(), s.z(), d, dir(me, s.x(), s.z()))));
            } else {
                rows.add(new Row(name, 2_000_000, "§7" + name + " — онлайн, вне зоны прогрузки (координат нет)"));
            }
        }
        rows.sort((a, b) -> Double.compare(a.sort(), b.sort()));
        say(mc, "§bSearch§f: игроков онлайн " + total + (f.isEmpty() ? "" : ", найдено по «" + filter + "»: " + rows.size()));
        int n = 0;
        for (Row r : rows) {
            if (n++ >= 40) { say(mc, "§7…и ещё " + (rows.size() - 40) + " (уточни ник: .search ник)"); break; }
            say(mc, " " + r.text());
        }
        if (rows.isEmpty()) say(mc, "§7никого не нашёл");
    }
}
