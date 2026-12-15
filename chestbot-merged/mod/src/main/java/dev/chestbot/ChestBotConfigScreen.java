package dev.chestbot;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

/**
 * Меню (Right Shift) в стиле ClickGUI: колонки категорий, в каждой — функции (AutoChest, KillAura, ESP...).
 * ЛКМ по функции — раскрыть/свернуть её настройки снизу, ПКМ или ЛКМ по переключателю — вкл/выкл.
 * В настройках: ЛКМ — вкл/выкл или +, ПКМ — −, колесо — изменить число. Колесо над колонкой — прокрутка.
 */
public class ChestBotConfigScreen extends Screen {
    private static final Style MENU = Theme.FONT;
    private static final Style TITLE = Theme.TITLE;

    private static final String[] SWING_NAMES = {"Ванилла", "Плавная", "Слайд", "Рубка", "Вращение", "1.7", "Тычок", "Нормальная", "Дуга"};
    private static final int COL_W = 124;
    private static final int GAP = 8;
    private static final int HEADER_H = 21;
    private static final int MOD_H = 19;
    private static final int ROW_H = 16;

    private static final int BG = 0x0A0A0E;
    private static final int HEADER_BG = 0x111116;
    private static final int MOD_BG = 0x0E0E13;
    private static final int SET_BG = 0x070709;
    private static final int TEXT = 0xE6E6EA;
    private static final int TEXT_OFF = 0x9C9CA8;

    // ---------- настройки (строки внутри функции) ----------

    private abstract static class Row {
        final String name;
        Row(String name) { this.name = name; }
        abstract boolean on();
        abstract String value();
        abstract void click(int button);
        abstract void scroll(double amount);
    }

    private static final class Toggle extends Row {
        final BooleanSupplier get; final Consumer<Boolean> set;
        Toggle(String n, BooleanSupplier g, Consumer<Boolean> s) { super(n); get = g; set = s; }
        boolean on() { return get.getAsBoolean(); }
        String value() { return null; }
        void click(int button) { set.accept(!get.getAsBoolean()); }
        void scroll(double amount) { set.accept(amount > 0); }
    }

    private static final class Num extends Row {
        final IntSupplier get; final IntConsumer set; final int step, min, max; final IntFunction<String> fmt;
        Num(String n, IntSupplier g, IntConsumer s, int step, int min, int max, IntFunction<String> fmt) {
            super(n); get = g; set = s; this.step = step; this.min = min; this.max = max; this.fmt = fmt;
        }
        boolean on() { return false; }
        String value() { return fmt.apply(get.getAsInt()); }
        void click(int button) { add(button == 1 ? -step : step); }
        void scroll(double amount) { add(amount > 0 ? step : -step); }
        float fraction() { return (get.getAsInt() - min) / (float) Math.max(1, max - min); }
        private void add(int d) { set.accept(Math.max(min, Math.min(max, get.getAsInt() + d))); }
    }

    /** Строка-кнопка в настройках. */
    private static final class Btn extends Row {
        final Runnable run;
        Btn(String n, Runnable r) { super(n); run = r; }
        boolean on() { return false; }
        String value() { return "›"; }
        void click(int button) { run.run(); }
        void scroll(double amount) {}
    }

    // ---------- функции ----------

    /** Функция: имя, состояние вкл/выкл (может не быть), настройки, действие по клику (для кнопок). */
    private static final class Module {
        final String name;
        final BooleanSupplier get;     // null — функция без переключателя (просто группа настроек)
        final Consumer<Boolean> set;
        final List<Row> rows;
        Runnable action;               // кнопка: открывает экран
        boolean expanded;
        float expand;                  // анимация раскрытия 0..1
        float on, hover;
        Module(String name, BooleanSupplier get, Consumer<Boolean> set, Row... rows) {
            this.name = name; this.get = get; this.set = set; this.rows = List.of(rows);
        }
        boolean toggleable() { return get != null && set != null; }
        boolean isOn() { return get != null && get.getAsBoolean(); }
        void toggle() { if (toggleable()) set.accept(!get.getAsBoolean()); }
    }

    private static final class Column {
        final String title, icon;
        final List<Module> modules;
        float scroll, scrollTarget;
        Column(String title, String icon, Module... modules) { this.title = title; this.icon = icon; this.modules = List.of(modules); }
    }

    /** Область для клика, собирается при отрисовке. */
    private record Hit(int x1, int y1, int x2, int y2, Module module, Row row, boolean onSwitch, Column column) {
        boolean contains(double x, double y) { return x >= x1 && x < x2 && y >= y1 && y < y2; }
    }

    private static final class Particle { float x, y, vx, vy, size, phase; }

    private final List<Column> columns = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private final Map<Row, Float> toggleAnim = new HashMap<>();
    private final Map<Row, Float> hoverAnim = new HashMap<>();
    private final List<Particle> particles = new ArrayList<>();
    private final Random rnd = new Random();
    private final long openedAt = System.currentTimeMillis();
    private long lastFrame = System.nanoTime();
    private int left, top, bottom;
    private float scale = 1f, vw, vh, shiftY;

    private static Toggle tg(String n, BooleanSupplier g, Consumer<Boolean> s) { return new Toggle(n, g, s); }
    private static Num num(String n, IntSupplier g, IntConsumer s, int step, int min, int max, IntFunction<String> f) {
        return new Num(n, g, s, step, min, max, f);
    }

