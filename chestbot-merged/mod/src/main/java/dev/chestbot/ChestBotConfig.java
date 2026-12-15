package dev.chestbot;

import net.fabricmc.loader.api.FabricLoader;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Настройки мода, лежат в config/chestbot.properties. */
public final class ChestBotConfig {
    // --- лут ---
    public static boolean fastLoot = true;      // быстрый лут: несколько слотов за тик
    public static int lootDelay = 4;            // медленный режим: тиков между кликами
    public static boolean chestV2 = true;        // новый AutoChest (без Flee/Home/Stash); false = старый
    public static String junkItems = "rotten_flesh, poisonous_potato, spider_eye, bone, string, wheat_seeds, stick, dirt, cobblestone, gravel";
    public static boolean skipJunk = false;     // не брать мусор (гнилая плоть, кости и т.п.)
    public static int maxChests = 0;            // сколько сундуков залутать за запуск, 0 = без лимита
    public static int cooldownSeconds = 600;    // КД сундука

    // --- что лутать ---
    public static boolean lootChests = true;
    public static boolean lootTrapped = true;
    public static boolean lootBarrels = true;
    public static boolean lootShulkers = true;
    public static boolean serverTimers = true;  // читать таймеры с голограмм сервера над сундуками
    public static int aheadSeconds = 5;         // приходить к сундуку за столько секунд до конца таймера

    // --- поиск и ходьба ---
    public static int radius = 40;              // радиус поиска сундуков
    public static boolean smartRoute = true;    // выбирать сундук по длине пути, а не по прямой
    public static boolean sprint = false;       // бегать
    public static boolean avoidDanger = true;   // обходить огонь, магму, кактусы, ягоды

    // --- безопасность ---
    public static boolean stopOnDamage = true;
    public static int minHearts = 4;            // стоп если здоровье ниже (в сердцах)
    public static boolean wardenStop = true;
    public static boolean playerStop = false;   // стоп если рядом другой игрок
    public static int playerDistance = 16;
    public static boolean autoEat = true;       // есть еду из хотбара, когда голоден
    public static boolean fleePlayers = false;  // убегать от игроков, а не останавливаться

    public static boolean triggerMobs = false;  // бить враждебных мобов под прицелом
    public static boolean triggerPlayers = false; // бить игроков под прицелом (кроме друзей и своей команды)
    public static boolean onlyCrits = false;    // триггер бьёт только критами (в падении после прыжка)
    public static boolean critJump = true;      // сам подпрыгивать для крита
    public static String friends = "";          // друзья через запятую (добавлять — колёсиком по игроку)

    // --- килаура ---
    public static boolean aura = false;
    public static boolean auraHvh = false;      // false = Legit (плавная, бьёт сама), true = HvH (мгновенная silent-наводка)
    public static boolean auraStrict = true;    // бить только в пределах ванильной дистанции 3.0 (даже если радиус наводки больше)
    public static int auraRange = 30;           // дистанция удара, десятые доли блока
    public static int auraSpeed = 25;           // макс. скорость наводки, градусов за тик
    public static int auraFov = 360;            // поле зрения для выбора цели
    public static int auraMode = 0;             // 0 ближайший, 1 с наименьшим HP, 2 ближе к прицелу
    public static boolean auraPlayers = true;
    public static boolean auraMobs = false;
    public static boolean auraInvis = true;
    public static boolean auraWalls = false;    // бить сквозь блоки
    public static boolean auraCrits = true;
    public static int auraCharge = 95;          // мин. заряд оружия для удара, %
    public static boolean auraWeapon = true;    // сам брать меч/топор из хотбара
    public static boolean auraAirStuck = false;
    public static boolean auraMoveFix = true;
    public static boolean auraPacketSprint = true;
    public static boolean auraHold = false;     // (не используется: аура всегда бьёт сама)

