package dev.chestbot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EntityType;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Клавиша G включает/выключает бота. Он ищет ближайший сундук, который не на кулдауне,
 * идёт к нему, открывает, забирает всё (Shift+клик) и идёт к следующему.
 * Над залутанными сундуками висит таймер до конца КД. Если все сундуки на КД, бот ждёт.
 * Кулдаун: config/chestbot.properties -> cooldown_seconds (по умолчанию 600).
 * Работает как в одиночном мире, так и на серверах. Настройки: Right Shift.
 */
public class ChestBotClient implements ClientModInitializer {
    private enum State { OFF, SCAN, WALK, OPEN, LOOT, EAT, FLEE, HOME, STASH }

    private static final int RADIUS_Y = 20;
    private static final int SMART_CANDIDATES = 6;

    /** Мусор, который не берём при включённой настройке. */
    private static final Set<Item> JUNK = Set.of(Items.ROTTEN_FLESH, Items.POISONOUS_POTATO, Items.SPIDER_EYE,
            Items.BONE, Items.STRING, Items.WHEAT_SEEDS, Items.STICK, Items.DIRT, Items.COBBLESTONE, Items.GRAVEL);
    /** Еда, которую авто-еда не ест. */
    private static final Set<Item> BAD_FOOD = Set.of(Items.ROTTEN_FLESH, Items.POISONOUS_POTATO, Items.SPIDER_EYE,
            Items.PUFFERFISH, Items.CHORUS_FRUIT, Items.SUSPICIOUS_STEW, Items.ENCHANTED_GOLDEN_APPLE, Items.GOLDEN_APPLE);
    private static final double LABEL_DISTANCE = 48.0;

    /** Состояние для отображения в меню. */
    public static volatile boolean running;
    /** Запрос из меню: включить/выключить бота (обрабатывается в тике). */
    public static volatile boolean toggleRequest;
    public static volatile int lootedNow;
    public static volatile String phase = "выключен";

    private KeyBinding toggleKey;
    private KeyBinding menuKey;
    private KeyBinding auraKey;
    private KeyBinding pearlKey;
    private KeyBinding freecamKey;
    private KeyBinding swapKey;
    private KeyBinding zoomKey;
    private State state = State.OFF;

    /** КД: для каждого залутанного блока время (мс, System.currentTimeMillis()), когда он снова доступен. */
    private final Map<BlockPos, Long> readyAt = new HashMap<>();
    /** Блоки, над которыми рисуем таймер (одна подпись на сундук, без дублей для двойных). */
    private final Set<BlockPos> labels = new HashSet<>();
    /** Недостижимые или не открывшиеся сундуки: пропускаем до следующего включения бота. */
    private final Set<BlockPos> skipped = new HashSet<>();
    /** Контейнеры, у которых таймер прочитан с голограммы сервера. */
    private final Set<BlockPos> serverTimed = new HashSet<>();