    public ChestBotConfigScreen() {
        super(Text.literal("ChestBot"));

        // ===== Бот =====
        columns.add(new Column("Бот", "✦",
                new Module("AutoChest", () -> ChestBotClient.running, v -> ChestBotClient.toggleRequest = true,
                        tg("Сундуки", () -> ChestBotConfig.lootChests, v -> ChestBotConfig.lootChests = v),
                        tg("Ловушки", () -> ChestBotConfig.lootTrapped, v -> ChestBotConfig.lootTrapped = v),
                        tg("Бочки", () -> ChestBotConfig.lootBarrels, v -> ChestBotConfig.lootBarrels = v),
                        tg("Шалкеры", () -> ChestBotConfig.lootShulkers, v -> ChestBotConfig.lootShulkers = v),
                        tg("Не брать мусор", () -> ChestBotConfig.skipJunk, v -> ChestBotConfig.skipJunk = v),
                        tg("Новый AutoChest", () -> ChestBotConfig.chestV2, v -> ChestBotConfig.chestV2 = v),
                        tg("Быстрый лут", () -> ChestBotConfig.fastLoot, v -> ChestBotConfig.fastLoot = v),
                        num("Задержка", () -> ChestBotConfig.lootDelay, v -> ChestBotConfig.lootDelay = v, 1, 1, 20, v -> v + "т"),
                        num("Лимит", () -> ChestBotConfig.maxChests, v -> ChestBotConfig.maxChests = v, 1, 0, 100,
                                v -> v == 0 ? "∞" : v + ""),
                        num("КД", () -> ChestBotConfig.cooldownSeconds, v -> ChestBotConfig.cooldownSeconds = v, 30, 10, 3600,
                                v -> String.format("%d:%02d", v / 60, v % 60)),
                        num("Радиус", () -> ChestBotConfig.radius, v -> ChestBotConfig.radius = v, 4, 8, 64, v -> v + ""),
                        tg("Умный маршрут", () -> ChestBotConfig.smartRoute, v -> ChestBotConfig.smartRoute = v),
                        tg("Бег", () -> ChestBotConfig.sprint, v -> ChestBotConfig.sprint = v),
                        tg("Обход опасн.", () -> ChestBotConfig.avoidDanger, v -> ChestBotConfig.avoidDanger = v),
                        tg("Авто-еда", () -> ChestBotConfig.autoEat, v -> ChestBotConfig.autoEat = v),
                        tg("Таймеры серв.", () -> ChestBotConfig.serverTimers, v -> ChestBotConfig.serverTimers = v),
                        num("Заранее", () -> ChestBotConfig.aheadSeconds, v -> ChestBotConfig.aheadSeconds = v, 1, 0, 120,
                                v -> v + "с")),
                new Module("AutoMine", () -> ChestBotConfig.autoMine, v -> ChestBotConfig.autoMine = v,
                        num("Шалкеров", () -> ChestBotConfig.mineShulkers, v -> ChestBotConfig.mineShulkers = v, 1, 1, 9, v -> "" + v),
                        num("Целая от", () -> ChestBotConfig.mineFull, v -> ChestBotConfig.mineFull = v, 5, 10, 100, v -> v + "%"),
                        num("Заранее", () -> ChestBotConfig.mineAhead, v -> ChestBotConfig.mineAhead = v, 5, 0, 300, v -> v + "с"),
                        num("Без таймера", () -> ChestBotConfig.mineResetDefault, v -> ChestBotConfig.mineResetDefault = v, 30, 30, 3600,
                                v -> String.format("%d:%02d", v / 60, v % 60)),
                        new Btn("Угол 1 (прицел)", () -> AutoMine.setCorner(this.client, 1)),
                        new Btn("Угол 2 (прицел)", () -> AutoMine.setCorner(this.client, 2)),
                        new Btn("Сбросить границы (авто)", () -> AutoMine.resetRegion(this.client))),
                new Module("Safety", null, null,
                        tg("Стоп при уроне", () -> ChestBotConfig.stopOnDamage, v -> ChestBotConfig.stopOnDamage = v),
                        num("Мин. HP", () -> ChestBotConfig.minHearts, v -> ChestBotConfig.minHearts = v, 1, 0, 10,
                                v -> v == 0 ? "выкл" : v + "❤"),
                        tg("Стоп: Варден", () -> ChestBotConfig.wardenStop, v -> ChestBotConfig.wardenStop = v),
                        tg("Стоп: игрок", () -> ChestBotConfig.playerStop, v -> ChestBotConfig.playerStop = v),
                        num("Игрок ближе", () -> ChestBotConfig.playerDistance, v -> ChestBotConfig.playerDistance = v, 2, 4, 64,
                                v -> v + "")),
                new Module("Flee", () -> ChestBotConfig.fleePlayers, v -> ChestBotConfig.fleePlayers = v,
                        num("Игрок ближе", () -> ChestBotConfig.playerDistance, v -> ChestBotConfig.playerDistance = v, 2, 4, 64,
                                v -> v + "")),
                new Module("AutoHome", () -> ChestBotConfig.homeOnDeath, v -> ChestBotConfig.homeOnDeath = v,
                        tg("Лутать после", () -> ChestBotConfig.homeContinue, v -> ChestBotConfig.homeContinue = v)),
                new Module("Stash", () -> ChestBotConfig.stashEnabled, v -> ChestBotConfig.stashEnabled = v,
                        tg("Оставить хотбар", () -> ChestBotConfig.keepHotbar, v -> ChestBotConfig.keepHotbar = v),
                        num("Ждать анку", () -> ChestBotConfig.stashWaitSec, v -> ChestBotConfig.stashWaitSec = v, 1, 2, 120,
                                v -> v + "с"))));

        // ===== Бой =====
        columns.add(new Column("Бой", "⚔",
                new Module("KillAura", () -> ChestBotConfig.aura, v -> ChestBotConfig.aura = v,
                        tg("Silent (HvH)", () -> ChestBotConfig.auraHvh, v -> ChestBotConfig.auraHvh = v),
                        tg("Строгая дистанция 3.0", () -> ChestBotConfig.auraStrict, v -> ChestBotConfig.auraStrict = v),
                        num("Дистанция", () -> ChestBotConfig.auraRange, v -> ChestBotConfig.auraRange = v, 1, 20, 60,
                                v -> String.format("%.1f", v / 10.0)),
                        tg("Только криты", () -> ChestBotConfig.auraCrits, v -> ChestBotConfig.auraCrits = v),
                        tg("Авто-прыжок", () -> ChestBotConfig.critJump, v -> ChestBotConfig.critJump = v),
                        num("Заряд", () -> ChestBotConfig.auraCharge, v -> ChestBotConfig.auraCharge = v, 1, 80, 100, v -> v + "%"),
                        num("Скорость", () -> ChestBotConfig.auraSpeed, v -> ChestBotConfig.auraSpeed = v, 1, 3, 90, v -> v + "°"),
                        num("FOV", () -> ChestBotConfig.auraFov, v -> ChestBotConfig.auraFov = v, 10, 30, 360, v -> v + "°"),
                        num("Цель", () -> ChestBotConfig.auraMode, v -> ChestBotConfig.auraMode = v, 1, 0, 2,
                                v -> v == 1 ? "HP" : v == 2 ? "угол" : "дист."),
                        tg("Игроки", () -> ChestBotConfig.auraPlayers, v -> ChestBotConfig.auraPlayers = v),
                        tg("Мобы", () -> ChestBotConfig.auraMobs, v -> ChestBotConfig.auraMobs = v),
                        tg("Невидимки", () -> ChestBotConfig.auraInvis, v -> ChestBotConfig.auraInvis = v),
                        tg("Сквозь стены", () -> ChestBotConfig.auraWalls, v -> ChestBotConfig.auraWalls = v),
                        tg("Авто-оружие", () -> ChestBotConfig.auraWeapon, v -> ChestBotConfig.auraWeapon = v)),
                new Module("TriggerBot", () -> ChestBotConfig.triggerPlayers || ChestBotConfig.triggerMobs,
                        v -> { ChestBotConfig.triggerPlayers = v; ChestBotConfig.triggerMobs = v; },
                        tg("Игроки", () -> ChestBotConfig.triggerPlayers, v -> ChestBotConfig.triggerPlayers = v),
                        tg("Мобы", () -> ChestBotConfig.triggerMobs, v -> ChestBotConfig.triggerMobs = v),
                        tg("Только криты", () -> ChestBotConfig.onlyCrits, v -> ChestBotConfig.onlyCrits = v),
                        tg("Прыжок для крита", () -> ChestBotConfig.critJump, v -> ChestBotConfig.critJump = v),
                        num("Дистанция", () -> ChestBotConfig.triggerRange, v -> ChestBotConfig.triggerRange = v, 2, 10, 60,
                                v -> String.format("%.1f бл.", v / 10f))),
                new Module("AutoTotem", () -> ChestBotConfig.autoTotem, v -> ChestBotConfig.autoTotem = v,
                        tg("Не трогать голову", () -> ChestBotConfig.swapKeepHead, v -> ChestBotConfig.swapKeepHead = v),
                        new Btn("Тотем ↔ голова (клавиша в управлении)", () -> AutoSwap.request())),
                new Module("AutoSprint", () -> ChestBotConfig.autoSprint, v -> ChestBotConfig.autoSprint = v),
                new Module("MaceHelper", () -> ChestBotConfig.mace, v -> ChestBotConfig.mace = v,
                        num("Мин. высота", () -> ChestBotConfig.maceMinFall, v -> ChestBotConfig.maceMinFall = v, 1, 1, 30, v -> v + " бл."),
                        tg("Авто-удар", () -> ChestBotConfig.maceAuto, v -> ChestBotConfig.maceAuto = v),
                        tg("Вернуть слот", () -> ChestBotConfig.maceSwitchBack, v -> ChestBotConfig.maceSwitchBack = v)),
                new Module("Pearl", () -> ChestBotConfig.pearlMiddle, v -> ChestBotConfig.pearlMiddle = v,
                        new Btn("Бросить сейчас", Pearl::request)),
                new Module("FastEXP", () -> ChestBotConfig.fastExp, v -> ChestBotConfig.fastExp = v)));

        // ===== Визуалы =====
        columns.add(new Column("Визуалы", "◆",
                new Module("HUD", null, null,
                        tg("Ватермарка", () -> ChestBotConfig.hudWatermark, v -> ChestBotConfig.hudWatermark = v),
                        tg("TargetHUD", () -> ChestBotConfig.hudTarget, v -> ChestBotConfig.hudTarget = v),
                        tg("Статус бота", () -> ChestBotConfig.hudStatus, v -> ChestBotConfig.hudStatus = v),
                        tg("Список функций", () -> ChestBotConfig.hudArraylist, v -> ChestBotConfig.hudArraylist = v),
                        tg("Броня", () -> ChestBotConfig.hudArmor, v -> ChestBotConfig.hudArmor = v),
                        tg("Баффы", () -> ChestBotConfig.hudBuffs, v -> ChestBotConfig.hudBuffs = v),
                        tg("Дебаффы", () -> ChestBotConfig.hudDebuffs, v -> ChestBotConfig.hudDebuffs = v),
                        tg("Предметы", () -> ChestBotConfig.hudItems, v -> ChestBotConfig.hudItems = v),
                        tg("Координаты", () -> ChestBotConfig.hudCoords, v -> ChestBotConfig.hudCoords = v),
                        tg("Бинды", () -> ChestBotConfig.hudBinds, v -> ChestBotConfig.hudBinds = v),
                        tg("Задержки", () -> ChestBotConfig.hudCooldowns, v -> ChestBotConfig.hudCooldowns = v),
                        tg("FPS / пинг / скор.", () -> ChestBotConfig.hudInfo, v -> ChestBotConfig.hudInfo = v),
                        tg("Клавиши + CPS", () -> ChestBotConfig.hudKeys, v -> ChestBotConfig.hudKeys = v),
                        tg("Инвентарь", () -> ChestBotConfig.hudInventory, v -> ChestBotConfig.hudInventory = v),
                        new Btn("Сбросить позиции", ChestBotHud::resetLayout),
                        num("Размер", () -> ChestBotConfig.hudScale, v -> ChestBotConfig.hudScale = v, 5, 50, 150, v -> v + "%"),
                        num("Тема", () -> ChestBotConfig.theme, v -> ChestBotConfig.theme = v, 1, 0, Theme.NAMES.length - 1,
                                v -> Theme.NAMES[Math.max(0, Math.min(Theme.NAMES.length - 1, v))])),
                new Module("ESP", () -> ChestBotConfig.esp, v -> ChestBotConfig.esp = v,
                        tg("Игроки", () -> ChestBotConfig.espPlayers, v -> ChestBotConfig.espPlayers = v),
                        tg("Мобы", () -> ChestBotConfig.espMobs, v -> ChestBotConfig.espMobs = v),
                        tg("Предметы", () -> ChestBotConfig.espItems, v -> ChestBotConfig.espItems = v),
                        tg("Сундуки", () -> ChestBotConfig.espChests, v -> ChestBotConfig.espChests = v),
                        tg("Рамки", () -> ChestBotConfig.espBoxes, v -> ChestBotConfig.espBoxes = v),
                        tg("Трассеры", () -> ChestBotConfig.espTracers, v -> ChestBotConfig.espTracers = v)),
                new Module("Crosshair", () -> ChestBotConfig.crosshair, v -> ChestBotConfig.crosshair = v,
                        tg("Динамический", () -> ChestBotConfig.crosshairDynamic, v -> ChestBotConfig.crosshairDynamic = v),
                        tg("Точка", () -> ChestBotConfig.crosshairDot, v -> ChestBotConfig.crosshairDot = v),
                        num("Размер", () -> ChestBotConfig.crosshairSize, v -> ChestBotConfig.crosshairSize = v, 1, 2, 15, v -> "" + v),
                        num("Зазор", () -> ChestBotConfig.crosshairGap, v -> ChestBotConfig.crosshairGap = v, 1, 0, 10, v -> "" + v)),
                new Module("Zoom", () -> ChestBotConfig.zoom, v -> ChestBotConfig.zoom = v,
                        num("Кратность", () -> ChestBotConfig.zoomFactor, v -> ChestBotConfig.zoomFactor = v, 5, 15, 100,
                                v -> String.format("x%.1f", v / 10f))),
                new Module("NoOverlay", () -> ChestBotConfig.noFireOverlay || ChestBotConfig.noWallOverlay,
                        v -> { ChestBotConfig.noFireOverlay = v; ChestBotConfig.noWallOverlay = v; },
                        tg("Огонь на экране", () -> ChestBotConfig.noFireOverlay, v -> ChestBotConfig.noFireOverlay = v),
                        tg("Блок в лице", () -> ChestBotConfig.noWallOverlay, v -> ChestBotConfig.noWallOverlay = v)),
                new Module("Freecam", null, null,
                        num("Скорость", () -> ChestBotConfig.freecamSpeed, v -> ChestBotConfig.freecamSpeed = v, 2, 2, 40,
                                v -> String.format("%.1f", v / 10f)),
                        new Btn("Вкл/выкл (клавиша J)", () -> Freecam.toggle(this.client))),
                new Module("Nametags", () -> ChestBotConfig.nametags, v -> ChestBotConfig.nametags = v,
                        tg("Здоровье", () -> ChestBotConfig.ntHealth, v -> ChestBotConfig.ntHealth = v),
                        tg("Дистанция", () -> ChestBotConfig.ntDistance, v -> ChestBotConfig.ntDistance = v)),
                new Module("NoShake", () -> ChestBotConfig.noShake, v -> ChestBotConfig.noShake = v),
                new Module("NoHurtCam", () -> ChestBotConfig.noHurtCam, v -> ChestBotConfig.noHurtCam = v),
                new Module("SeeInvisible", () -> ChestBotConfig.seeInvis, v -> ChestBotConfig.seeInvis = v),
                new Module("AspectRatio", () -> ChestBotConfig.aspectMode != 0,
                        v -> ChestBotConfig.aspectMode = v ? (ChestBotConfig.aspectMode == 0 ? 1 : ChestBotConfig.aspectMode) : 0,
                        num("Соотношение", () -> ChestBotConfig.aspectMode, v -> ChestBotConfig.aspectMode = v, 1, 0, 6,
                                v -> ChestBotConfig.ASPECT_NAMES[Math.max(0, Math.min(6, v))]),
                        num("Своё", () -> ChestBotConfig.aspectCustom, v -> ChestBotConfig.aspectCustom = v, 1, 50, 300,
                                v -> String.format("%.2f", v / 100f))),
                new Module("Fullbright", () -> ChestBotConfig.fullbright, v -> ChestBotConfig.fullbright = v),
                new Module("ChestTimers", () -> ChestBotConfig.chestTimers, v -> ChestBotConfig.chestTimers = v),
                new Module("ViewModel", () -> ChestBotConfig.viewModel, v -> ChestBotConfig.viewModel = v,
                        num("X", () -> ChestBotConfig.vmX, v -> ChestBotConfig.vmX = v, 1, -20, 20, v -> String.format("%.2f", v * 0.05f)),
                        num("Y", () -> ChestBotConfig.vmY, v -> ChestBotConfig.vmY = v, 1, -20, 20, v -> String.format("%.2f", v * 0.05f)),
                        num("Z", () -> ChestBotConfig.vmZ, v -> ChestBotConfig.vmZ = v, 1, -20, 20, v -> String.format("%.2f", v * 0.05f)),
                        num("Поворот", () -> ChestBotConfig.vmRot, v -> ChestBotConfig.vmRot = v, 1, -18, 18, v -> (v * 5) + "°"),
                        num("Размер", () -> ChestBotConfig.vmScale, v -> ChestBotConfig.vmScale = v, 5, 30, 200, v -> v + "%")),
                new Module("SwingAnim", () -> ChestBotConfig.swingMode != 0,
                        v -> ChestBotConfig.swingMode = v ? (ChestBotConfig.swingMode == 0 ? 7 : ChestBotConfig.swingMode) : 0,
                        num("Взмах", () -> ChestBotConfig.swingMode, v -> ChestBotConfig.swingMode = v, 1, 0, SWING_NAMES.length - 1,
                                v -> SWING_NAMES[Math.max(0, Math.min(SWING_NAMES.length - 1, v))]),
                        num("Скорость", () -> ChestBotConfig.swingSpeed, v -> ChestBotConfig.swingSpeed = v, 1, 2, 20,
                                v -> v == 6 ? "ванилла" : v + "т"))));

        // ===== Разное =====
        Module alts = new Module("AltManager", null, null);
        Module cmenu = new Module("Свое меню", () -> ChestBotConfig.customMenu, v -> ChestBotConfig.customMenu = v);
        alts.action = () -> this.client.setScreen(new AltManagerScreen(this));
        columns.add(new Column("Разное", "⌚",
                new Module("AutoBuy", () -> ChestBotConfig.autobuy, v -> ChestBotConfig.autobuy = v,
                        num("Обновление", () -> ChestBotConfig.autobuyRefresh, v -> ChestBotConfig.autobuyRefresh = v, 1, 1, 60,
                                v -> v + "с")),
                new Module("AutoSell", () -> ChestBotConfig.autosell, v -> ChestBotConfig.autosell = v,
                        num("Лотов макс", () -> ChestBotConfig.autosellMax, v -> ChestBotConfig.autosellMax = v, 1, 0, 100,
                                v -> v == 0 ? "∞" : "" + v),
                        tg("Цена с рынка", () -> ChestBotConfig.autosellMarket, v -> ChestBotConfig.autosellMarket = v),
                        num("Дешевле на", () -> ChestBotConfig.autosellUndercut, v -> ChestBotConfig.autosellUndercut = v, 1, 0, 50,
                                v -> v + "%"),
                        num("Пауза", () -> ChestBotConfig.autosellDelay, v -> ChestBotConfig.autosellDelay = v, 1, 1, 30,
                                v -> v + "с")),
                new Module("AuctionParser", () -> ChestBotConfig.parser, v -> ChestBotConfig.parser = v,
                        num("Страниц", () -> ChestBotConfig.parserPages, v -> ChestBotConfig.parserPages = v, 5, 5, 200,
                                v -> "" + v)),
                new Module("DiscordRPC", () -> ChestBotConfig.discordRpc, v -> ChestBotConfig.discordRpc = v,
                        tg("Показывать сервер", () -> ChestBotConfig.rpcShowServer, v -> ChestBotConfig.rpcShowServer = v)),
                alts, cmenu));
    }

