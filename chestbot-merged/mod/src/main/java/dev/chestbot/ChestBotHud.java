package dev.chestbot;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * HUD: ватермарка, статус, список функций, TargetHUD, броня, баффы, дебаффы, координаты, инфо (FPS/пинг/скорость),
 * клавиши (WASD + CPS), инвентарь, счётчик предметов (тотемы, яблоки, перлы, пузырьки).
 * Открой чат — элементы подсвечиваются рамкой, их можно таскать ЛКМ. Позиции сохраняются в конфиг.
 */
public final class ChestBotHud {
    private static final int BG = 0x0A0A0E;
    private static final int TXT = 0xE6E6EA;
    private static final int DIM = 0x9C9CA8;

    private record Feature(String name, BooleanSupplier on) {}

    private static final List<Feature> FEATURES = List.of(
            new Feature("ChestBot", () -> ChestBotClient.running),
            new Feature("KillAura", () -> ChestBotConfig.aura),
            new Feature("SmartRoute", () -> ChestBotConfig.smartRoute),
            new Feature("Sprint", () -> ChestBotConfig.sprint),
            new Feature("AutoEat", () -> ChestBotConfig.autoEat),
            new Feature("AvoidDanger", () -> ChestBotConfig.avoidDanger),
            new Feature("FastLoot", () -> ChestBotConfig.fastLoot),
            new Feature("SkipJunk", () -> ChestBotConfig.skipJunk),
            new Feature("Flee", () -> ChestBotConfig.fleePlayers),
            new Feature("TriggerBot", () -> ChestBotConfig.triggerMobs || ChestBotConfig.triggerPlayers),
            new Feature("AutoHome", () -> ChestBotConfig.homeOnDeath),
            new Feature("ServerTimers", () -> ChestBotConfig.serverTimers),
            new Feature("Stash", () -> ChestBotConfig.stashEnabled),
            new Feature("AutoBuy", () -> ChestBotConfig.autobuy),
            new Feature("AutoSell", () -> ChestBotConfig.autosell),
            new Feature("AutoMine", () -> ChestBotConfig.autoMine),
            new Feature("Parser", () -> ChestBotConfig.parser),
            new Feature("ESP", () -> ChestBotConfig.esp),
            new Feature("Fullbright", () -> ChestBotConfig.fullbright),
            new Feature("SeeInvisible", () -> ChestBotConfig.seeInvis),
            new Feature("AspectRatio", () -> ChestBotConfig.aspectMode != 0),
            new Feature("FastEXP", () -> ChestBotConfig.fastExp),
            new Feature("AutoTotem", () -> ChestBotConfig.autoTotem),
            new Feature("AutoSprint", () -> ChestBotConfig.autoSprint),
            new Feature("MaceHelper", () -> ChestBotConfig.mace),
            new Feature("Pearl", () -> ChestBotConfig.pearlMiddle),
            new Feature("DiscordRPC", () -> ChestBotConfig.discordRpc && !ChestBotConfig.discordAppId.isBlank()),
            new Feature("TargetHUD", () -> ChestBotConfig.hudTarget),
            new Feature("ViewModel", () -> ChestBotConfig.viewModel));

    // ---------- раскладка и перетаскивание ----------

    /** Элемент HUD: позиция — доля свободного места по X/Y (0 — левый/верхний край, 1 — правый/нижний). */
    private static final class Element {
        final String id;
        final float defX, defY;
        float fx, fy;
        int x, y, w = 40, h = 12;   // с прошлого кадра
        boolean drawn;
        Element(String id, float defX, float defY) { this.id = id; this.defX = defX; this.defY = defY; fx = defX; fy = defY; }
    }

    private static final Map<String, Element> ELEMENTS = new LinkedHashMap<>();
    private static Element dragging;
    private static double dragOffX, dragOffY;
    private static boolean loadedLayout;

    // отмена/повтор перемещений (Ctrl+Z / Ctrl+Y в чате)
    private record Move(Element e, float ofx, float ofy, float nfx, float nfy) {}
    private static final java.util.ArrayDeque<Move> UNDO = new java.util.ArrayDeque<>();
    private static final java.util.ArrayDeque<Move> REDO = new java.util.ArrayDeque<>();
    private static float startFx, startFy;
    // линии-направляющие, которые подсвечиваются при перетаскивании
    private static final List<Integer> guideX = new ArrayList<>(), guideY = new ArrayList<>();

    static {
        add("watermark", 0f, 0f);
        add("status", 0f, 0.07f);
        add("arraylist", 1f, 0f);
        add("target", 0.5f, 0.64f);
        add("buffs", 1f, 0.45f);
        add("debuffs", 1f, 0.62f);
        add("armor", 1f, 0.82f);
        add("coords", 0f, 0.80f);
        add("info", 0f, 0.70f);
        add("keys", 0f, 0.40f);
        add("inventory", 0.5f, 0.02f);
        add("items", 0.86f, 1f);
        add("binds", 0f, 0.22f);
        add("cooldowns", 1f, 0.30f);
    }

    private static void add(String id, float x, float y) { ELEMENTS.put(id, new Element(id, x, y)); }