    private static final Pattern HMS = Pattern.compile("(\\d{1,2}):(\\d{2}):(\\d{2})");
    private static final Pattern MS = Pattern.compile("(\\d{1,3}):(\\d{2})");
    private static final Pattern UNIT = Pattern.compile("(\\d+)\\s*(час|ч|h|мин|м|m|сек|с|s)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private BlockPos target;
    private List<BlockPos> path;
    private int idx, ticks, stuck, repaths, lootSlot, waitTicks, looted, lootTick, eatTicks, prevSlot;
    private Vec3d lastPos = Vec3d.ZERO;
    private BlockPos pathStart;
    private int recenter, bumps, fleeTicks, homePhase, homeTicks;
    private long tickCount, safetyStopTick = -100000, fleeUntil, worldChangedTick, stashTicks;
    private net.minecraft.client.world.ClientWorld lastWorld;
    private int stashPhase, stashSlot;
    private BlockPos enderPos;
    private final Random random = new Random();
    private Vec3d fleeFrom = Vec3d.ZERO;
    private float lastHealth;

    @Override
    public void onInitializeClient() {
        ChestBotConfig.load();
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chestbot.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, "category.chestbot"));
        menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chestbot.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, "category.chestbot"));
        auraKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chestbot.aura", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, "category.chestbot"));
        pearlKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chestbot.pearl", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "category.chestbot"));
        swapKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chestbot.swap", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "category.chestbot"));
        freecamKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chestbot.freecam", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, "category.chestbot"));
        zoomKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chestbot.zoom", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, "category.chestbot"));
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        // альт-менеджер: кнопка «Альты» в главном меню и в списке серверов
        AltManager.load();
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (ChestBotConfig.customMenu && screen instanceof net.minecraft.client.gui.screen.TitleScreen) {
                mc.execute(() -> {
                    if (mc.currentScreen instanceof net.minecraft.client.gui.screen.TitleScreen) mc.setScreen(new SanyaMenuScreen());
                });
                return;
            }
            if (screen instanceof net.minecraft.client.gui.screen.TitleScreen
                    || screen instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen) {
                net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen).add(
                        net.minecraft.client.gui.widget.ButtonWidget.builder(Text.literal("Альты"),
                                b -> mc.setScreen(new AltManagerScreen(screen))).dimensions(4, 4, 60, 20).build());
            }
        });
        ChestBotHud.init();
        DiscordRpc.start();
        Search.init();
        net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.register(
                (drawContext, tickCounter) -> {
                    ChestBotHud.render(drawContext, MinecraftClient.getInstance());
                    dev.chestbot.hud.HudManager.getInstance().render(drawContext);
                });
        WorldRenderEvents.AFTER_ENTITIES.register(Esp::render);
        WorldRenderEvents.AFTER_ENTITIES.register(ctx -> renderTimers(MinecraftClient.getInstance(), ctx.matrixStack(), ctx.camera(), ctx.consumers()));
    }

    // ---------- таймеры над сундуками ----------

    private static String fmt(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        return String.format("%d:%02d", s / 60, s % 60);
    }

    private void renderTimers(MinecraftClient client, MatrixStack m, Camera cam, net.minecraft.client.render.VertexConsumerProvider consumers) {
        if (!ChestBotConfig.chestTimers || client.world == null || m == null || consumers == null || labels.isEmpty()) return;
        long now = System.currentTimeMillis();
        Vec3d cp = cam.getPos();
        TextRenderer tr = client.textRenderer;
        for (BlockPos pos : labels) {
            Long ready = readyAt.get(pos);
            if (ready == null || ready <= now) continue;
            if (Vec3d.ofCenter(pos).squaredDistanceTo(cp) > LABEL_DISTANCE * LABEL_DISTANCE) continue;
            String text = "КД " + fmt(ready - now);
            m.push();
            m.translate(pos.getX() + 0.5 - cp.x, pos.getY() + 1.4 - cp.y, pos.getZ() + 0.5 - cp.z);
            m.multiply(cam.getRotation());
            m.scale(-0.025f, -0.025f, 0.025f);
            Matrix4f mat = m.peek().getPositionMatrix();
            tr.draw(text, -tr.getWidth(text) / 2f, 0f, Theme.argb(Theme.a(), 1f), false, mat, consumers,
                    TextRenderer.TextLayerType.NORMAL, 0x40000000, LightmapTextureManager.MAX_LIGHT_COORDINATE);
            m.pop();
        }
    }

    // ---------- основной цикл ----------

    private void onTick(MinecraftClient client) {
        while (menuKey.wasPressed()) {
            if (client.currentScreen == null) client.setScreen(new ChestBotConfigScreen());
        }
        while (auraKey.wasPressed()) {
            ChestBotConfig.aura = !ChestBotConfig.aura;
            ChestBotConfig.save();
            msg(client, ChestBotConfig.aura ? "KillAura: включена" : "KillAura: выключена");
        }
        while (toggleKey.wasPressed()) toggleBot(client);
        if (toggleRequest) {
            toggleRequest = false;
            toggleBot(client);
        }
        AutoChest.tick(client);
        // для меню: что сейчас делает бот
        boolean v2 = AutoChest.isRunning();
        running = state != State.OFF || v2;
        lootedNow = v2 ? AutoChest.lootedCount() : looted;
        phase = v2 ? "AutoChest" : switch (state) {
            case OFF -> "выключен"; case SCAN -> "ищет сундук"; case WALK -> "идёт к сундуку";
            case OPEN -> "открывает"; case LOOT -> "лутает"; case EAT -> "ест";
            case FLEE -> "убегает"; case HOME -> "возвращается домой"; case STASH -> "сдаёт лут в эндер";
        };
        if (client.world == null) {
            readyAt.clear();
            labels.clear();
            serverTimed.clear();
            if (state != State.OFF && state != State.HOME && state != State.STASH) state = State.OFF;
            return;
        } else {
            if (client.world != lastWorld) { // сменился мир/сервер: старые таймеры не нужны
                lastWorld = client.world;
                readyAt.clear(); labels.clear(); serverTimed.clear(); skipped.clear();
                worldChangedTick = tickCount;
            }
            long now = System.currentTimeMillis();
            readyAt.values().removeIf(t -> t <= now);
            labels.removeIf(p -> !readyAt.containsKey(p));
            serverTimed.removeIf(p -> !readyAt.containsKey(p));
            if (ChestBotConfig.serverTimers && client.player != null && client.world.getTime() % 10 == 0) scanHolograms(client);
        }
        tickCount++;
        KillAura.tick(client);
        AutoBuy.tick(client);
        while (pearlKey.wasPressed()) Pearl.request();
        if (ChestBotConfig.noShake) {
            // NoShake: без покачивания камеры и без растяжки FOV при беге
            try {
                if (client.options.getBobView().getValue()) client.options.getBobView().setValue(false);
                if (client.options.getFovEffectScale().getValue() > 0.0) client.options.getFovEffectScale().setValue(0.0);
            } catch (Throwable ignored) { }
        }
        while (freecamKey.wasPressed()) Freecam.toggle(client);
        Freecam.tick(client);
        Zoom.tick(zoomKey.isPressed() && client.currentScreen == null);
        while (swapKey.wasPressed()) AutoSwap.request();
        AutoSwap.tick(client);
        AutoSwap.sprint(client);
        Pearl.tick(client);
        MaceHelper.tick(client);
        Esp.tick(client);
        Search.tick(client);
        AutoMine.tick(client);
        AuctionParser.tick(client);
        AutoSell.tick(client);
        triggerTick(client);

        // Смерть: респавн, /home и дальше лутать
        ClientPlayerEntity pl = client.player;
        if (pl != null && ChestBotConfig.homeOnDeath && state != State.HOME && (pl.isDead() || pl.getHealth() <= 0f)
                && (state != State.OFF || tickCount - safetyStopTick < 200)) {
            releaseKeys(client);
            state = State.HOME; homePhase = 1; homeTicks = 0;
        }
        if (state == State.HOME) { doHome(client); return; }
        if (state == State.STASH) { doStash(client); return; }

        if (state == State.OFF) return;

        ClientPlayerEntity p = client.player;
        if (p == null || client.interactionManager == null) { state = State.OFF; return; }

        // Ударили, а игрока рядом не видно (невидимка/ваниш/далеко): убегаем, а не стоим
        if (ChestBotConfig.fleePlayers && state != State.FLEE && p.getHealth() < lastHealth - 0.01f) {
            lastHealth = p.getHealth();
            AbstractClientPlayerEntity o = nearestPlayer(client, p, 12);
            Vec3d from = o != null ? o.getPos() : p.getPos().add(p.getRotationVector().multiply(2)); // не знаем откуда — бежим назад
            enterFlee(client, p, from, o != null ? o.getName().getString() : "невидимки", 120);
            return;
        }

        // Безопасность
        if (ChestBotConfig.stopOnDamage && state != State.FLEE && p.getHealth() < lastHealth - 0.01f) {
            safetyStop(client, "ChestBot: стоп, получен урон"); return;
        }
        if (ChestBotConfig.minHearts > 0 && state != State.FLEE && p.getHealth() < ChestBotConfig.minHearts * 2f) {
            safetyStop(client, "ChestBot: стоп, мало здоровья"); return;
        }
        lastHealth = p.getHealth();
        if (ChestBotConfig.wardenStop
                && !client.world.getEntitiesByType(EntityType.WARDEN, p.getBoundingBox().expand(24), w -> true).isEmpty()) {
            stop(client, "ChestBot: стоп, рядом Варден!"); return;
        }
        if (state != State.FLEE && (ChestBotConfig.fleePlayers || ChestBotConfig.playerStop)) {
            AbstractClientPlayerEntity o = nearestPlayer(client, p, ChestBotConfig.playerDistance);
            if (o != null) {
                if (ChestBotConfig.fleePlayers) {
                    enterFlee(client, p, o.getPos(), o.getName().getString() + (o.isInvisible() ? " (невидимка)" : ""), 0);
                } else {
                    stop(client, "ChestBot: стоп, рядом игрок " + o.getName().getString());
                }
                return;
            }
        }

        // Авто-еда (не во время открытия/лута)
        if (ChestBotConfig.autoEat && (state == State.SCAN || state == State.WALK) && p.getHungerManager().getFoodLevel() <= 14) {
            int slot = findFood(p);
            if (slot >= 0) {
                releaseKeys(client);
                prevSlot = p.getInventory().selectedSlot;
                p.getInventory().selectedSlot = slot;
                client.interactionManager.interactItem(p, Hand.MAIN_HAND);
                client.options.useKey.setPressed(true);
                eatTicks = 0;
                state = State.EAT;
                msg(client, "ChestBot: ем");
                return;
            }
        }

        switch (state) {
            case SCAN -> doScan(client, p);
            case WALK -> doWalk(client, p);
            case OPEN -> doOpen(client, p);
            case LOOT -> doLoot(client, p);
            case EAT -> doEat(client, p);
            case FLEE -> doFlee(client, p);
            default -> {}
        }
    }

    /** Вкл/выкл бота: новый AutoChest (chestV2) или старый конечный автомат. */
    private void toggleBot(MinecraftClient client) {
        if (AutoChest.isRunning()) { AutoChest.stop(client, "AutoChest: выключен"); return; }
        if (state != State.OFF) { stop(client, "ChestBot: выключен"); return; }
        if (client.player == null || client.world == null) return;
        if (ChestBotConfig.chestV2) AutoChest.start(client); else start(client);
    }

    private void start(MinecraftClient client) {
        if (client.player == null || client.world == null) return;
        skipped.clear();
        waitTicks = 0;
        looted = 0;
        lastHealth = client.player.getHealth();
        state = State.SCAN;
        msg(client, "ChestBot: включён (G — выключить)");
    }

    private void safetyStop(MinecraftClient client, String why) {
        safetyStopTick = tickCount;
        stop(client, why);
    }

    private void stop(MinecraftClient client, String why) {
        state = State.OFF;
        releaseKeys(client);
        msg(client, why);
    }

    private void msg(MinecraftClient client, String s) {
        if (client.player != null) client.player.sendMessage(Text.literal(s), true);
    }

    private void releaseKeys(MinecraftClient client) {
        client.options.forwardKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
        client.options.sprintKey.setPressed(false);
        client.options.useKey.setPressed(false);
        client.options.backKey.setPressed(false);
    }

    // ---------- смерть и /home ----------

    private void doHome(MinecraftClient client) {
        homeTicks++;
        ClientPlayerEntity p = client.player;
        if (p == null) return;
        switch (homePhase) {
            case 1 -> { // ждём респавна
                if (p.isDead() || p.getHealth() <= 0f) {
                    if (homeTicks % 20 == 10) { p.requestRespawn(); client.setScreen(null); }
                    return;
                }
                if (client.currentScreen instanceof DeathScreen) client.setScreen(null);
                msg(client, "ChestBot: возродился, сейчас /" + ChestBotConfig.homeCommand);
                homePhase = 2; homeTicks = 0;
            }
            case 2 -> { // немного ждём после респавна, потом пишем команду
                if (homeTicks < 40) return;
                p.networkHandler.sendChatCommand(ChestBotConfig.homeCommand);
                if (!ChestBotConfig.homeContinue) {
                    // по умолчанию после смерти бот выключается
                    homePhase = 0;
                    stop(client, "ChestBot: убит, написал /" + ChestBotConfig.homeCommand + " и выключился");
                    return;
                }
                homePhase = 3; homeTicks = 0;
            }
            case 3 -> { // ждём телепорт
                if (homeTicks < ChestBotConfig.homeWaitSec * 20) return;
                homePhase = 0;
                skipped.clear();
                waitTicks = 0;
                lastHealth = p.getHealth();
                state = State.SCAN;
                msg(client, "ChestBot: дома, продолжаю лутать");
            }
            default -> { homePhase = 0; state = State.OFF; }
        }
    }

    // ---------- сдать лут в эндер-сундук на другой анархии ----------

    /** Лимит или полный инвентарь: либо стоп, либо едем сдавать лут. */
    private void finish(MinecraftClient client, String why) {
        if (!ChestBotConfig.stashEnabled) { stop(client, why); return; }
        releaseKeys(client);
        if (client.player != null && containerScreen(client) != null) client.player.closeHandledScreen();
        String cmd = pickServer();
        msg(client, why + " — еду сдавать лут: /" + cmd);
        client.player.networkHandler.sendChatCommand(cmd);
        state = State.STASH; stashPhase = 1; stashTicks = 0; enderPos = null; path = null;
        worldChangedTick = -1;
    }

    /** Случайная анархия из списка. Можно писать диапазон: an500-520 → an500..an520. */
    private String pickServer() {
        String[] parts = ChestBotConfig.stashServers.split("[,;\\s]+");
        List<String> list = new ArrayList<>();
        for (String s : parts) if (!s.isBlank()) list.add(s.trim().replaceFirst("^/", ""));
        if (list.isEmpty()) return "an505";
        String pick = list.get(random.nextInt(list.size()));
        Matcher m = Pattern.compile("^(\\D*)(\\d+)-(\\d+)$").matcher(pick);
        if (m.find()) {
            int a = Integer.parseInt(m.group(2)), b = Integer.parseInt(m.group(3));
            int lo = Math.min(a, b), hi = Math.max(a, b);
            return m.group(1) + (lo + random.nextInt(hi - lo + 1));
        }
        return pick;
    }

    private void doStash(MinecraftClient client) {
        ClientPlayerEntity p = client.player;
        if (p == null || client.interactionManager == null) return;
        stashTicks++;
        switch (stashPhase) {
            case 1 -> { // ждём переход на другую анархию
                boolean switched = worldChangedTick > 0 && tickCount - worldChangedTick > 60; // мир сменился + 3 сек
                if (!switched && stashTicks < ChestBotConfig.stashWaitSec * 20L) return;
                stashPhase = 2; stashTicks = 0;
                if (!ChestBotConfig.enderCommand.isBlank()) {
                    p.networkHandler.sendChatCommand(ChestBotConfig.enderCommand.replaceFirst("^/", ""));
                } else {
                    enderPos = findEnderChest(client, p);
                    if (enderPos == null) { stop(client, "ChestBot: рядом нет эндер-сундука (укажи ender_command в конфиге)"); return; }
                    List<BlockPos> pp = PathFinder.find(client.world, p.getBlockPos(), Vec3d.ofCenter(enderPos), 8000);
                    if (pp == null) { stop(client, "ChestBot: не могу дойти до эндер-сундука"); return; }
                    setPath(p, pp);
                }
            }
            case 2 -> { // открываем эндер-сундук
                if (containerScreen(client) != null) { stashPhase = 3; stashSlot = 0; stashTicks = 0; return; }
                if (enderPos != null) {
                    Vec3d c = Vec3d.ofCenter(enderPos);
                    if (p.getEyePos().distanceTo(c) > 3.8) {
                        if (followPath(client, p, false) != 0) {
                            List<BlockPos> pp = PathFinder.find(client.world, p.getBlockPos(), c, 8000);
                            if (pp == null) { stop(client, "ChestBot: не могу дойти до эндер-сундука"); return; }
                            setPath(p, pp);
                        }
                        return;
                    }
                    releaseKeys(client);
                    if (stashTicks % 20 == 1) {
                        lookAt(p, c);
                        client.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(c, Direction.UP, enderPos, false));
                    }
                }
                if (stashTicks > 20 * 60) stop(client, "ChestBot: эндер-сундук не открылся");
            }
            case 3 -> { // перекладываем вещи из инвентаря
                HandledScreen<?> s = containerScreen(client);
                if (s == null) { stop(client, "ChestBot: эндер-сундук закрылся"); return; }
                ScreenHandler h = s.getScreenHandler();
                int n = 0;
                while (stashSlot < h.slots.size() && n < 6) {
                    Slot sl = h.slots.get(stashSlot++);
                    if (!(sl.inventory instanceof PlayerInventory) || !sl.hasStack()) continue;
                    int inv = sl.getIndex();
                    if (inv >= 36) continue;                                   // броня и вторая рука
                    if (ChestBotConfig.keepHotbar && inv < 9) continue;        // хотбар не трогаем
                    if (sl.getStack().contains(DataComponentTypes.FOOD)) continue; // еду оставляем
                    client.interactionManager.clickSlot(h.syncId, sl.id, 0, SlotActionType.QUICK_MOVE, p);
                    n++;
                }
                if (stashSlot >= h.slots.size()) {
                    p.closeHandledScreen();
                    stop(client, "ChestBot: лут сдан в эндер-сундук, бот выключен");
                }
            }
            default -> stop(client, "ChestBot: выключен");
        }
    }

    private BlockPos findEnderChest(MinecraftClient client, ClientPlayerEntity p) {
        BlockPos c = p.getBlockPos();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos q : BlockPos.iterate(c.add(-32, -12, -32), c.add(32, 12, 32))) {
            if (client.world.getBlockState(q).getBlock() != Blocks.ENDER_CHEST) continue;
            double d = q.getSquaredDistance(c);
            if (d < bestD) { bestD = d; best = q.toImmutable(); }
        }
        return best;
    }

    // ---------- триггер по мобам ----------