    // --- визуалы ---
    public static boolean hudWatermark = true;
    public static boolean hudTarget = true;
    public static boolean hudStatus = true;
    public static boolean hudArraylist = false;
    public static boolean hudArmor = true, hudBuffs = true, hudDebuffs = true, hudCoords = false, hudInfo = false,
            hudKeys = false, hudInventory = false, hudItems = true;
    public static String hudLayout = "";      // позиции HUD (тащить в чате)
    public static boolean chestTimers = true;   // таймеры над сундуками
    public static boolean viewModel = false;    // ViewModel: положение руки от первого лица
    public static int vmX = 0, vmY = 0, vmZ = 0; // сдвиг, шаг 0.05 блока
    public static int vmRot = 0;                // поворот, шаг 5°
    public static int vmScale = 100;            // размер, %
    // --- автобай ---
    public static boolean autobuy = false;
    public static String autobuyCommand = "ah";
    public static String autobuyItems = "minecraft:totem_of_undying=20000, minecraft:elytra=500000";
    public static int autobuyRefresh = 3;       // секунд между обновлениями аукциона
    public static long autobuyBudget = 0;       // макс. сумма за запуск, 0 = без лимита
    public static boolean autosell = false;
    public static boolean esp = false, espPlayers = true, espMobs = true, espItems = false, espChests = true;
    public static boolean fullbright = false;
    public static boolean seeInvis = false;
    public static int freecamSpeed = 10;          // десятые блока за тик
    public static boolean nametags = false, ntHealth = true, ntDistance = false;
    public static boolean noFireOverlay = true, noWallOverlay = false;
    public static int hudScale = 80;           // размер HUD, %
    public static boolean hudBinds = true, hudCooldowns = true;
    public static boolean noShake = false;
    public static boolean customMenu = true;
    public static boolean autoSprint = false, autoTotem = false, swapKeepHead = true;
    public static int triggerRange = 30; // дистанция триггера, десятые блока
    public static boolean espBoxes = true, espTracers = false;
    public static boolean crosshair = false, crosshairDynamic = true, crosshairDot = false;
    public static int crosshairSize = 5, crosshairGap = 3;
    public static boolean zoom = true;
    public static int zoomFactor = 40;
    public static boolean noHurtCam = false;
    public static boolean pearlMiddle = false;     // колёсико мыши = бросок перла
    public static boolean mace = false, maceAuto = true, maceSwitchBack = true;
    public static int maceMinFall = 3;             // мин. высота падения, блоков
    // Discord Rich Presence
    public static boolean discordRpc = true;
    public static String discordAppId = "1581430819061375028";       // Application ID с discord.com/developers
    public static String rpcName = "Sanya Client";      // подпись при наведении на картинку
    public static String rpcVersion = "1.1";
    public static String rpcDetails = "Version: {version}";
    public static String rpcState = "Branch: Stable";
    public static boolean rpcShowServer = false;  // вместо rpcState писать сервер
    public static String rpcImage = "logo";       // ключ картинки в Art Assets
    public static String rpcButton1 = "Купить", rpcButton1Url = "";
    public static String rpcButton2 = "Telegram", rpcButton2Url = "";
    public static boolean autoMine = false;
    public static String mineServers = "an105-110";   // анархии по кругу, можно диапазон
    public static String mineWarp = "warp mine";
    public static int mineX1, mineY1, mineZ1, mineX2, mineY2, mineZ2; // границы шахты (одинаковые на всех анархиях)
    public static int mineShulkers = 3;      // сколько шалкеров заполнить и остановиться
    public static int mineFull = 80;         // шахта «целая», если заполнена на столько %
    public static int mineDonePercent = 5;   // шахта выкопана, если осталось меньше %
    public static int mineAhead = 15;        // приходить за столько секунд до обновления
    public static int mineResetDefault = 300; // если таймера на голограмме нет — считаем, что обновится через N сек
    public static int mineHopWait = 10;      // сколько ждать переход на анархию
    public static String mineJunk = "stone, cobblestone, deepslate, cobbled_deepslate, andesite, diorite, granite, tuff, "
            + "dirt, gravel, netherrack, calcite, flint, blackstone, basalt, smooth_basalt, sand, sandstone, cobweb";
    public static int aspectMode = 0;     // 0 выкл, 1 4:3, 2 5:4, 3 16:10, 4 16:9, 5 21:9, 6 своё
    public static int aspectCustom = 133; // своё соотношение ×100 (133 = 1.33)
    public static final String[] ASPECT_NAMES = {"выкл", "4:3", "5:4", "16:10", "16:9", "21:9", "своё"};

