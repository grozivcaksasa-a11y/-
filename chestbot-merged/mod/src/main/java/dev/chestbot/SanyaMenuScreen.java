package dev.chestbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.ServerList;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Свой главный экран Sanya Client: слева кнопки, справа список серверов.
 * Список = серверы из обычного списка игры + свои из config/chestbot-servers.txt (строки «Имя=адрес»).
 * Серверы можно добавлять прямо здесь (поле внизу).
 */
public class SanyaMenuScreen extends Screen {
    private record Entry(String name, String ip, boolean custom) {}

    private final List<Entry> entries = new ArrayList<>();
    private int scroll;
    private TextFieldWidget nameField, ipField;
    private int listX, listY, listW, listH;
    private static final int ROW = 26;

    public SanyaMenuScreen() {
        super(Text.literal("Sanya Client"));
    }

    private static Path file() {
        return MinecraftClient.getInstance().runDirectory.toPath().resolve("config").resolve("chestbot-servers.txt");
    }

    private void load() {
        entries.clear();
        try {
            Path f = file();
            if (Files.exists(f)) {
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    line = line.trim();
                    int eq = line.indexOf('=');
                    if (line.isEmpty() || line.startsWith("#") || eq <= 0) continue;
                    entries.add(new Entry(line.substring(0, eq).trim(), line.substring(eq + 1).trim(), true));
                }
            }
        } catch (IOException ignored) { }
        try {
            ServerList sl = new ServerList(this.client);
            sl.loadFile();
            for (int i = 0; i < sl.size(); i++) {
                ServerInfo si = sl.get(i);
                boolean dup = false;
                for (Entry e : entries) if (e.ip().equalsIgnoreCase(si.address)) dup = true;
                if (!dup) entries.add(new Entry(si.name, si.address, false));
            }
        } catch (Throwable ignored) { }
    }

    private void saveCustom() {
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            StringBuilder sb = new StringBuilder("# Имя=адрес, по одному серверу в строке\n");
            for (Entry e : entries) if (e.custom()) sb.append(e.name()).append('=').append(e.ip()).append('\n');
            Files.writeString(f, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException ignored) { }
    }

    @Override
    protected void init() {
        load();
        int bx = 30, bw = 150, y = this.height / 2 - 70;
        addDrawableChild(ButtonWidget.builder(Text.literal("Одиночная игра"), b -> client.setScreen(new SelectWorldScreen(this)))
                .dimensions(bx, y, bw, 22).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Сетевая игра"), b -> client.setScreen(new MultiplayerScreen(this)))
                .dimensions(bx, y + 26, bw, 22).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Меню чита"), b -> client.setScreen(new ChestBotConfigScreen()))
                .dimensions(bx, y + 52, bw, 22).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Альты"), b -> client.setScreen(new AltManagerScreen(this)))
                .dimensions(bx, y + 78, bw, 22).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Настройки"), b -> client.setScreen(new OptionsScreen(this, client.options)))
                .dimensions(bx, y + 104, bw, 22).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Выход"), b -> client.scheduleStop())
                .dimensions(bx, y + 130, bw, 22).build());

        listX = bx + bw + 30;
        listW = Math.max(160, this.width - listX - 30);
        listY = 60;
        listH = this.height - listY - 60;

        nameField = new TextFieldWidget(textRenderer, listX, this.height - 44, 90, 20, Text.literal("Имя"));
        nameField.setPlaceholder(Text.literal("Название"));
        ipField = new TextFieldWidget(textRenderer, listX + 96, this.height - 44, Math.max(80, listW - 96 - 84), 20, Text.literal("Адрес"));
        ipField.setPlaceholder(Text.literal("адрес сервера"));
        addDrawableChild(nameField);
        addDrawableChild(ipField);
        addDrawableChild(ButtonWidget.builder(Text.literal("Добавить"), b -> addServer())
                .dimensions(listX + listW - 80, this.height - 44, 80, 20).build());
    }

    private void addServer() {
        String ip = ipField.getText().trim();
        String name = nameField.getText().trim();
        if (ip.isEmpty()) return;
        if (name.isEmpty()) name = ip;
        entries.add(new Entry(name.replace('=', '-'), ip, true));
        saveCustom();
        nameField.setText("");
        ipField.setText("");
    }

    private void connect(Entry e) {
        ServerAddress addr = ServerAddress.parse(e.ip());
        ServerInfo info = new ServerInfo(e.name(), e.ip(), ServerInfo.ServerType.OTHER);
        ConnectScreen.connect(this, client, addr, info, false, null);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (mx >= listX && mx <= listX + listW && my >= listY && my <= listY + listH) {
            int idx = (int) ((my - listY + scroll) / ROW);
            if (idx >= 0 && idx < entries.size()) {
                Entry e = entries.get(idx);
                // крестик справа удаляет свой сервер
                if (button == 1 || (e.custom() && mx >= listX + listW - 22)) {
                    if (e.custom()) {
                        entries.remove(idx);
                        saveCustom();
                    }
                } else {
                    connect(e);
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmount, double vAmount) {
        int max = Math.max(0, entries.size() * ROW - listH);
        scroll = Math.max(0, Math.min(max, scroll - (int) (vAmount * 18)));
        return true;
    }

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        long now = System.currentTimeMillis();
        ctx.fillGradient(0, 0, this.width, this.height, 0xFF050507, 0xFF0D0A14);
        // мягкая цветная полоса сверху, под тему чита
        for (int x = 0; x < this.width; x += 2) {
            ctx.fill(x, 0, x + 2, 3, Theme.argb(Theme.wave(x / 60f, now), 1f));
        }
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta);
        long now = System.currentTimeMillis();
        ctx.drawText(textRenderer, Text.literal("Sanya Client").setStyle(Theme.FONT), 30, this.height / 2 - 110, 0xFFFFFFFF, false);
        ctx.drawText(textRenderer, Text.literal("Minecraft 1.21.4"), 30, this.height / 2 - 96, 0xFF8F87A3, false);

        ctx.drawText(textRenderer, Text.literal("Серверы"), listX, listY - 16, 0xFFFFFFFF, false);
        Theme.panel(ctx, listX - 6, listY - 6, listX + listW + 6, listY + listH + 6, 0.9f, now);

        ctx.enableScissor(listX, listY, listX + listW, listY + listH);
        for (int i = 0; i < entries.size(); i++) {
            int y = listY + i * ROW - scroll;
            if (y + ROW < listY || y > listY + listH) continue;
            Entry e = entries.get(i);
            boolean hover = mouseX >= listX && mouseX <= listX + listW && mouseY >= y && mouseY < y + ROW - 2
                    && mouseY >= listY && mouseY <= listY + listH;
            ctx.fill(listX, y, listX + listW, y + ROW - 2, hover ? 0x55FFFFFF : 0x33FFFFFF);
            ctx.fill(listX, y, listX + 2, y + ROW - 2, Theme.argb(Theme.wave(i * 0.4f, now), 1f));
            ctx.drawText(textRenderer, Text.literal(e.name()), listX + 8, y + 4, 0xFFFFFFFF, false);
            ctx.drawText(textRenderer, Text.literal(e.ip()), listX + 8, y + 14, 0xFF8F87A3, false);
            if (e.custom()) ctx.drawText(textRenderer, Text.literal("✕"), listX + listW - 14, y + 8, 0xFFFF6B6B, false);
        }
        ctx.disableScissor();
        if (entries.isEmpty()) {
            ctx.drawText(textRenderer, Text.literal("Список пуст — добавь сервер внизу"), listX + 8, listY + 8, 0xFF8F87A3, false);
        }
        super.render(ctx, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}