    // ---------- утилиты ----------

    private static MutableText t(String s) { return Text.literal(s).setStyle(MENU); }

    private static int argb(int rgb, float alpha) {
        int a = Math.max(0, Math.min(255, (int) (alpha * 255)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private static int lerpRgb(int a, int b, float f) {
        f = Math.max(0, Math.min(1, f));
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * f);
        int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * f);
        int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * f);
        return (r << 16) | (g << 8) | bl;
    }

    private static int wave(float pos, long now) {
        float f = (float) (Math.sin(now / 600.0 + pos * 2.2) * 0.5 + 0.5);
        return lerpRgb(Theme.a(), Theme.b(), f);
    }

    private static void round(DrawContext c, int x1, int y1, int x2, int y2, int color) {
        c.fill(x1 + 1, y1, x2 - 1, y2, color);
        c.fill(x1, y1 + 1, x1 + 1, y2 - 1, color);
        c.fill(x2 - 1, y1 + 1, x2, y2 - 1, color);
    }

    private void text(DrawContext c, Text tx, int x, int y, int rgb, float alpha) {
        if (alpha < 0.05f) return;
        c.drawText(this.textRenderer, tx, x, y, argb(rgb, alpha), false);
    }

    private static float approach(Map<Row, Float> m, Row r, float target, float k) {
        float v = m.getOrDefault(r, target);
        v += (target - v) * k;
        m.put(r, v);
        return v;
    }