    /** Выбранное соотношение сторон, или 0 — без растяжки. */
    public static float aspectRatio() {
        return switch (aspectMode) {
            case 1 -> 4f / 3f;
            case 2 -> 5f / 4f;
            case 3 -> 16f / 10f;
            case 4 -> 16f / 9f;
            case 5 -> 21f / 9f;
            case 6 -> aspectCustom / 100f;
            default -> 0f;
        };
    }
    public static boolean fastExp = false;
    public static String autosellCommand = "ah sell {price}";
    public static String autosellItems = "minecraft:diamond=1500";
    public static boolean autosellPerItem = true; // цена за 1 шт. (итог = цена × кол-во)
    public static int autosellMax = 0;            // макс. лотов за запуск, 0 = без лимита
    public static int autosellDelay = 2;          // секунд паузы между лотами
    public static boolean autosellMarket = true;  // цена по парсеру аукциона, если есть
    public static int autosellUndercut = 1;       // на сколько % дешевле самого дешёвого лота
    public static boolean parser = false;
    public static int parserPages = 20;           // сколько страниц /ah листать
    public static int parserDelay = 10;           // тиков ожидания после перелистывания
    public static int swingMode = 0;            // анимация взмаха: 0 ванилла, 1 плавная, 2 слайд, 3 рубка, 4 вращение, 5 1.7, 6 тычок, 7 нормальная, 8 дуга
    public static int swingSpeed = 6;           // длительность взмаха в тиках (6 = ванилла, меньше = быстрее)
    public static int theme = 0;                // 0 розовая, 1 синяя, 2 зелёная, 3 красная, 4 белая

    // --- сдача лута ---
    public static boolean stashEnabled = false;     // после лимита/полного инвентаря сдать лут в эндер на другой анархии
    public static String stashServers = "an505";    // список через запятую, можно диапазон: an500-520
    public static int stashWaitSec = 10;            // сколько ждать переход на анархию
    public static String enderCommand = "";         // команда эндер-сундука (например ec); пусто = искать блок рядом
    public static boolean keepHotbar = true;        // не сдавать хотбар

    // --- смерть ---
    public static boolean homeOnDeath = true;   // после смерти: респавн, /home, лутать дальше
    public static String homeCommand = "home";  // команда без слеша
    public static boolean homeContinue = false; // после /home снова лутать (по умолчанию выключаться)
    public static int homeWaitSec = 5;          // сколько ждать телепорта после команды

    private ChestBotConfig() {}

    public static boolean isFriend(String name) {
        for (String f : friends.split("[,;\\s]+")) if (!f.isBlank() && f.trim().equalsIgnoreCase(name)) return true;
        return false;
    }

    /** Добавить/убрать друга. Возвращает true, если теперь друг. */
    public static boolean toggleFriend(String name) {
        java.util.List<String> list = new java.util.ArrayList<>();
        boolean was = false;
        for (String f : friends.split("[,;\\s]+")) {
            if (f.isBlank()) continue;
            if (f.trim().equalsIgnoreCase(name)) { was = true; continue; }
            list.add(f.trim());
        }
        if (!was) list.add(name);
        friends = String.join(",", list);
        save();
        return !was;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("chestbot.properties");
    }

    private static int i(Properties p, String k, int def, int min, int max) {
        try { return Math.max(min, Math.min(max, Integer.parseInt(p.getProperty(k, "" + def).trim()))); }
        catch (Exception e) { return def; }
    }

    private static boolean b(Properties p, String k, boolean def) {
        String v = p.getProperty(k);
        return v == null ? def : Boolean.parseBoolean(v.trim());
    }