private int triggerDelay;
    private int trigReact = -1;
    private int sprintResetTicks = 0;
    private static final java.util.Random TRIG_RND = new java.util.Random();
    private boolean trigHitThisJump, trigDescending;
    private double trigLastY;
    private int trigAir;
    private boolean middleWasDown;

    /** Друзья: колёсико (средняя кнопка) по игроку добавляет/убирает его из друзей. */
    private void friendClick(MinecraftClient client) {
        if (ChestBotConfig.pearlMiddle) return;
        boolean down = client.options.pickItemKey.isPressed();
        if (down && !middleWasDown && client.currentScreen == null
                && client.targetedEntity instanceof net.minecraft.entity.player.PlayerEntity pe) {
            String n = pe.getName().getString();
            msg(client, ChestBotConfig.toggleFriend(n) ? "ChestBot: " + n + " теперь друг" : "ChestBot: " + n + " убран из друзей");
        }
        middleWasDown = down;
    }

    /** Легитный TriggerBot: бьёт цель под прицелом по заряду оружия и настройкам критов. */
    private void triggerTick(MinecraftClient client) {
        friendClick(client);
        ClientPlayerEntity p = client.player;
        if (p != null) trackJump(p);
        if (p == null || client.interactionManager == null || client.getNetworkHandler() == null) {
            resetTriggerState();
            return;
        }

        if (p.isOnGround()) {
            trigHitThisJump = false;
        }

        if (ChestBotConfig.aura || (!ChestBotConfig.triggerMobs && !ChestBotConfig.triggerPlayers)) {
            resetTriggerState();
            return;
        }

        if (client.currentScreen != null || p.isUsingItem() || p.isSpectator() || !p.isAlive()) {
            resetTriggerState();
            return;
        }

        // Проверяем, что прицел действительно наведён на сущность (защита от ударов сквозь блоки)
        if (client.crosshairTarget == null || client.crosshairTarget.getType() != net.minecraft.util.hit.HitResult.Type.ENTITY) {
            resetTriggerState();
            return;
        }

        Entity e = ((net.minecraft.util.hit.EntityHitResult) client.crosshairTarget).getEntity();
        boolean ok = false;
        if (e instanceof net.minecraft.entity.player.PlayerEntity pe) {
            ok = ChestBotConfig.triggerPlayers && !pe.isSpectator() && !pe.isCreative()
                    && !ChestBotConfig.isFriend(pe.getName().getString()) && !p.isTeammate(pe);
        } else if (e instanceof net.minecraft.entity.mob.Monster) {
            ok = ChestBotConfig.triggerMobs;
        }

        if (!ok || !e.isAlive() || e.isRemoved()) {
            resetTriggerState();
            return;
        }

        // Рандомизация времени реакции (1–3 тика после наведения на хитбокс)
        if (trigReact < 0) {
            trigReact = 1 + TRIG_RND.nextInt(3);
        }
        if (trigReact > 0) {
            trigReact--;
            return;
        }

        // Точная дистанция от глаз до ближайшей точки хитбокса (не выше 3.0)
        double maxDist = Math.min(3.0, ChestBotConfig.triggerRange / 10.0);
        if (getDistanceToBox(p.getEyePos(), e.getBoundingBox()) > maxDist) {
            return;
        }

        // Рандомизация кулдауна (0.91 - 0.96, чтобы не бить в один и тот же тик)
        float baseCharge = Math.max(0.90f, ChestBotConfig.auraCharge / 100f);
        float need = Math.min(0.98f, baseCharge + (TRIG_RND.nextFloat() - 0.5f) * 0.04f);
        if (p.getAttackCooldownProgress(0.5f) < need) {
            return;
        }

        boolean wantCrit = false;
        if (ChestBotConfig.onlyCrits && canCritAtAll(p) && !p.isInsideWaterOrBubbleColumn()) {
            if (p.isOnGround()) {
                if (ChestBotConfig.critJump && !client.options.jumpKey.isPressed()) {
                    p.jump();
                }
                return;
            }
            // Ждём реального падения (fallDistance > 0.08f гарантирует крит)
            if (trigHitThisJump || !trigDescending) {
                return;
            }
            wantCrit = true;
        } else {
            if (triggerDelay < 1 + TRIG_RND.nextInt(2)) {
                triggerDelay++;
                return;
            }
        }

        // Легитный сброс спринта (1 тик без отправки сырых C2S пакетов)
        if (wantCrit && p.isSprinting()) {
            client.options.sprintKey.setPressed(false);
            p.setSprinting(false);
            sprintResetTicks = 1;
            return; // Бьём на следующий тик, когда остановка спринта уже применена
        }

        triggerDelay = 0;
        client.interactionManager.attackEntity(p, e);
        p.swingHand(Hand.MAIN_HAND);
        trigHitThisJump = true;

        // Восстанавливаем кнопку спринта, если игрок держит W
        if (sprintResetTicks > 0) {
            sprintResetTicks = 0;
            if (client.options.forwardKey.isPressed()) {
                client.options.sprintKey.setPressed(true);
            }
        }
    }

    private void resetTriggerState() {
        triggerDelay = 0;
        trigReact = -1;
        sprintResetTicks = 0;
    }

    /** Вычисляет расстояние от точки глаз до ближайшей точки AABB хитбокса цели. */
    private double getDistanceToBox(net.minecraft.util.math.Vec3d eyePos, net.minecraft.util.math.Box box) {
        double cx = net.minecraft.util.math.MathHelper.clamp(eyePos.x, box.minX, box.maxX);
        double cy = net.minecraft.util.math.MathHelper.clamp(eyePos.y, box.minY, box.maxY);
        double cz = net.minecraft.util.math.MathHelper.clamp(eyePos.z, box.minZ, box.maxZ);
        return eyePos.distanceTo(new net.minecraft.util.math.Vec3d(cx, cy, cz));
    }

    /** Проверяет, возможен ли крит в текущем состоянии игрока. */
    static boolean canCritAtAll(ClientPlayerEntity p) {
        return !p.isTouchingWater() && !p.isInLava() && !p.isClimbing() && !p.hasVehicle()
                && !p.getAbilities().flying
                && !p.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.BLINDNESS)
                && !p.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.LEVITATION)
                && !p.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.SLOW_FALLING);
    }

    /** Следим за прыжком сами: на клиенте fallDistance ненадёжен. */
    private void trackJump(ClientPlayerEntity p) {
        double dy = p.getY() - trigLastY;
        trigLastY = p.getY();
        if (p.isOnGround()) { trigHitThisJump = false; trigAir = 0; } else trigAir++;
        trigDescending = !p.isOnGround() && trigAir >= 2 && dy < -0.03 && p.getVelocity().y < 0;
    }


    // ---------- игроки ----------

    private AbstractClientPlayerEntity nearestPlayer(MinecraftClient client, ClientPlayerEntity p, double dist) {
        AbstractClientPlayerEntity best = null;
        double bestD = dist * dist;
        for (AbstractClientPlayerEntity o : client.world.getPlayers()) {
            if (o == p || o.isSpectator()) continue;
            double d = o.squaredDistanceTo(p);
            if (d < bestD) { bestD = d; best = o; }
        }
        return best;
    }

    private void enterFlee(MinecraftClient client, ClientPlayerEntity p, Vec3d from, String who, int minTicks) {
        if (containerScreen(client) != null) p.closeHandledScreen();
        if (state == State.EAT) { client.options.useKey.setPressed(false); p.getInventory().selectedSlot = prevSlot; }
        releaseKeys(client);
        fleeTicks = 0;
        fleeFrom = from;
        fleeUntil = tickCount + minTicks;
        state = State.FLEE;
        msg(client, "ChestBot: убегаю от " + who);
        makeFleePath(client, p, from);
    }

    private boolean makeFleePath(MinecraftClient client, ClientPlayerEntity p, Vec3d from) {
        Vec3d away = p.getPos().subtract(from);
        away = new Vec3d(away.x, 0, away.z);
        if (away.lengthSquared() < 0.01) away = new Vec3d(1, 0, 0);
        away = away.normalize();
        // пробуем прямо от игрока, потом под углом 45° и 90°, если туда не пройти
        double[] angles = {0, 45, -45, 90, -90};
        for (double a : angles) {
            double r = Math.toRadians(a);
            Vec3d dir = new Vec3d(away.x * Math.cos(r) - away.z * Math.sin(r), 0, away.x * Math.sin(r) + away.z * Math.cos(r));
            Vec3d goal = p.getPos().add(dir.multiply(24)).add(0, 1.62, 0);
            List<BlockPos> pp = PathFinder.findBest(client.world, p.getBlockPos(), goal, 3000);
            if (pp != null && pp.size() >= 4) {
                setPath(p, pp);
                return true;
            }
        }
        return false;
    }

    private void doFlee(MinecraftClient client, ClientPlayerEntity p) {
        // невидимые игроки тоже в списке: сервер присылает их позицию, просто их не рисует
        AbstractClientPlayerEntity o = nearestPlayer(client, p, ChestBotConfig.playerDistance + 10);
        if (o != null) fleeFrom = o.getPos();
        if (o == null && tickCount >= fleeUntil) {
            releaseKeys(client);
            msg(client, "ChestBot: оторвался, продолжаю лутать");
            state = State.SCAN;
            return;
        }
        fleeTicks++;
        if (path == null || idx >= path.size() || fleeTicks % 30 == 0) {
            if (!makeFleePath(client, p, fleeFrom)) {
                // некуда бежать по пути: просто бежим от игрока
                Vec3d away = p.getPos().subtract(fleeFrom);
                p.setYaw((float) (MathHelper.atan2(away.z, away.x) * 57.29577951308232) - 90f);
                client.options.forwardKey.setPressed(true);
                client.options.sprintKey.setPressed(true);
                p.setSprinting(true);
                client.options.jumpKey.setPressed(p.horizontalCollision && p.isOnGround());
                return;
            }
        }
        if (followPath(client, p, true) == -1) makeFleePath(client, p, fleeFrom);
    }

    private int findFood(ClientPlayerEntity p) {
        int best = -1, bestCount = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (st.isEmpty() || !st.contains(DataComponentTypes.FOOD) || BAD_FOOD.contains(st.getItem())) continue;
            if (st.getCount() > bestCount) { best = i; bestCount = st.getCount(); }
        }
        return best;
    }

    private void doEat(MinecraftClient client, ClientPlayerEntity p) {
        eatTicks++;
        boolean done = (eatTicks > 5 && !p.isUsingItem()) || eatTicks > 80;
        if (!done) { client.options.useKey.setPressed(true); return; }
        client.options.useKey.setPressed(false);
        if (p.getHungerManager().getFoodLevel() <= 14 && eatTicks <= 80 && findFood(p) >= 0) {
            // ещё голоден: ещё кусок
            int slot = findFood(p);
            p.getInventory().selectedSlot = slot;
            client.interactionManager.interactItem(p, Hand.MAIN_HAND);
            client.options.useKey.setPressed(true);
            eatTicks = 0;
            return;
        }
        p.getInventory().selectedSlot = prevSlot;
        state = State.SCAN;
    }

    // ---------- состояния ----------

    private void doScan(MinecraftClient client, ClientPlayerEntity p) {
        if (waitTicks > 0) { waitTicks--; return; }
        if (p.getInventory().getEmptySlot() == -1) { finish(client, "ChestBot: инвентарь полон"); return; }

        List<BlockPos> cands = candidates(client, p);
        if (cands.isEmpty()) {
            long now = System.currentTimeMillis();
            long soonest = Long.MAX_VALUE;
            for (long t : readyAt.values()) soonest = Math.min(soonest, t);
            if (soonest == Long.MAX_VALUE) { stop(client, "ChestBot: сундуки рядом закончились"); return; }
            msg(client, "ChestBot: жду КД, ближайший сундук через " + fmt(soonest - now));
            waitTicks = 20; // перепроверяем раз в секунду
            return;
        }
        if (ChestBotConfig.smartRoute) {
            // считаем реальный путь до нескольких ближайших и берём самый короткий
            BlockPos bestT = null;
            List<BlockPos> bestP = null;
            double bestLen = Double.MAX_VALUE;
            for (int i = 0; i < Math.min(SMART_CANDIDATES, cands.size()); i++) {
                BlockPos c = cands.get(i);
                List<BlockPos> pp = PathFinder.find(client.world, p.getBlockPos(), Vec3d.ofCenter(c), 5000);
                if (pp == null) { skipped.add(c); continue; }
                double len = pathLength(p.getBlockPos(), pp);
                if (len < bestLen) { bestLen = len; bestT = c; bestP = pp; }
            }
            if (bestT == null) return; // все кандидаты недостижимы, на следующем тике возьмём следующих
            target = bestT; path = bestP;
        } else {
            target = cands.get(0);
            path = PathFinder.find(client.world, p.getBlockPos(), Vec3d.ofCenter(target), 8000);
            if (path == null) { skipped.add(target); return; }
        }
        repaths = 0;
        setPath(p, path);
        state = State.WALK;
    }

    private void setPath(ClientPlayerEntity p, List<BlockPos> pp) {
        path = pp; pathStart = p.getBlockPos(); idx = 0; stuck = 0; recenter = 0; bumps = 0; lastPos = p.getPos();
    }

    private void doWalk(MinecraftClient client, ClientPlayerEntity p) {
        if (!isContainer(client.world.getBlockState(target).getBlock())) { // сундук сломали
            releaseKeys(client); state = State.SCAN; return;
        }
        if (p.getEyePos().distanceTo(Vec3d.ofCenter(target)) < 3.8) {
            releaseKeys(client); ticks = 0; state = State.OPEN; return;
        }
        int r = followPath(client, p, ChestBotConfig.sprint);
        if (r == 1) { skipped.add(target); state = State.SCAN; return; }
        if (r == -1) {
            if (++repaths > 2) { skipped.add(target); state = State.SCAN; return; }
            List<BlockPos> pp = PathFinder.find(client.world, p.getBlockPos(), Vec3d.ofCenter(target), 8000);
            if (pp == null) { skipped.add(target); state = State.SCAN; return; }
            setPath(p, pp);
        }
    }

    private static boolean sameStep(BlockPos a, BlockPos b, BlockPos c) {
        return b.getX() - a.getX() == c.getX() - b.getX() && b.getZ() - a.getZ() == c.getZ() - b.getZ()
                && a.getY() == b.getY() && b.getY() == c.getY();
    }

    /**
     * Идём по пути. 0 = идём, 1 = путь кончился, -1 = застряли (нужен новый путь).
     * Если упёрлись в стену, отходим в центр предыдущей клетки и пробуем снова, а не трёмся об угол.
     */
    private int followPath(MinecraftClient client, ClientPlayerEntity p, boolean wantSprint) {
        if (path == null || idx >= path.size()) { releaseKeys(client); return 1; }

        if (p.getPos().squaredDistanceTo(lastPos) < 0.0004) stuck++; else stuck = 0;
        lastPos = p.getPos();
        if (stuck > 40) { stuck = 0; releaseKeys(client); return -1; }

        BlockPos next = path.get(idx);
        double dx = next.getX() + 0.5 - p.getX();
        double dz = next.getZ() + 0.5 - p.getZ();
        if (dx * dx + dz * dz < 0.12 && Math.abs(p.getY() - next.getY()) < 1.2) {
            idx++; bumps = 0; recenter = 0;
            return 0;
        }

        boolean up = next.getY() > p.getBlockY();
        // упёрлись в стену там, где прыгать не нужно: отходим в центр прошлой клетки
        if (p.horizontalCollision && !up && recenter == 0 && p.isOnGround()) {
            recenter = 10;
            if (++bumps > 4) { releaseKeys(client); return -1; }
        }
        double tx = dx, tz = dz;
        if (recenter > 0) {
            recenter--;
            BlockPos prev = idx > 0 ? path.get(idx - 1) : pathStart;
            tx = prev.getX() + 0.5 - p.getX();
            tz = prev.getZ() + 0.5 - p.getZ();
            if (tx * tx + tz * tz < 0.03) { recenter = 0; tx = dx; tz = dz; }
        }

        p.setYaw((float) (MathHelper.atan2(tz, tx) * 57.29577951308232) - 90f);
        p.setPitch(0f);
        client.options.forwardKey.setPressed(true);

        // бег только на прямых участках, чтобы не влетать в углы на поворотах
        boolean straight = idx + 2 < path.size() && sameStep(next, path.get(idx + 1), path.get(idx + 2));
        boolean run = wantSprint && recenter == 0 && straight && p.getHungerManager().getFoodLevel() > 6;
        client.options.sprintKey.setPressed(run);
        p.setSprinting(run);

        client.options.jumpKey.setPressed(p.isOnGround() && (up || (stuck > 8 && recenter == 0)));
        return 0;
    }

    /** Открытый экран контейнера (сундук, бочка, шалкер), но не свой инвентарь. */
    private static HandledScreen<?> containerScreen(MinecraftClient client) {
        if (client.currentScreen instanceof HandledScreen<?> hs && !(hs instanceof InventoryScreen)) return hs;
        return null;
    }

    private void lookAt(ClientPlayerEntity p, Vec3d c) {
        Vec3d d = c.subtract(p.getEyePos());
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        p.setYaw((float) (MathHelper.atan2(d.z, d.x) * 57.29577951308232) - 90f);
        p.setPitch((float) -(MathHelper.atan2(d.y, h) * 57.29577951308232));
    }

    private void doOpen(MinecraftClient client, ClientPlayerEntity p) {
        releaseKeys(client);
        if (containerScreen(client) != null) { lootSlot = 0; lootTick = 0; state = State.LOOT; return; }
        if (!isContainer(client.world.getBlockState(target).getBlock())) { state = State.SCAN; return; }
        Vec3d c = Vec3d.ofCenter(target);
        long now = System.currentTimeMillis();
        Long ready = readyAt.get(target);

        // пришли заранее: стоим у сундука и ждём конца таймера
        if (ready != null && ready > now) {
            lookAt(p, c);
            long left = ready - now;
            if (left > (ChestBotConfig.aheadSeconds + 30) * 1000L) { state = State.SCAN; return; } // таймер вырос, идём к другим
            if (client.world.getTime() % 20 == 0) msg(client, "ChestBot: жду у сундука " + fmt(left));
            ticks = 0;
            return;
        }

        boolean server = serverTimed.contains(target);
        int every = server ? 10 : 20;
        int limit = server ? 160 : 60; // серверный сундук может открыться с задержкой: пробуем ~8 сек
        if (ticks % every == 1) {
            lookAt(p, c);
            client.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(c, Direction.UP, target, false));
        }
        if (++ticks > limit) { skipped.add(target); state = State.SCAN; } // не открылся (запривачен, закрыт сверху или лаг)
    }

    private void doLoot(MinecraftClient client, ClientPlayerEntity p) {
        HandledScreen<?> s = containerScreen(client);
        if (s == null) { skipped.add(target); state = State.SCAN; return; }
        if (!ChestBotConfig.fastLoot && (lootTick++ % ChestBotConfig.lootDelay != 0)) return;
        ScreenHandler h = s.getScreenHandler();
        int size = h.slots.size();
        int perTick = ChestBotConfig.fastLoot ? 9 : 1;
        int n = 0;
        while (lootSlot < size && n < perTick) {
            Slot sl = h.slots.get(lootSlot);
            ItemStack st = sl.getStack();
            if (!(sl.inventory instanceof PlayerInventory) && !st.isEmpty()
                    && !(ChestBotConfig.skipJunk && JUNK.contains(st.getItem()))) {
                client.interactionManager.clickSlot(h.syncId, sl.id, 0, SlotActionType.QUICK_MOVE, p);
                n++;
            }
            lootSlot++;
        }
        if (lootSlot >= size || p.getInventory().getEmptySlot() == -1) {
            p.closeHandledScreen();
            startCooldown(client, target);
            state = State.SCAN;
            looted++;
            if (ChestBotConfig.maxChests > 0 && looted >= ChestBotConfig.maxChests) {
                finish(client, "ChestBot: залутано сундуков: " + looted);
            }
        }
    }

    // ---------- таймеры с голограмм сервера ----------

    /** Секунды из текста вида 1:23, 01:02:03, 5м 10с, 30 сек, 2 min. -1 если времени нет. */
    static long parseSeconds(String raw) {
        String t = raw.replaceAll("§.", "");
        Matcher m = HMS.matcher(t);
        if (m.find()) return Long.parseLong(m.group(1)) * 3600 + Long.parseLong(m.group(2)) * 60 + Long.parseLong(m.group(3));
        m = MS.matcher(t);
        if (m.find()) return Long.parseLong(m.group(1)) * 60 + Long.parseLong(m.group(2));
        m = UNIT.matcher(t);
        long total = 0;
        boolean any = false;
        while (m.find()) {
            long v = Long.parseLong(m.group(1));
            String u = m.group(2).toLowerCase();
            if (u.startsWith("ч") || u.equals("h") || u.equals("час")) total += v * 3600;
            else if (u.startsWith("м") || u.equals("m")) total += v * 60;
            else total += v;
            any = true;
        }
        return any ? total : -1;
    }

    static String entityText(Entity e) {
        if (e instanceof DisplayEntity.TextDisplayEntity td) {
            net.minecraft.text.Text tx = td.getText();
            return tx == null ? null : tx.getString();
        }
        if (e.hasCustomName() && e.getCustomName() != null) return e.getCustomName().getString();
        return null;
    }

    /** Ищем голограммы с таймером над сундуками/шалкерами и запоминаем, когда они откроются. */
    private void scanHolograms(MinecraftClient client) {
        long now = System.currentTimeMillis();
        Vec3d me = client.player.getPos();
        double r = ChestBotConfig.radius + 8;
        for (Entity e : client.world.getEntities()) {
            if (e == client.player || e instanceof net.minecraft.entity.player.PlayerEntity) continue;
            if (e.getPos().squaredDistanceTo(me) > r * r) continue;
            String txt = entityText(e);
            if (txt == null || txt.isEmpty()) continue;
            long sec = parseSeconds(txt);
            if (sec < 0) continue;
            BlockPos box = containerBelow(client, e.getPos());
            if (box == null) continue;
            if (sec == 0) { readyAt.remove(box); serverTimed.add(box); continue; }
            long until = now + sec * 1000L;
            serverTimed.add(box);
            setTimer(client, box, until);
        }
    }

    /** Ближайший контейнер под голограммой (до 4 блоков вниз, ±1 по сторонам). */
    private BlockPos containerBelow(MinecraftClient client, Vec3d pos) {
        BlockPos base = BlockPos.ofFloored(pos);
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int dy = 0; dy <= 4; dy++) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            BlockPos q = base.add(dx, -dy, dz);
            if (!isContainer(client.world.getBlockState(q).getBlock())) continue;
            double d = Vec3d.ofCenter(q).squaredDistanceTo(pos.x, Vec3d.ofCenter(q).y, pos.z) + dy * 0.01;
            if (d < bestD) { bestD = d; best = q.toImmutable(); }
        }
        return best;
    }

    // ---------- вспомогательное ----------

    private boolean isContainer(Block b) {
        if (b == Blocks.TRAPPED_CHEST) return ChestBotConfig.lootTrapped;
        if (b instanceof ChestBlock) return ChestBotConfig.lootChests;
        if (b instanceof BarrelBlock) return ChestBotConfig.lootBarrels;
        if (b instanceof ShulkerBoxBlock) return ChestBotConfig.lootShulkers;
        return false;
    }

    private static double pathLength(BlockPos from, List<BlockPos> path) {
        double len = 0;
        BlockPos prev = from;
        for (BlockPos q : path) { len += Math.sqrt(prev.getSquaredDistance(q)); prev = q; }
        return len;
    }

    /** Доступен ли сундук: готов сейчас или будет готов к тому моменту, как мы дойдём (+ запас). */
    private boolean available(BlockPos q, long now, BlockPos me) {
        if (skipped.contains(q)) return false;
        Long r = readyAt.get(q);
        if (r == null || r <= now) return true;
        long travel = (long) (Math.sqrt(q.getSquaredDistance(me)) / 4.0 * 1000); // ~4 блока/сек
        return r <= now + travel + ChestBotConfig.aheadSeconds * 1000L;
    }

    /** Все доступные сундуки в радиусе, от ближних к дальним. */
    private List<BlockPos> candidates(MinecraftClient client, ClientPlayerEntity p) {
        long now = System.currentTimeMillis();
        BlockPos c = p.getBlockPos();
        int r = ChestBotConfig.radius;
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos q : BlockPos.iterate(c.add(-r, -RADIUS_Y, -r), c.add(r, RADIUS_Y, r))) {
            if (!isContainer(client.world.getBlockState(q).getBlock())) continue;
            if (!available(q, now, c)) continue;
            out.add(q.toImmutable());
        }
        // сначала готовые сейчас, потом те, что вот-вот откроются; внутри — по расстоянию
        out.sort(Comparator.<BlockPos>comparingInt(q -> { Long t = readyAt.get(q); return t == null || t <= now ? 0 : 1; })
                .thenComparingDouble(q -> q.getSquaredDistance(c)));
        return out;
    }

    /** Ставим КД на сундук и на соседнюю половину двойного сундука; таймер рисуем один. */
    private void startCooldown(MinecraftClient client, BlockPos pos) {
        // если сервер сам показывает таймер, ждём его, а свой КД ставим только как запасной
        setTimer(client, pos, System.currentTimeMillis() + ChestBotConfig.cooldownSeconds * 1000L);
    }

    /** Ставим таймер на контейнер и на вторую половину двойного сундука; подпись рисуем одну. */
    private void setTimer(MinecraftClient client, BlockPos pos, long until) {
        readyAt.put(pos, until);
        labels.add(pos);
        Block self = client.world.getBlockState(pos).getBlock();
        if (!(self instanceof ChestBlock)) return;
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos n = pos.offset(d);
            if (client.world.getBlockState(n).getBlock() == self) {
                BlockPos ni = n.toImmutable();
                readyAt.put(ni, until);
                if (serverTimed.contains(pos)) serverTimed.add(ni);
                labels.remove(ni);
            }
        }
    }
}
