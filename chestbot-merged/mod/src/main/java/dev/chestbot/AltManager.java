package dev.chestbot;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.session.ProfileKeys;
import net.minecraft.client.session.Session;
import net.minecraft.util.Uuids;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * Альт-менеджер: список ников (пиратские / оффлайн-аккаунты) в config/chestbot-alts.txt.
 * Вход меняет ник текущей сессии. Работает только на серверах без проверки лицензии.
 */
public final class AltManager {
    public static final List<String> ALTS = new ArrayList<>();
    private static final Random RND = new Random();

    private AltManager() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("chestbot-alts.txt");
    }

    public static boolean valid(String nick) {
        return nick != null && nick.matches("[A-Za-z0-9_]{3,16}");
    }

    public static void load() {
        ALTS.clear();
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                String n = line.trim();
                if (valid(n) && !ALTS.contains(n)) ALTS.add(n);
            }
        } catch (Exception ignored) {
        }
    }

    public static void save() {
        try {
            Files.write(file(), ALTS, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    public static boolean add(String nick) {
        if (!valid(nick) || ALTS.contains(nick)) return false;
        ALTS.add(nick);
        save();
        return true;
    }

    public static void remove(String nick) {
        ALTS.remove(nick);
        save();
    }

    /** Сменить ник сессии на оффлайн-аккаунт. */
    public static void login(String nick) {
        MinecraftClient mc = MinecraftClient.getInstance();
        mc.session = new Session(nick, Uuids.getOfflinePlayerUuid(nick), "0",
                Optional.empty(), Optional.empty(), Session.AccountType.LEGACY);
        // ключи подписи чата от старого аккаунта не подходят к новому нику
        mc.profileKeys = ProfileKeys.MISSING;
    }

    private static final String[] A = {"Dark", "Ice", "Shadow", "Neo", "Pro", "Mega", "Lucky", "Silent", "Red", "Toxic",
            "Fast", "Mr", "Kot", "Vlad", "Max", "Nik", "Zer", "Ghost", "Frost", "Cyber"};
    private static final String[] B = {"Wolf", "Fox", "King", "Boy", "Gamer", "Hunter", "Killer", "Cat", "Snake", "Bear",
            "Pvp", "Miner", "Lord", "Ninja", "Bot", "Star", "Wave", "Rex", "Duck", "Blade"};

    public static String randomNick() {
        String n;
        do {
            n = A[RND.nextInt(A.length)] + (RND.nextBoolean() ? "_" : "") + B[RND.nextInt(B.length)]
                    + (RND.nextInt(3) > 0 ? String.valueOf(RND.nextInt(1000)) : "");
        } while (!valid(n));
        return n;
    }
}