    public static void load() {
        try {
            Path f = file();
            if (!Files.exists(f)) { save(); return; }
            Properties p = new Properties();
            try (java.io.Reader in = Files.newBufferedReader(f, java.nio.charset.StandardCharsets.UTF_8)) { p.load(in); }
            fastLoot = b(p, "fast_loot", fastLoot);
            lootDelay = i(p, "loot_delay", lootDelay, 1, 20);
            skipJunk = b(p, "skip_junk", skipJunk);
            chestV2 = b(p, "chest_v2", chestV2);
            junkItems = p.getProperty("junk_items", junkItems).trim();
            maxChests = i(p, "max_chests", maxChests, 0, 1000);
            cooldownSeconds = i(p, "cooldown_seconds", cooldownSeconds, 10, 86400);
            lootChests = b(p, "loot_chests", lootChests);
            lootTrapped = b(p, "loot_trapped", lootTrapped);
            lootBarrels = b(p, "loot_barrels", lootBarrels);
            lootShulkers = b(p, "loot_shulkers", lootShulkers);
            serverTimers = b(p, "server_timers", serverTimers);
            aheadSeconds = i(p, "ahead_seconds", aheadSeconds, 0, 120);
            radius = i(p, "radius", radius, 8, 64);
            smartRoute = b(p, "smart_route", smartRoute);
            sprint = b(p, "sprint", sprint);
            avoidDanger = b(p, "avoid_danger", avoidDanger);
            stopOnDamage = b(p, "stop_on_damage", stopOnDamage);
            minHearts = i(p, "min_hearts", minHearts, 0, 10);
            wardenStop = b(p, "warden_stop", wardenStop);
            playerStop = b(p, "player_stop", playerStop);
            playerDistance = i(p, "player_distance", playerDistance, 4, 64);
            autoEat = b(p, "auto_eat", autoEat);
            fleePlayers = b(p, "flee_players", fleePlayers);
            homeOnDeath = b(p, "home_on_death", homeOnDeath);
            homeContinue = b(p, "home_continue", homeContinue);
            String hc = p.getProperty("home_command", homeCommand).trim();
            if (hc.startsWith("/")) hc = hc.substring(1);
            if (!hc.isEmpty()) homeCommand = hc;
            homeWaitSec = i(p, "home_wait_seconds", homeWaitSec, 0, 60);
            stashEnabled = b(p, "stash_enabled", stashEnabled);
            hudWatermark = b(p, "hud_watermark", hudWatermark);
            triggerMobs = b(p, "trigger_mobs", triggerMobs);
            triggerPlayers = b(p, "trigger_players", triggerPlayers);
            onlyCrits = b(p, "only_crits", onlyCrits);
            critJump = b(p, "crit_jump", critJump);
            friends = p.getProperty("friends", friends).trim();
            hudTarget = b(p, "hud_target", hudTarget);
            hudStatus = b(p, "hud_status", hudStatus);
            hudArraylist = b(p, "hud_arraylist", hudArraylist);
            hudArmor = b(p, "hud_armor", hudArmor);
            hudBuffs = b(p, "hud_buffs", hudBuffs);
            hudDebuffs = b(p, "hud_debuffs", hudDebuffs);
            hudCoords = b(p, "hud_coords", hudCoords);
            hudInfo = b(p, "hud_info", hudInfo);
            hudKeys = b(p, "hud_keys", hudKeys);
            hudInventory = b(p, "hud_inventory", hudInventory);
            hudItems = b(p, "hud_items", hudItems);
            hudLayout = p.getProperty("hud_layout", hudLayout).trim();
            chestTimers = b(p, "chest_timers", chestTimers);
            theme = i(p, "theme", theme, 0, 4);
            viewModel = b(p, "view_model", viewModel);
            vmX = i(p, "vm_x", vmX, -20, 20);
            vmY = i(p, "vm_y", vmY, -20, 20);
            vmZ = i(p, "vm_z", vmZ, -20, 20);
            vmRot = i(p, "vm_rot", vmRot, -18, 18);
            vmScale = i(p, "vm_scale", vmScale, 30, 200);
            swingMode = i(p, "swing_mode", swingMode, 0, 8);
            autobuy = false; // после перезапуска игры автобай всегда выключен
            autobuyCommand = p.getProperty("autobuy_command", autobuyCommand).trim();
            autobuyItems = p.getProperty("autobuy_items", autobuyItems).trim();
            autobuyRefresh = i(p, "autobuy_refresh_seconds", autobuyRefresh, 1, 60);
            try { autobuyBudget = Math.max(0, Long.parseLong(p.getProperty("autobuy_budget", "" + autobuyBudget).trim())); }
            catch (Exception ignored) { }
            autosell = false; // после перезапуска автоселл всегда выключен
            esp = b(p, "esp", esp);
            espPlayers = b(p, "esp_players", espPlayers);
            espMobs = b(p, "esp_mobs", espMobs);
            espItems = b(p, "esp_items", espItems);
            espChests = b(p, "esp_chests", espChests);
            fullbright = b(p, "fullbright", fullbright);
            seeInvis = b(p, "see_invisible", seeInvis);
            freecamSpeed = i(p, "freecam_speed", freecamSpeed, 2, 40);
            nametags = b(p, "nametags", nametags);
            ntHealth = b(p, "nt_health", ntHealth);
            ntDistance = b(p, "nt_distance", ntDistance);
            noFireOverlay = b(p, "no_fire_overlay", noFireOverlay);
            noWallOverlay = b(p, "no_wall_overlay", noWallOverlay);
            hudScale = i(p, "hud_scale", hudScale, 50, 150);
            hudBinds = b(p, "hud_binds", hudBinds);
            hudCooldowns = b(p, "hud_cooldowns", hudCooldowns);
            noShake = b(p, "no_shake", noShake);
            customMenu = b(p, "custom_menu", customMenu);
            autoSprint = b(p, "auto_sprint", autoSprint);
            autoTotem = b(p, "auto_totem", autoTotem);
            swapKeepHead = b(p, "swap_keep_head", swapKeepHead);
            triggerRange = i(p, "trigger_range", triggerRange, 10, 60);
            espBoxes = b(p, "esp_boxes", espBoxes);
            espTracers = b(p, "esp_tracers", espTracers);
            crosshair = b(p, "crosshair", crosshair);
            crosshairDynamic = b(p, "crosshair_dynamic", crosshairDynamic);
            crosshairDot = b(p, "crosshair_dot", crosshairDot);
            crosshairSize = i(p, "crosshair_size", crosshairSize, 2, 15);
            crosshairGap = i(p, "crosshair_gap", crosshairGap, 0, 10);
            zoom = b(p, "zoom", zoom);
            zoomFactor = i(p, "zoom_factor", zoomFactor, 15, 100);
            noHurtCam = b(p, "no_hurt_cam", noHurtCam);
            pearlMiddle = b(p, "pearl_middle", pearlMiddle);
            mace = b(p, "mace_helper", mace);
            maceAuto = b(p, "mace_auto_hit", maceAuto);
            maceSwitchBack = b(p, "mace_switch_back", maceSwitchBack);
            maceMinFall = i(p, "mace_min_fall", maceMinFall, 1, 30);
            discordRpc = b(p, "discord_rpc", discordRpc);
            String id = p.getProperty("discord_app_id", "").trim();
            if (!id.isEmpty()) discordAppId = id; // пусто в файле — остаётся встроенный ID
            rpcName = p.getProperty("rpc_name", rpcName).trim();
            rpcVersion = p.getProperty("rpc_version", rpcVersion).trim();
            rpcDetails = p.getProperty("rpc_details", rpcDetails).trim();
            rpcState = p.getProperty("rpc_state", rpcState).trim();
            rpcShowServer = b(p, "rpc_show_server", rpcShowServer);
            rpcImage = p.getProperty("rpc_image", rpcImage).trim();
            rpcButton1 = p.getProperty("rpc_button1", rpcButton1).trim();
            rpcButton1Url = p.getProperty("rpc_button1_url", rpcButton1Url).trim();
            rpcButton2 = p.getProperty("rpc_button2", rpcButton2).trim();
            rpcButton2Url = p.getProperty("rpc_button2_url", rpcButton2Url).trim();
            autoMine = false;
            mineServers = p.getProperty("mine_servers", mineServers).trim();
            mineWarp = p.getProperty("mine_warp", mineWarp).trim();
            mineX1 = i(p, "mine_x1", mineX1, -30000000, 30000000);
            mineY1 = i(p, "mine_y1", mineY1, -64, 320);
            mineZ1 = i(p, "mine_z1", mineZ1, -30000000, 30000000);
            mineX2 = i(p, "mine_x2", mineX2, -30000000, 30000000);
            mineY2 = i(p, "mine_y2", mineY2, -64, 320);
            mineZ2 = i(p, "mine_z2", mineZ2, -30000000, 30000000);
            mineShulkers = i(p, "mine_shulkers", mineShulkers, 1, 27);
            mineFull = i(p, "mine_full_percent", mineFull, 10, 100);
            mineDonePercent = i(p, "mine_done_percent", mineDonePercent, 0, 90);
            mineAhead = i(p, "mine_ahead_seconds", mineAhead, 0, 300);
            mineResetDefault = i(p, "mine_reset_seconds", mineResetDefault, 10, 7200);
            mineHopWait = i(p, "mine_hop_wait_seconds", mineHopWait, 2, 120);
            mineJunk = p.getProperty("mine_junk", mineJunk).trim();
            aspectMode = i(p, "aspect_mode", aspectMode, 0, 6);
            aspectCustom = i(p, "aspect_custom", aspectCustom, 50, 300);
            fastExp = b(p, "fast_exp", fastExp);
            autosellCommand = p.getProperty("autosell_command", autosellCommand).trim();
            autosellItems = p.getProperty("autosell_items", autosellItems).trim();
            autosellPerItem = b(p, "autosell_per_item", autosellPerItem);
            autosellMax = i(p, "autosell_max_lots", autosellMax, 0, 100);
            autosellDelay = i(p, "autosell_delay_seconds", autosellDelay, 1, 30);
            autosellMarket = b(p, "autosell_market_price", autosellMarket);
            autosellUndercut = i(p, "autosell_undercut_percent", autosellUndercut, 0, 50);
            parser = false;
            parserPages = i(p, "parser_pages", parserPages, 1, 200);
            parserDelay = i(p, "parser_delay_ticks", parserDelay, 4, 60);
            swingSpeed = i(p, "swing_speed", swingSpeed, 2, 20);
            stashServers = p.getProperty("stash_servers", stashServers).trim();
            stashWaitSec = i(p, "stash_wait_seconds", stashWaitSec, 2, 120);
            enderCommand = p.getProperty("ender_command", enderCommand).trim();
            keepHotbar = b(p, "keep_hotbar", keepHotbar);
            aura = b(p, "aura", aura);
            auraHvh = b(p, "aura_hvh", auraHvh);
            auraStrict = b(p, "aura_strict", auraStrict);
            auraRange = i(p, "aura_range", auraRange, 20, 60);
            auraSpeed = i(p, "aura_speed", auraSpeed, 3, 90);
            auraFov = i(p, "aura_fov", auraFov, 30, 360);
            auraMode = i(p, "aura_mode", auraMode, 0, 2);
            auraPlayers = b(p, "aura_players", auraPlayers);
            auraMobs = b(p, "aura_mobs", auraMobs);
            auraInvis = b(p, "aura_invis", auraInvis);
            auraWalls = b(p, "aura_walls", auraWalls);
            auraCrits = b(p, "aura_crits", auraCrits);
            auraCharge = i(p, "aura_charge", auraCharge, 80, 100);
            auraWeapon = b(p, "aura_weapon", auraWeapon);
            auraHold = b(p, "aura_hold", auraHold);
        } catch (Exception ignored) {
            // оставляем значения по умолчанию
        }
    }