    private static void loadLayout() {
        if (loadedLayout) return;
        loadedLayout = true;
        for (String part : ChestBotConfig.hudLayout.split(";")) {
            String[] kv = part.split(":");
            if (kv.length != 2) continue;
            Element e = ELEMENTS.get(kv[0].trim());
            String[] xy = kv[1].split(",");
            if (e == null || xy.length != 2) continue;
            try {
                e.fx = clamp01(Float.parseFloat(xy[0]));
                e.fy = clamp01(Float.parseFloat(xy[1]));
            } catch (NumberFormatException ignored) { }
        }
    }

    private static void saveLayout() {
        StringBuilder sb = new StringBuilder();
        for (Element e : ELEMENTS.values()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.id).append(':').append(String.format(Locale.ROOT, "%.4f,%.4f", e.fx, e.fy));
        }
        ChestBotConfig.hudLayout = sb.toString();
        ChestBotConfig.save();
    }

    /** Сбросить позиции (из меню). */
    public static void resetLayout() {
        for (Element e : ELEMENTS.values()) { e.fx = e.defX; e.fy = e.defY; }
        saveLayout();
    }

    private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }

    /** Позиция элемента на экране по его доле и размеру с прошлого кадра. */
    private static Element place(String id, int sw, int sh) {
        Element e = ELEMENTS.get(id);
        e.x = 2 + Math.round(e.fx * Math.max(0, sw - 4 - e.w));
        e.y = 2 + Math.round(e.fy * Math.max(0, sh - 4 - e.h));
        return e;
    }

    private static void size(Element e, int w, int h) { e.w = w; e.h = h; e.drawn = true; }

    /** Подключаем перетаскивание в чате (вызывается один раз при запуске). */
    public static void init() {
        ScreenEvents.AFTER_INIT.register((client, screen, sw, sh) -> {
            if (!(screen instanceof ChatScreen)) return;
            ScreenMouseEvents.allowMouseClick(screen).register((s, rmx, rmy, button) -> {
                if (button != 0) return true;
                double mx = rmx / hudS(), my = rmy / hudS();
                // с конца — верхние элементы
                List<Element> list = new ArrayList<>(ELEMENTS.values());
                for (int i = list.size() - 1; i >= 0; i--) {
                    Element e = list.get(i);
                    if (e.drawn && mx >= e.x && mx < e.x + e.w && my >= e.y && my < e.y + e.h) {
                        dragging = e; dragOffX = mx - e.x; dragOffY = my - e.y;
                        startFx = e.fx; startFy = e.fy;
                        return false; // клик забрали себе
                    }
                }
                return true;
            });
            ScreenMouseEvents.afterMouseRelease(screen).register((s, mx, my, button) -> {
                if (dragging != null) {
                    if (dragging.fx != startFx || dragging.fy != startFy) {
                        UNDO.push(new Move(dragging, startFx, startFy, dragging.fx, dragging.fy));
                        REDO.clear();
                    }
                    dragging = null;
                    guideX.clear(); guideY.clear();
                    saveLayout();
                }
            });
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scancode, mods) -> {
                boolean ctrl = (mods & 2) != 0;
                if (ctrl && key == 90 && !UNDO.isEmpty()) {          // Ctrl+Z
                    Move m = UNDO.pop(); m.e().fx = m.ofx(); m.e().fy = m.ofy(); REDO.push(m); saveLayout();
                    return false;
                }
                if (ctrl && key == 89 && !REDO.isEmpty()) {          // Ctrl+Y
                    Move m = REDO.pop(); m.e().fx = m.nfx(); m.e().fy = m.nfy(); UNDO.push(m); saveLayout();
                    return false;
                }
                return true;
            });
            ScreenEvents.afterRender(screen).register((s, ctx, rmx, rmy, delta) -> {
                float hs = hudS();
                int mx = (int) (rmx / hs), my = (int) (rmy / hs);
                int w = Math.round(client.getWindow().getScaledWidth() / hs), h = Math.round(client.getWindow().getScaledHeight() / hs);
                ctx.getMatrices().push();
                ctx.getMatrices().scale(hs, hs, 1f);
                if (dragging != null) {
                    int nx = (int) (mx - dragOffX), ny = (int) (my - dragOffY);
                    // примагничивание к краям экрана, центру, четвертям и краям других элементов
                    guideX.clear(); guideY.clear();
                    List<Integer> xs = new ArrayList<>(List.of(2, w / 4, w / 2, w * 3 / 4, w - 2));
                    List<Integer> ys = new ArrayList<>(List.of(2, h / 4, h / 2, h * 3 / 4, h - 2));
                    for (Element o : ELEMENTS.values()) {
                        if (o == dragging || !o.drawn) continue;
                        xs.add(o.x); xs.add(o.x + o.w); ys.add(o.y); ys.add(o.y + o.h);
                    }
                    int[] offX = {0, dragging.w / 2, dragging.w};   // левый край, центр, правый край
                    int[] offY = {0, dragging.h / 2, dragging.h};
                    for (int line : xs) for (int o : offX) {
                        int d = Math.abs(nx + o - line);
                        if (d < 25) guideX.add(line);
                        if (d < 5) nx = line - o;
                    }
                    for (int line : ys) for (int o : offY) {
                        int d = Math.abs(ny + o - line);
                        if (d < 25) guideY.add(line);
                        if (d < 5) ny = line - o;
                    }
                    for (int gx : guideX) ctx.fill(gx, 0, gx + 1, h, Theme.argb(0xFFFFFF, 0.3f));
                    for (int gy : guideY) ctx.fill(0, gy, w, gy + 1, Theme.argb(0xFFFFFF, 0.3f));
                    dragging.fx = clamp01((nx - 2) / (float) Math.max(1, w - 4 - dragging.w));
                    dragging.fy = clamp01((ny - 2) / (float) Math.max(1, h - 4 - dragging.h));
                }
                // рамки вокруг элементов
                for (Element e : ELEMENTS.values()) {
                    if (!e.drawn) continue;
                    boolean hov = e == dragging || (mx >= e.x && mx < e.x + e.w && my >= e.y && my < e.y + e.h);
                    int col = Theme.argb(hov ? Theme.a() : 0xFFFFFF, hov ? 0.9f : 0.35f);
                    ctx.fill(e.x - 1, e.y - 1, e.x + e.w + 1, e.y, col);
                    ctx.fill(e.x - 1, e.y + e.h, e.x + e.w + 1, e.y + e.h + 1, col);
                    ctx.fill(e.x - 1, e.y, e.x, e.y + e.h, col);
                    ctx.fill(e.x + e.w, e.y, e.x + e.w + 1, e.y + e.h, col);
                }
                Text hint = Text.literal("Тащи HUD мышкой  •  Ctrl+Z / Ctrl+Y — отмена/повтор  •  сброс: меню → Визуалы → HUD").setStyle(Theme.FONT);
                ctx.drawText(client.textRenderer, hint, w / 2 - client.textRenderer.getWidth(hint) / 2, 4, Theme.argb(TXT, 0.8f), true);
                ctx.getMatrices().pop();
            });
        });
    }

    // ---------- общее ----------

    private static AbstractClientPlayerEntity target;
    private static long targetSeen;
    private static float targetAlpha, shownHealth = -1;
    private static long lastNano = System.nanoTime();

    private ChestBotHud() {}

    private static MutableText t(String s) { return Text.literal(s).setStyle(Theme.FONT); }

    private static void text(DrawContext c, TextRenderer tr, Text tx, int x, int y, int rgb, float alpha) {
        if (alpha < 0.05f) return;
        c.drawText(tr, tx, x, y, Theme.argb(rgb, alpha), false);
    }

    /** Свой прицел: 4 линии, разъезжаются при движении/прыжке, краснеют при наведении на цель. */
    private static float xhGap = 0f;

    private static void crosshair(DrawContext ctx, MinecraftClient client, int sw, int sh, long now) {
        if (client.currentScreen != null || client.player == null) return;
        int cx = sw / 2, cy = sh / 2;
        double sp = client.player.getVelocity().horizontalLength();
        float want = ChestBotConfig.crosshairDynamic
                ? (float) Math.min(6, sp * 18) + (client.player.isOnGround() ? 0f : 3f) : 0f;
        xhGap += (want - xhGap) * 0.25f;
        boolean onTarget = client.targetedEntity instanceof net.minecraft.entity.LivingEntity;
        int col = onTarget ? 0xFF5555 : Theme.wave(0f, now);
        int g = ChestBotConfig.crosshairGap + Math.round(xhGap), L = ChestBotConfig.crosshairSize;
        int sh0 = Theme.argb(0x000000, 0.6f), c1 = Theme.argb(col, 1f);
        // тень + линия
        int[][] bars = {{-g - L, -1, -g, 1}, {g, -1, g + L, 1}, {-1, -g - L, 1, -g}, {-1, g, 1, g + L}};
        for (int[] b : bars) ctx.fill(cx + b[0] - 1, cy + b[1] - 1, cx + b[2] + 1, cy + b[3] + 1, sh0);
        for (int[] b : bars) ctx.fill(cx + b[0], cy + b[1], cx + b[2], cy + b[3], c1);
        if (ChestBotConfig.crosshairDot) {
            ctx.fill(cx - 2, cy - 2, cx + 2, cy + 2, sh0);
            ctx.fill(cx - 1, cy - 1, cx + 1, cy + 1, c1);
        }
    }

    private static void panel(DrawContext ctx, int x, int y, int w, int h, long now) {
        // мягкая тень/свечение под панелью
        for (int k = 3; k >= 1; k--)
            Theme.round(ctx, x - k, y - k, x + w + k, y + h + k, Theme.argb(Theme.wave(0.5f, now), 0.045f));
        Theme.panel(ctx, x, y, x + w, y + h, 0.88f, now);
    }

    private static float hudS() { return Math.max(0.5f, Math.min(1.5f, ChestBotConfig.hudScale / 100f)); }

    public static void render(DrawContext ctx, MinecraftClient client) {
        if (client.player == null || client.options.hudHidden) return;
        loadLayout();
        for (Element e : ELEMENTS.values()) e.drawn = false;
        boolean editing = client.currentScreen instanceof ChatScreen;
        long now = System.currentTimeMillis();
        long nano = System.nanoTime();
        float dt = Math.min(0.1f, (nano - lastNano) / 1_000_000_000f);
        lastNano = nano;
        TextRenderer tr = client.textRenderer;
        int sw = client.getWindow().getScaledWidth(), sh = client.getWindow().getScaledHeight();
        updateClicks(client);

        if (ChestBotConfig.crosshair) crosshair(ctx, client, sw, sh, now);
        float hs = hudS();
        sw = Math.round(sw / hs); sh = Math.round(sh / hs);
        ctx.getMatrices().push();
        ctx.getMatrices().scale(hs, hs, 1f);
        if (ChestBotConfig.hudWatermark) watermark(ctx, client, tr, now, place("watermark", sw, sh));
        if (ChestBotConfig.hudStatus && (ChestBotClient.running || editing)) status(ctx, tr, now, place("status", sw, sh));
        if (ChestBotConfig.hudArraylist) arraylist(ctx, tr, now, place("arraylist", sw, sh), sw);
        if (ChestBotConfig.hudTarget) targetHud(ctx, client, tr, now, dt, place("target", sw, sh), editing);
        if (ChestBotConfig.hudBuffs) effects(ctx, client, tr, now, place("buffs", sw, sh), sw, true, editing);
        if (ChestBotConfig.hudDebuffs) effects(ctx, client, tr, now, place("debuffs", sw, sh), sw, false, editing);
        if (ChestBotConfig.hudArmor) armor(ctx, client, tr, now, place("armor", sw, sh));
        if (ChestBotConfig.hudCoords) coords(ctx, client, tr, now, place("coords", sw, sh));
        if (ChestBotConfig.hudInfo) info(ctx, client, tr, now, place("info", sw, sh));
        if (ChestBotConfig.hudKeys) keys(ctx, client, tr, now, place("keys", sw, sh));
        if (ChestBotConfig.hudInventory) inventory(ctx, client, tr, now, place("inventory", sw, sh));
        if (ChestBotConfig.hudBinds) binds(ctx, client, tr, now, place("binds", sw, sh));
        if (ChestBotConfig.hudCooldowns) cooldowns(ctx, client, tr, now, place("cooldowns", sw, sh), editing);
        if (ChestBotConfig.hudItems) items(ctx, client, tr, now, place("items", sw, sh));
        ctx.getMatrices().pop();
    }

    // ---------- ватермарка ----------

    private static int ping(MinecraftClient client) {
        PlayerListEntry e = client.getNetworkHandler() == null ? null
                : client.getNetworkHandler().getPlayerListEntry(client.player.getUuid());
        return e == null ? 0 : e.getLatency();
    }

    private static void watermark(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, Element el) {
        String info = "  |  " + client.getCurrentFps() + " fps  |  " + ping(client) + " ms";
        Text title = Text.literal("ChestBot").setStyle(Theme.TITLE);
        Text rest = t(info);
        int w = tr.getWidth(title) + tr.getWidth(rest) + 12, h = 15;
        int x = el.x, y = el.y;
        panel(ctx, x, y, w, h, now);
        int cx = x + 6, i = 0;
        for (char ch : "ChestBot".toCharArray()) {
            Text c = Text.literal(String.valueOf(ch)).setStyle(Theme.TITLE);
            text(ctx, tr, c, cx, y + 3, Theme.wave(i * 0.35f, now), 1f);
            cx += tr.getWidth(c);
            i++;
        }
        text(ctx, tr, rest, cx, y + 4, 0xC8C8D0, 1f);
        size(el, w, h);
    }

    // ---------- статус бота ----------

    private static void status(DrawContext ctx, TextRenderer tr, long now, Element el) {
        Text s = t(ChestBotClient.phase + "  •  " + ChestBotClient.lootedNow + " залутано");
        int w = tr.getWidth(s) + 20, h = 14;
        Theme.round(ctx, el.x, el.y, el.x + w, el.y + h, Theme.argb(BG, 0.85f));
        float pulse = (float) (Math.sin(now / 250.0) * 0.5 + 0.5);
        int dot = ChestBotClient.running ? Theme.lerp(0x3CCB6A, 0x9BFFB8, pulse) : 0x6A6A74;
        ctx.fill(el.x + 6, el.y + 5, el.x + 10, el.y + 9, Theme.argb(dot, 1f));
        text(ctx, tr, s, el.x + 14, el.y + 4, TXT, 1f);
        size(el, w, h);
    }

    // ---------- список функций ----------

    private static void arraylist(DrawContext ctx, TextRenderer tr, long now, Element el, int sw) {
        List<Text> on = new ArrayList<>();
        for (Feature f : FEATURES) if (f.on().getAsBoolean()) on.add(t(f.name()));
        on.sort(Comparator.comparingInt((Text tx) -> tr.getWidth(tx)).reversed());
        int maxW = 30;
        for (Text tx : on) maxW = Math.max(maxW, tr.getWidth(tx) + 8);
        boolean right = el.x + maxW / 2 > sw / 2;
        int y = el.y, i = 0;
        for (Text tx : on) {
            int w = tr.getWidth(tx) + 8;
            int x = right ? el.x + maxW - w : el.x;
            ctx.fill(x, y, x + w, y + 12, Theme.argb(BG, 0.75f));
            int col = Theme.wave(i * 0.3f, now);
            if (right) ctx.fill(x + w, y, x + w + 2, y + 12, Theme.argb(col, 1f));
            else ctx.fill(x - 2, y, x, y + 12, Theme.argb(col, 1f));
            text(ctx, tr, tx, x + 4, y + 2, col, 1f);
            y += 12;
            i++;
        }
        size(el, maxW + 2, Math.max(12, y - el.y));
    }

    // ---------- TargetHUD ----------

    private static void targetHud(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, float dt, Element el, boolean editing) {
        AbstractClientPlayerEntity found = null;
        Entity look = client.targetedEntity;
        if (ChestBotConfig.aura && KillAura.current instanceof AbstractClientPlayerEntity ap) found = ap;
        else if (look instanceof AbstractClientPlayerEntity pe) found = pe;
        else {
            LivingEntity att = client.player.getAttacking();
            if (att instanceof AbstractClientPlayerEntity pe && pe.isAlive() && pe.squaredDistanceTo(client.player) < 100) found = pe;
        }
        if (found == null && editing) found = client.player; // превью, чтобы было что двигать
        if (found != null) {
            if (found != target) shownHealth = -1;
            target = found;
            targetSeen = now;
        }
        boolean visible = target != null && now - targetSeen < 1500 && !target.isRemoved();
        targetAlpha += ((visible ? 1f : 0f) - targetAlpha) * Math.min(1f, dt * 10f);
        int w = 150, h = 54;
        if (target == null || targetAlpha < 0.03f) return;

        float a = targetAlpha;
        float max = Math.max(1f, target.getMaxHealth());
        float hp = Math.max(0f, target.getHealth());
        float abs = target.getAbsorptionAmount();
        if (shownHealth < 0) shownHealth = hp;
        shownHealth += (hp - shownHealth) * Math.min(1f, dt * 8f);

        int x = el.x, y = el.y + (int) ((1f - a) * 8);
        Theme.panel(ctx, x, y, x + w, y + h, 0.9f * a, now);
        int head = 30, hx = x + 6, hy = y + 6;
        if (a > 0.6f) PlayerSkinDrawer.draw(ctx, target.getSkinTextures(), hx, hy, head);
        if (target.hurtTime > 0) ctx.fill(hx, hy, hx + head, hy + head, Theme.argb(0xFF2020, 0.35f * target.hurtTime / 10f * a));
        text(ctx, tr, t(target.getName().getString()), x + 42, y + 7, 0xFFFFFF, a);
        Text hpT = t(String.format("%.0f HP", hp + abs));
        text(ctx, tr, hpT, x + w - 7 - tr.getWidth(hpT), y + 7, DIM, a);
        int bx1 = x + 42, bx2 = x + w - 7, by = y + 21, bh = 6;
        Theme.round(ctx, bx1, by, bx2, by + bh, Theme.argb(0x2A2A33, a));
        int fill = bx1 + (int) ((bx2 - bx1) * Math.min(1f, shownHealth / max));
        if (fill > bx1 + 1) ctx.fillGradient(bx1, by, fill, by + bh, Theme.argb(Theme.a(), a), Theme.argb(Theme.b(), a));
        if (abs > 0) {
            int af = bx1 + (int) ((bx2 - bx1) * Math.min(1f, abs / max));
            ctx.fill(bx1, by + bh - 2, af, by + bh, Theme.argb(0xF5C542, a));
        }
        // предметы цели: оружие в руке и броня
        if (a > 0.6f) {
            ctx.fill(x + 6, y + 38 - 3, x + w - 6, y + 38 - 2, Theme.argb(0xFFFFFF, 0.08f));
            int ix = x + 6;
            ItemStack[] gear = {target.getMainHandStack(), target.getEquippedStack(EquipmentSlot.HEAD),
                    target.getEquippedStack(EquipmentSlot.CHEST), target.getEquippedStack(EquipmentSlot.LEGS),
                    target.getEquippedStack(EquipmentSlot.FEET), target.getOffHandStack()};
            for (ItemStack g : gear) {
                if (!g.isEmpty()) ctx.drawItem(g, ix, y + 36);
                ix += 20;
            }
        }
        size(el, w, h);
    }

    // ---------- баффы / дебаффы ----------

    private static final String[] ROMAN = {"", "", " II", " III", " IV", " V", " VI", " VII", " VIII", " IX", " X"};

    private static String duration(StatusEffectInstance in) {
        if (in.isInfinite()) return "∞";
        int s = in.getDuration() / 20;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    private static void effects(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, Element el, int sw, boolean good, boolean editing) {
        List<StatusEffectInstance> list = new ArrayList<>();
        for (StatusEffectInstance in : client.player.getStatusEffects()) {
            StatusEffect ef = in.getEffectType().value();
            boolean beneficial = ef.getCategory() != StatusEffectCategory.HARMFUL;
            if (beneficial == good) list.add(in);
        }
        list.sort(Comparator.comparingInt(StatusEffectInstance::getDuration));
        String title = good ? "Баффы" : "Дебаффы";
        int accent = good ? 0x55E07A : 0xFF5A5A;
        if (list.isEmpty() && !editing) return;

        List<Text> names = new ArrayList<>();
        List<Text> times = new ArrayList<>();
        int w = Math.max(100, tr.getWidth(t(title)) + 40);
        for (StatusEffectInstance in : list) {
            int amp = Math.min(ROMAN.length - 1, in.getAmplifier() + 1);
            Text n = in.getEffectType().value().getName().copy().append(ROMAN[amp]).setStyle(Theme.FONT);
            Text d = t(duration(in));
            names.add(n); times.add(d);
            w = Math.max(w, tr.getWidth(n) + tr.getWidth(d) + 24);
        }
        int h = 22 + Math.max(1, list.size()) * 12 + 2;
        int x = el.x, y = el.y;
        panel(ctx, x, y, w, h, now);
        header(ctx, tr, el, w, title, now);
        int ry = y + 22;
        if (list.isEmpty()) text(ctx, tr, t("нет"), x + 6, ry, DIM, 0.8f);
        for (int i = 0; i < list.size(); i++) {
            StatusEffectInstance in = list.get(i);
            boolean ending = !in.isInfinite() && in.getDuration() < 200;
            float blink = ending ? (float) (Math.sin(now / 120.0) * 0.35 + 0.65) : 1f;
            int col = in.getEffectType().value().getColor();
            ctx.fill(x + 6, ry + 2, x + 10, ry + 6, Theme.argb(col, blink));
            text(ctx, tr, names.get(i), x + 14, ry, TXT, blink);
            Text d = times.get(i);
            text(ctx, tr, d, x + w - 6 - tr.getWidth(d), ry, ending ? 0xFF6060 : DIM, blink);
            ry += 12;
        }
        size(el, w, h);
    }

    // ---------- броня ----------

    private static void armor(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, Element el) {
        ClientPlayerEntity p = client.player;
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
                EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};
        int cell = 20, w = slots.length * cell + 6, h = 22 + 30;
        int x = el.x, y = el.y;
        panel(ctx, x, y, w, h, now);
        header(ctx, tr, el, w, "Броня", now);
        y += 22;
        int cx = x + 4;
        for (EquipmentSlot s : slots) {
            ItemStack st = p.getEquippedStack(s);
            if (!st.isEmpty()) {
                ctx.drawItem(st, cx + 1, y + 3);
                ctx.drawStackOverlay(tr, st, cx + 1, y + 3);
                if (st.isDamageable()) {
                    float left = 1f - st.getDamage() / (float) Math.max(1, st.getMaxDamage());
                    int col = left > 0.5f ? Theme.lerp(0xF5C542, 0x55E07A, (left - 0.5f) * 2f) : Theme.lerp(0xFF4040, 0xF5C542, left * 2f);
                    Text pct = t(Math.round(left * 100) + "");
                    text(ctx, tr, pct, cx + 9 - tr.getWidth(pct) / 2, y + 20, col, 1f);
                }
            }
            cx += cell;
        }
        size(el, w, h);
    }

    // ---------- координаты ----------

    private static String dirName(Direction d) {
        return switch (d) {
            case NORTH -> "Север (-Z)"; case SOUTH -> "Юг (+Z)"; case WEST -> "Запад (-X)"; case EAST -> "Восток (+X)";
            default -> d.asString();
        };
    }

    private static void coords(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, Element el) {
        ClientPlayerEntity p = client.player;
        boolean nether = client.world != null && client.world.getRegistryKey() == World.NETHER;
        Text l1 = t(String.format("XYZ: %.0f %.0f %.0f", p.getX(), p.getY(), p.getZ()));
        Text l2 = nether ? t(String.format("Верх: %.0f %.0f", p.getX() * 8, p.getZ() * 8))
                : t(String.format("Ад: %.0f %.0f", p.getX() / 8, p.getZ() / 8));
        Text l3 = t(dirName(p.getHorizontalFacing()));
        int w = Math.max(100, Math.max(tr.getWidth(l1), Math.max(tr.getWidth(l2), tr.getWidth(l3))) + 16), h = 22 + 36 + 3;
        panel(ctx, el.x, el.y, w, h, now);
        header(ctx, tr, el, w, "Координаты", now);
        text(ctx, tr, l1, el.x + 8, el.y + 22, TXT, 1f);
        text(ctx, tr, l2, el.x + 8, el.y + 33, nether ? 0x7FD0FF : 0xFF7F5A, 1f);
        text(ctx, tr, l3, el.x + 8, el.y + 44, DIM, 1f);
        size(el, w, h);
    }

    // ---------- «Бинды» и «Задержки» ----------

    /** Шапка панели: название слева, значок справа, тонкая линия под ней. */
    private static void header(DrawContext ctx, TextRenderer tr, Element el, int w, String title, long now) {
        text(ctx, tr, t(title), el.x + 7, el.y + 5, TXT, 1f);
        int cx = el.x + w - 13, cy = el.y + 6;
        Theme.round(ctx, cx, cy, cx + 7, cy + 7, Theme.argb(Theme.wave(0f, now), 0.9f));
        ctx.fill(el.x + 5, el.y + 17, el.x + w - 5, el.y + 18, Theme.argb(0xFFFFFF, 0.08f));
    }

    /** Клавиши чита: имя, пометка и назначенная кнопка. */
    private static void binds(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, Element el) {
        List<String[]> rows = new ArrayList<>();
        try {
            for (net.minecraft.client.option.KeyBinding kb : client.options.allKeys) {
                if (!"category.chestbot".equals(kb.getCategory()) || kb.isUnbound()) continue;
                rows.add(new String[]{net.minecraft.client.resource.language.I18n.translate(kb.getTranslationKey()),
                        kb.getBoundKeyLocalizedText().getString()});
            }
        } catch (Throwable ignored) { }
        int w = 100;
        for (String[] r : rows) w = Math.max(w, tr.getWidth(t(r[0])) + tr.getWidth(t("Toggle")) + tr.getWidth(t(r[1])) + 40);
        int h = 22 + Math.max(1, rows.size()) * 13 + 3;
        panel(ctx, el.x, el.y, w, h, now);
        header(ctx, tr, el, w, "Бинды", now);
        int y = el.y + 22;
        if (rows.isEmpty()) text(ctx, tr, t("Клавиши не назначены"), el.x + 8, y, DIM, 1f);
        for (String[] r : rows) {
            Theme.round(ctx, el.x + 8, y + 1, el.x + 14, y + 7, Theme.argb(Theme.a(), 0.9f));
            Text name = t(r[0]);
            text(ctx, tr, name, el.x + 19, y, TXT, 1f);
            text(ctx, tr, t("Toggle"), el.x + 23 + tr.getWidth(name), y + 1, DIM, 1f);
            Text key = t(r[1]);
            text(ctx, tr, key, el.x + w - 8 - tr.getWidth(key), y, TXT, 1f);
            y += 13;
        }
        size(el, w, h);
    }

    // таймер задержки предмета: оцениваем полную длительность по скорости убывания
    private static final Map<Item, long[]> CD_STATE = new java.util.HashMap<>();   // [0]=пред. прогресс*1000, [1]=время, [2]=оценка мс

    private static void cooldowns(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, Element el, boolean editing) {
        ClientPlayerEntity p = client.player;
        List<Object[]> rows = new ArrayList<>();
        java.util.Set<Item> seen = new java.util.HashSet<>();
        for (int i = 0; i < p.getInventory().size(); i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (st.isEmpty() || !seen.add(st.getItem())) continue;
            float prog;
            try { prog = p.getItemCooldownManager().getCooldownProgress(st, 0f); } catch (Throwable e) { continue; }
            if (prog <= 0f) { CD_STATE.remove(st.getItem()); continue; }
            long[] s = CD_STATE.computeIfAbsent(st.getItem(), k -> new long[]{(long) (prog * 1000), now, 0});
            long cur = (long) (prog * 1000);
            if (s[0] > cur && now > s[1]) {
                long est = (now - s[1]) * 1000 / (s[0] - cur);
                s[2] = s[2] == 0 ? est : (s[2] * 3 + est) / 4;
                s[0] = cur; s[1] = now;
            }
            String time = s[2] == 0 ? "..." : fmtCd((long) (prog * s[2]));
            rows.add(new Object[]{st, time});
        }
        if (rows.isEmpty() && !editing) { el.drawn = false; return; }
        int w = 100;
        for (Object[] r : rows) w = Math.max(w, tr.getWidth(((ItemStack) r[0]).getName()) + tr.getWidth(t((String) r[1])) + 44);
        int h = 22 + Math.max(1, rows.size()) * 17 + 2;
        panel(ctx, el.x, el.y, w, h, now);
        header(ctx, tr, el, w, "Задержки", now);
        int y = el.y + 22;
        if (rows.isEmpty()) text(ctx, tr, t("Нет задержек"), el.x + 8, y, DIM, 1f);
        for (Object[] r : rows) {
            ItemStack st = (ItemStack) r[0];
            ctx.drawItem(st, el.x + 6, y - 1);
            text(ctx, tr, t(st.getName().getString()), el.x + 26, y + 3, TXT, 1f);
            Text tm = t((String) r[1]);
            text(ctx, tr, tm, el.x + w - 8 - tr.getWidth(tm), y + 3, DIM, 1f);
            y += 17;
        }
        size(el, w, h);
    }

    private static String fmtCd(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        return String.format("%d:%02d", s / 60, s % 60);
    }

    // ---------- инфо ----------

    private static void info(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, Element el) {
        ClientPlayerEntity p = client.player;
        double dx = p.getX() - p.prevX, dz = p.getZ() - p.prevZ;
        double bps = Math.sqrt(dx * dx + dz * dz) * 20.0;
        String[] lines = {
                "FPS: " + client.getCurrentFps(),
                "Пинг: " + ping(client) + " мс",
                String.format("Скорость: %.1f б/с", bps),
                "Время: " + java.time.LocalTime.now().withNano(0).withSecond(0)
        };
        int w = 0;
        for (String s : lines) w = Math.max(w, tr.getWidth(t(s)));
        w = Math.max(100, w + 16);
        int h = 22 + lines.length * 11 + 3;
        panel(ctx, el.x, el.y, w, h, now);
        header(ctx, tr, el, w, "Инфо", now);
        int y = el.y + 22;
        for (String s : lines) {
            int c = s.indexOf(':');
            Text k = t(s.substring(0, c + 1)), v = t(s.substring(c + 1));
            text(ctx, tr, k, el.x + 8, y, Theme.a(), 1f);
            text(ctx, tr, v, el.x + 8 + tr.getWidth(k), y, TXT, 1f);
            y += 11;
        }
        size(el, w, h);
    }

    // ---------- клавиши + CPS ----------

    private static final Deque<Long> lmb = new ArrayDeque<>(), rmb = new ArrayDeque<>();
    private static boolean lmbDown, rmbDown;

    private static void updateClicks(MinecraftClient client) {
        long win = client.getWindow().getHandle();
        boolean l = GLFW.glfwGetMouseButton(win, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS && client.currentScreen == null;
        boolean r = GLFW.glfwGetMouseButton(win, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS && client.currentScreen == null;
        long now = System.currentTimeMillis();
        if (l && !lmbDown) lmb.add(now);
        if (r && !rmbDown) rmb.add(now);
        lmbDown = l; rmbDown = r;
        while (!lmb.isEmpty() && now - lmb.peekFirst() > 1000) lmb.pollFirst();
        while (!rmb.isEmpty() && now - rmb.peekFirst() > 1000) rmb.pollFirst();
    }

    private static void key(DrawContext ctx, TextRenderer tr, int x, int y, int w, int h, String label, boolean down) {
        Theme.round(ctx, x, y, x + w, y + h, Theme.argb(down ? Theme.a() : BG, down ? 0.85f : 0.75f));
        Text tx = t(label);
        text(ctx, tr, tx, x + w / 2 - tr.getWidth(tx) / 2, y + h / 2 - 4, down ? 0xFFFFFF : TXT, 1f);
    }

    private static void keys(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, Element el) {
        int s = 18, g = 2, x = el.x, y = el.y;
        var o = client.options;
        key(ctx, tr, x + s + g, y, s, s, "W", o.forwardKey.isPressed());
        key(ctx, tr, x, y + s + g, s, s, "A", o.leftKey.isPressed());
        key(ctx, tr, x + s + g, y + s + g, s, s, "S", o.backKey.isPressed());
        key(ctx, tr, x + 2 * (s + g), y + s + g, s, s, "D", o.rightKey.isPressed());
        int fw = 3 * s + 2 * g, half = (fw - g) / 2;
        key(ctx, tr, x, y + 2 * (s + g), half, s, lmb.size() + " CPS", lmbDown);
        key(ctx, tr, x + half + g, y + 2 * (s + g), fw - half - g, s, rmb.size() + " CPS", rmbDown);
        key(ctx, tr, x, y + 3 * (s + g), fw, 10, "▁▁▁", o.jumpKey.isPressed());
        size(el, fw, 3 * (s + g) + 10);
    }

    // ---------- инвентарь ----------

    private static void inventory(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, Element el) {
        int cell = 18, w = 9 * cell + 6, h = 3 * cell + 6;
        panel(ctx, el.x, el.y, w, h, now);
        for (int i = 0; i < 27; i++) {
            ItemStack st = client.player.getInventory().getStack(9 + i);
            int cx = el.x + 3 + (i % 9) * cell, cy = el.y + 3 + (i / 9) * cell;
            ctx.fill(cx, cy, cx + 16, cy + 16, Theme.argb(0xFFFFFF, 0.05f));
            if (!st.isEmpty()) {
                ctx.drawItem(st, cx, cy);
                ctx.drawStackOverlay(tr, st, cx, cy);
            }
        }
        size(el, w, h);
    }

    // ---------- счётчик предметов ----------

    private static final Item[] COUNTED = {Items.TOTEM_OF_UNDYING, Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE,
            Items.ENDER_PEARL, Items.EXPERIENCE_BOTTLE, Items.END_CRYSTAL, Items.OBSIDIAN};

    private static void items(DrawContext ctx, MinecraftClient client, TextRenderer tr, long now, Element el) {
        var inv = client.player.getInventory();
        List<ItemStack> shown = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (Item it : COUNTED) {
            int n = 0;
            for (int i = 0; i < inv.size(); i++) if (inv.getStack(i).isOf(it)) n += inv.getStack(i).getCount();
            if (n > 0 || it == Items.TOTEM_OF_UNDYING) { shown.add(new ItemStack(it)); counts.add(n); }
        }
        int cell = 22, w = shown.size() * cell + 4, h = 22;
        panel(ctx, el.x, el.y, w, h, now);
        int cx = el.x + 3;
        for (int i = 0; i < shown.size(); i++) {
            ctx.drawItem(shown.get(i), cx + 2, el.y + 3);
            Text c = t(String.valueOf(counts.get(i)));
            int col = shown.get(i).isOf(Items.TOTEM_OF_UNDYING) && counts.get(i) == 0 ? 0xFF4040 : 0xFFFFFF;
            ctx.getMatrices().push();
            ctx.getMatrices().translate(0, 0, 200);
            ctx.drawText(tr, c, cx + 19 - tr.getWidth(c), el.y + 12, Theme.argb(col, 1f), true);
            ctx.getMatrices().pop();
            cx += cell;
        }
        size(el, w, h);
    }
}