    private static float ease(float x) { return 1f - (1f - x) * (1f - x) * (1f - x); }

    // ---------- раскладка ----------

    @Override
    protected void init() {
        int totalW = columns.size() * COL_W + (columns.size() - 1) * GAP;
        // меньше места — уменьшаем меню целиком
        scale = Math.min(1f, Math.min((this.width - 8) / (float) totalW, this.height / 300f));
        vw = this.width / scale;
        vh = this.height / scale;
        left = (int) ((vw - totalW) / 2);
        top = 40;
        bottom = (int) vh - 44; // ниже — статус и подсказка

        if (particles.isEmpty()) {
            for (int i = 0; i < 45; i++) {
                Particle p = new Particle();
                p.x = rnd.nextFloat() * this.width;
                p.y = rnd.nextFloat() * this.height;
                p.vx = (rnd.nextFloat() - 0.5f) * 6f;
                p.vy = -4f - rnd.nextFloat() * 10f;
                p.size = rnd.nextFloat() < 0.3f ? 2 : 1;
                p.phase = rnd.nextFloat() * 6.28f;
                particles.add(p);
            }
        }
    }

    @Override
    public boolean shouldPause() { return false; }

    private int colX(int i) { return left + i * (COL_W + GAP); }

    private Hit hitAt(double mx, double my) {
        for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).contains(mx, my)) return hits.get(i);
        return null;
    }

    private Column columnAt(double mx) {
        for (int i = 0; i < columns.size(); i++) {
            int x = colX(i);
            if (mx >= x && mx < x + COL_W) return columns.get(i);
        }
        return null;
    }

    /** Полная высота содержимого колонки (с учётом раскрытых функций). */
    private static float contentHeight(Column c) {
        float h = 0;
        for (Module m : c.modules) h += MOD_H + m.rows.size() * ROW_H * ease(m.expand);
        return h;
    }

    // ---------- отрисовка ----------

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);

        long now = System.currentTimeMillis();
        long nano = System.nanoTime();
        float dt = Math.min(0.1f, (nano - lastFrame) / 1_000_000_000f);
        lastFrame = nano;
        float k = Math.min(1f, dt * 14f);

        float open = Math.min(1f, (now - openedAt) / 260f);
        float e = ease(open);
        float a = e;
        shiftY = (1f - e) * 14f;

        ctx.fillGradient(0, 0, this.width, this.height, argb(0x0A0610, 0.45f * a), argb(0x24081A, 0.70f * a));

        for (Particle p : particles) {
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            if (p.y < -4) { p.y = this.height + 4; p.x = rnd.nextFloat() * this.width; }
            if (p.x < -4) p.x = this.width + 4;
            if (p.x > this.width + 4) p.x = -4;
            float tw = (float) (Math.sin(now / 400.0 + p.phase) * 0.5 + 0.5);
            int col = argb(lerpRgb(Theme.a(), Theme.b(), tw), (0.25f + 0.45f * tw) * a);
            int px = (int) p.x, py = (int) p.y, s = (int) p.size;
            ctx.fill(px, py, px + s, py + s, col);
        }

        ctx.getMatrices().push();
        ctx.getMatrices().scale(scale, scale, 1f);
        ctx.getMatrices().translate(0f, shiftY, 0f);

        drawTitle(ctx, now, a);

        double mx = mouseX / scale, my = mouseY / scale - shiftY;
        Hit hover = hitAt(mx, my);
        hits.clear();
        for (int i = 0; i < columns.size(); i++) drawColumn(ctx, columns.get(i), colX(i), hover, now, a, k, dt, i);

        drawStatus(ctx, now, a);
        ctx.getMatrices().pop();
    }

    private void drawTitle(DrawContext ctx, long now, float a) {
        String title = "ChestBot";
        int w = 0;
        for (char ch : title.toCharArray()) w += this.textRenderer.getWidth(Text.literal(String.valueOf(ch)).setStyle(TITLE));
        int x = (int) (vw / 2) - w / 2;
        int y = top - 22;
        int i = 0;
        for (char ch : title.toCharArray()) {
            Text c = Text.literal(String.valueOf(ch)).setStyle(TITLE);
            text(ctx, c, x + 1, y + 1, 0x000000, 0.5f * a);
            text(ctx, c, x, y, wave(i * 0.35f, now), a);
            x += this.textRenderer.getWidth(c);
            i++;
        }
        text(ctx, t("v1.1"), x + 4, y + 3, TEXT_OFF, 0.7f * a);
    }

    private void drawColumn(DrawContext ctx, Column c, int x, Hit hover, long now, float a, float k, float dt, int colIndex) {
        // анимации раскрытия
        for (Module m : c.modules) {
            float target = m.expanded ? 1f : 0f;
            float speed = dt * 6f;
            m.expand = m.expand < target ? Math.min(target, m.expand + speed) : Math.max(target, m.expand - speed);
            m.on += ((m.isOn() ? 1f : 0f) - m.on) * k;
            boolean hv = hover != null && hover.module() == m && hover.row() == null;
            m.hover += ((hv ? 1f : 0f) - m.hover) * k;
        }

        float content = contentHeight(c);
        int viewH = bottom - (top + HEADER_H);
        float maxScroll = Math.max(0, content - viewH);
        c.scrollTarget = Math.max(0, Math.min(maxScroll, c.scrollTarget));
        c.scroll += (c.scrollTarget - c.scroll) * k;

        int panelH = HEADER_H + (int) Math.min(content, viewH) + 3;
        round(ctx, x + 2, top + 3, x + COL_W + 2, top + panelH + 3, argb(0x000000, 0.35f * a));
        round(ctx, x, top, x + COL_W, top + panelH, argb(BG, 0.88f * a));
        round(ctx, x, top, x + COL_W, top + HEADER_H, argb(HEADER_BG, 0.95f * a));
        for (int sx = 0; sx < COL_W; sx += 2) {
            int col = wave(colIndex * 0.8f + sx / 40f, now);
            ctx.fill(x + sx, top + HEADER_H - 1, x + Math.min(COL_W, sx + 2), top + HEADER_H, argb(col, a));
        }
        text(ctx, Text.literal(c.icon), x + 7, top + 7, wave(colIndex * 0.8f, now), a);
        text(ctx, t(c.title), x + 19, top + 6, TEXT, a);
        int enabled = 0, toggles = 0;
        for (Module m : c.modules) if (m.toggleable()) { toggles++; if (m.isOn()) enabled++; }
        if (toggles > 0) {
            Text cnt = t(enabled + "/" + toggles);
            text(ctx, cnt, x + COL_W - 7 - this.textRenderer.getWidth(cnt), top + 6, TEXT_OFF, 0.8f * a);
        }

        int clipTop = top + HEADER_H, clipBottom = top + panelH - 3;
        float y = clipTop - c.scroll;
        for (Module m : c.modules) {
            int my = Math.round(y);
            if (my >= clipTop - 1 && my + MOD_H <= clipBottom + 1) drawModule(ctx, m, c, x, my, now, a);
            y += MOD_H;

            float ex = ease(m.expand);
            if (ex > 0.001f && !m.rows.isEmpty()) {
                float shown = m.rows.size() * ROW_H * ex;
                int sy1 = Math.max(clipTop, Math.round(y)), sy2 = Math.min(clipBottom, Math.round(y + shown));
                if (sy2 > sy1) {
                    ctx.fill(x, sy1, x + COL_W, sy2, argb(SET_BG, 0.9f * a));
                    ctx.fill(x + 3, sy1, x + 4, sy2, argb(lerpRgb(0x3A3A46, Theme.a(), m.on), a));
                }
                float ry = y;
                for (Row r : m.rows) {
                    int iy = Math.round(ry);
                    if (ry + ROW_H <= y + shown + 0.5f && iy >= clipTop && iy + ROW_H <= clipBottom) {
                        drawRow(ctx, r, m, c, x, iy, hover, now, a * Math.min(1f, ex * 1.5f), k);
                    }
                    ry += ROW_H;
                }
                y += shown;
            }
        }
    }

    private void drawModule(DrawContext ctx, Module m, Column c, int x, int y, long now, float a) {
        ctx.fill(x, y, x + COL_W, y + MOD_H, argb(MOD_BG, 0.9f * a));
        if (m.on > 0.01f) {
            ctx.fillGradient(x, y, x + COL_W, y + MOD_H, argb(Theme.a(), 0.34f * m.on * a), argb(Theme.a(), 0.06f * m.on * a));
            int barH = (int) ((MOD_H - 6) * m.on);
            int by = y + (MOD_H - barH) / 2;
            ctx.fill(x, by, x + 2, by + barH, argb(wave(y / 30f, now), a));
        }
        if (m.hover > 0.01f) ctx.fill(x, y, x + COL_W, y + MOD_H, argb(0xFFFFFF, 0.07f * m.hover * a));
        ctx.fill(x + 4, y + MOD_H - 1, x + COL_W - 4, y + MOD_H, argb(0x26262E, a));

        int nameColor = m.toggleable() ? lerpRgb(TEXT, Theme.a(), m.on) : TEXT;
        text(ctx, t(m.name), x + 8 + (int) (m.hover * 2), y + 6, nameColor, a);

        int right = x + COL_W - 7;
        if (!m.rows.isEmpty()) {
            // стрелка: поворачивается при раскрытии
            String arrow = m.expand > 0.5f ? "▾" : "▸";
            Text ar = t(arrow);
            text(ctx, ar, right - this.textRenderer.getWidth(ar), y + 6, lerpRgb(TEXT_OFF, Theme.a(), ease(m.expand)), a);
            right -= 11;
        } else if (m.action != null) {
            Text ar = t("›");
            text(ctx, ar, right - this.textRenderer.getWidth(ar) + (int) (m.hover * 2), y + 6, Theme.a(), a);
            right -= 11;
        }
        if (m.toggleable()) {
            int sx = right - 18;
            drawSwitch(ctx, sx, y + 6, m.on, a);
            hits.add(new Hit(sx - 3, y, right + 2, y + MOD_H, m, null, true, c));
        }
        hits.add(new Hit(x, y, x + COL_W, y + MOD_H, m, null, false, c));
        // зона переключателя добавлена раньше общей — в hitAt ищем с конца, поэтому переставим
        if (m.toggleable()) {
            Hit sw = hits.remove(hits.size() - 2);
            hits.add(sw);
        }
    }

    private void drawRow(DrawContext ctx, Row r, Module m, Column c, int x, int y, Hit hover, long now, float a, float k) {
        float on = approach(toggleAnim, r, r.on() ? 1f : 0f, k);
        float hv = approach(hoverAnim, r, hover != null && hover.row() == r ? 1f : 0f, k);
        if (hv > 0.01f) ctx.fill(x + 4, y, x + COL_W, y + ROW_H, argb(0xFFFFFF, 0.06f * hv * a));

        int nameX = x + 11 + (int) (hv * 2);
        int nameColor = (r instanceof Num || r instanceof Btn) ? TEXT : lerpRgb(TEXT_OFF, TEXT, on);
        text(ctx, t(r.name), nameX, y + 4, nameColor, a);

        if (r instanceof Num n) {
            Text v = t(n.value());
            text(ctx, v, x + COL_W - 7 - this.textRenderer.getWidth(v), y + 3, Theme.a(), a);
            int bx1 = x + 11, bx2 = x + COL_W - 7, byy = y + ROW_H - 3;
            ctx.fill(bx1, byy, bx2, byy + 1, argb(0x3A3A46, a));
            ctx.fill(bx1, byy, bx1 + (int) ((bx2 - bx1) * n.fraction()), byy + 1, argb(wave(y / 30f, now), a));
        } else if (r instanceof Btn) {
            Text ar = t("›");
            text(ctx, ar, x + COL_W - 9 - this.textRenderer.getWidth(ar) + (int) (hv * 2), y + 4, Theme.a(), a);
        } else {
            // маленький чекбокс
            int bx = x + COL_W - 16, by = y + 4;
            round(ctx, bx, by, bx + 9, by + 8, argb(lerpRgb(0x34343E, Theme.a(), on), a));
            if (on > 0.3f) round(ctx, bx + 2, by + 2, bx + 7, by + 6, argb(0xFFFFFF, on * a));
        }
        hits.add(new Hit(x, y, x + COL_W, y + ROW_H, m, r, false, c));
    }

    private void drawSwitch(DrawContext ctx, int x, int y, float on, float a) {
        int w = 18, h = 8;
        round(ctx, x, y, x + w, y + h, argb(lerpRgb(0x34343E, Theme.a(), on), a));
        int kx = x + 1 + (int) ((w - h) * on);
        round(ctx, kx, y + 1, kx + h - 2, y + h - 1, argb(0xFFFFFF, a));
    }

    private void drawStatus(DrawContext ctx, long now, float a) {
        int y = bottom + 8;
        boolean run = ChestBotClient.running;
        String s = "Бот: " + ChestBotClient.phase + (run ? "   •   залутано: " + ChestBotClient.lootedNow : "");
        Text st = t(s);
        int w = this.textRenderer.getWidth(st) + 22;
        int x = (int) (vw / 2) - w / 2;
        round(ctx, x, y, x + w, y + 15, argb(BG, 0.88f * a));
        float pulse = (float) (Math.sin(now / 250.0) * 0.5 + 0.5);
        int dot = run ? lerpRgb(0x3CCB6A, 0x9BFFB8, pulse) : 0x6A6A74;
        ctx.fill(x + 7, y + 5, x + 12, y + 10, argb(dot, a));
        text(ctx, st, x + 16, y + 4, TEXT, a);

        Text hint = t("ЛКМ — настройки     ПКМ / переключатель — вкл/выкл     Колесо — число или прокрутка");
        int hw = this.textRenderer.getWidth(hint);
        text(ctx, hint, (int) (vw / 2) - hw / 2, y + 19, TEXT_OFF, 0.75f * a);
    }

    // ---------- ввод ----------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        Hit h = hitAt(mouseX / scale, mouseY / scale - shiftY);
        if (h != null && (button == 0 || button == 1)) {
            Module m = h.module();
            if (h.row() != null) {
                h.row().click(button);
            } else if (h.onSwitch() || button == 1) {
                m.toggle();
            } else if (m.action != null) {
                m.action.run();
            } else if (!m.rows.isEmpty()) {
                m.expanded = !m.expanded;
            } else {
                m.toggle(); // функция без настроек — ЛКМ просто включает
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        double mx = mouseX / scale, my = mouseY / scale - shiftY;
        Hit h = hitAt(mx, my);
        if (h != null && h.row() instanceof Num && verticalAmount != 0) { h.row().scroll(verticalAmount); return true; }
        Column c = columnAt(mx);
        if (c != null && verticalAmount != 0) { c.scrollTarget -= (float) (verticalAmount * 24); return true; }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_RIGHT_SHIFT) { this.close(); return true; }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        ChestBotConfig.save();
        super.close();
    }
}