    public static void save() {
        try {
            Properties p = new Properties();
            p.setProperty("fast_loot", "" + fastLoot);
            p.setProperty("loot_delay", "" + lootDelay);
            p.setProperty("skip_junk", "" + skipJunk);
            p.setProperty("chest_v2", "" + chestV2);
            p.setProperty("junk_items", junkItems);
            p.setProperty("max_chests", "" + maxChests);
            p.setProperty("cooldown_seconds", "" + cooldownSeconds);
            p.setProperty("loot_chests", "" + lootChests);
            p.setProperty("loot_trapped", "" + lootTrapped);
            p.setProperty("loot_barrels", "" + lootBarrels);
            p.setProperty("loot_shulkers", "" + lootShulkers);
            p.setProperty("server_timers", "" + serverTimers);
            p.setProperty("ahead_seconds", "" + aheadSeconds);
            p.setProperty("radius", "" + radius);
            p.setProperty("smart_route", "" + smartRoute);
            p.setProperty("sprint", "" + sprint);
            p.setProperty("avoid_danger", "" + avoidDanger);
            p.setProperty("stop_on_damage", "" + stopOnDamage);
            p.setProperty("min_hearts", "" + minHearts);
            p.setProperty("warden_stop", "" + wardenStop);
            p.setProperty("player_stop", "" + playerStop);
            p.setProperty("player_distance", "" + playerDistance);
            p.setProperty("auto_eat", "" + autoEat);
            p.setProperty("flee_players", "" + fleePlayers);
            p.setProperty("home_on_death", "" + homeOnDeath);
            p.setProperty("home_continue", "" + homeContinue);
            p.setProperty("home_command", homeCommand);
            p.setProperty("home_wait_seconds", "" + homeWaitSec);
            p.setProperty("stash_enabled", "" + stashEnabled);
            p.setProperty("hud_watermark", "" + hudWatermark);
            p.setProperty("trigger_mobs", "" + triggerMobs);
            p.setProperty("trigger_players", "" + triggerPlayers);
            p.setProperty("only_crits", "" + onlyCrits);
            p.setProperty("crit_jump", "" + critJump);
            p.setProperty("friends", friends);
            p.setProperty("hud_target", "" + hudTarget);
            p.setProperty("hud_status", "" + hudStatus);
            p.setProperty("hud_arraylist", "" + hudArraylist);
            p.setProperty("hud_armor", "" + hudArmor);
            p.setProperty("hud_buffs", "" + hudBuffs);
            p.setProperty("hud_debuffs", "" + hudDebuffs);
            p.setProperty("hud_coords", "" + hudCoords);
            p.setProperty("hud_info", "" + hudInfo);
            p.setProperty("hud_keys", "" + hudKeys);
            p.setProperty("hud_inventory", "" + hudInventory);
            p.setProperty("hud_items", "" + hudItems);
            p.setProperty("hud_layout", hudLayout);
            p.setProperty("chest_timers", "" + chestTimers);
            p.setProperty("theme", "" + theme);
            p.setProperty("view_model", "" + viewModel);
            p.setProperty("vm_x", "" + vmX);
            p.setProperty("vm_y", "" + vmY);
            p.setProperty("vm_z", "" + vmZ);
            p.setProperty("vm_rot", "" + vmRot);
            p.setProperty("vm_scale", "" + vmScale);
            p.setProperty("swing_mode", "" + swingMode);
            p.setProperty("autobuy_command", autobuyCommand);
            p.setProperty("autobuy_items", autobuyItems);
            p.setProperty("autobuy_refresh_seconds", "" + autobuyRefresh);
            p.setProperty("autobuy_budget", "" + autobuyBudget);
            p.setProperty("autosell_command", autosellCommand);
            p.setProperty("esp", "" + esp);
            p.setProperty("esp_players", "" + espPlayers);
            p.setProperty("esp_mobs", "" + espMobs);
            p.setProperty("esp_items", "" + espItems);
            p.setProperty("esp_chests", "" + espChests);
            p.setProperty("fullbright", "" + fullbright);
            p.setProperty("see_invisible", "" + seeInvis);
            p.setProperty("freecam_speed", "" + freecamSpeed);
            p.setProperty("nametags", "" + nametags);
            p.setProperty("nt_health", "" + ntHealth);
            p.setProperty("nt_distance", "" + ntDistance);
            p.setProperty("no_fire_overlay", "" + noFireOverlay);
            p.setProperty("no_wall_overlay", "" + noWallOverlay);
            p.setProperty("hud_scale", "" + hudScale);
            p.setProperty("hud_binds", "" + hudBinds);
            p.setProperty("hud_cooldowns", "" + hudCooldowns);
            p.setProperty("no_shake", "" + noShake);
            p.setProperty("custom_menu", "" + customMenu);
            p.setProperty("auto_sprint", "" + autoSprint);
            p.setProperty("auto_totem", "" + autoTotem);
            p.setProperty("swap_keep_head", "" + swapKeepHead);
            p.setProperty("trigger_range", "" + triggerRange);
            p.setProperty("esp_boxes", "" + espBoxes);
            p.setProperty("esp_tracers", "" + espTracers);
            p.setProperty("crosshair", "" + crosshair);
            p.setProperty("crosshair_dynamic", "" + crosshairDynamic);
            p.setProperty("crosshair_dot", "" + crosshairDot);
            p.setProperty("crosshair_size", "" + crosshairSize);
            p.setProperty("crosshair_gap", "" + crosshairGap);
            p.setProperty("zoom", "" + zoom);
            p.setProperty("zoom_factor", "" + zoomFactor);
            p.setProperty("no_hurt_cam", "" + noHurtCam);
            p.setProperty("pearl_middle", "" + pearlMiddle);
            p.setProperty("mace_helper", "" + mace);
            p.setProperty("mace_auto_hit", "" + maceAuto);
            p.setProperty("mace_switch_back", "" + maceSwitchBack);
            p.setProperty("mace_min_fall", "" + maceMinFall);
            p.setProperty("discord_rpc", "" + discordRpc);
            p.setProperty("discord_app_id", discordAppId);
            p.setProperty("rpc_name", rpcName);
            p.setProperty("rpc_version", rpcVersion);
            p.setProperty("rpc_details", rpcDetails);
            p.setProperty("rpc_state", rpcState);
            p.setProperty("rpc_show_server", "" + rpcShowServer);
            p.setProperty("rpc_image", rpcImage);
            p.setProperty("rpc_button1", rpcButton1);
            p.setProperty("rpc_button1_url", rpcButton1Url);
            p.setProperty("rpc_button2", rpcButton2);
            p.setProperty("rpc_button2_url", rpcButton2Url);
            p.setProperty("mine_servers", mineServers);
            p.setProperty("mine_warp", mineWarp);
            p.setProperty("mine_x1", "" + mineX1); p.setProperty("mine_y1", "" + mineY1); p.setProperty("mine_z1", "" + mineZ1);
            p.setProperty("mine_x2", "" + mineX2); p.setProperty("mine_y2", "" + mineY2); p.setProperty("mine_z2", "" + mineZ2);
            p.setProperty("mine_shulkers", "" + mineShulkers);
            p.setProperty("mine_full_percent", "" + mineFull);
            p.setProperty("mine_done_percent", "" + mineDonePercent);
            p.setProperty("mine_ahead_seconds", "" + mineAhead);
            p.setProperty("mine_reset_seconds", "" + mineResetDefault);
            p.setProperty("mine_hop_wait_seconds", "" + mineHopWait);
            p.setProperty("mine_junk", mineJunk);
            p.setProperty("aspect_mode", "" + aspectMode);
            p.setProperty("aspect_custom", "" + aspectCustom);
            p.setProperty("fast_exp", "" + fastExp);
            p.setProperty("autosell_items", autosellItems);
            p.setProperty("autosell_per_item", "" + autosellPerItem);
            p.setProperty("autosell_max_lots", "" + autosellMax);
            p.setProperty("autosell_delay_seconds", "" + autosellDelay);
            p.setProperty("autosell_market_price", "" + autosellMarket);
            p.setProperty("autosell_undercut_percent", "" + autosellUndercut);
            p.setProperty("parser_pages", "" + parserPages);
            p.setProperty("parser_delay_ticks", "" + parserDelay);
            p.setProperty("swing_speed", "" + swingSpeed);
            p.setProperty("stash_servers", stashServers);
            p.setProperty("stash_wait_seconds", "" + stashWaitSec);
            p.setProperty("ender_command", enderCommand);
            p.setProperty("keep_hotbar", "" + keepHotbar);
            p.setProperty("aura", "" + aura);
            p.setProperty("aura_hvh", "" + auraHvh);
            p.setProperty("aura_strict", "" + auraStrict);
            p.setProperty("aura_range", "" + auraRange);
            p.setProperty("aura_speed", "" + auraSpeed);
            p.setProperty("aura_fov", "" + auraFov);
            p.setProperty("aura_mode", "" + auraMode);
            p.setProperty("aura_players", "" + auraPlayers);
            p.setProperty("aura_mobs", "" + auraMobs);
            p.setProperty("aura_invis", "" + auraInvis);
            p.setProperty("aura_walls", "" + auraWalls);
            p.setProperty("aura_crits", "" + auraCrits);
            p.setProperty("aura_charge", "" + auraCharge);
            p.setProperty("aura_weapon", "" + auraWeapon);
            p.setProperty("aura_hold", "" + auraHold);
            try (java.io.Writer out = Files.newBufferedWriter(file(), java.nio.charset.StandardCharsets.UTF_8)) {
                p.store(out, "ChestBot settings");
            }
        } catch (Exception ignored) {
        }
    }
}
