package dev.chestbot;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Экран альт-менеджера: список ников, добавить / войти / удалить / случайный ник. */
public class AltManagerScreen extends Screen {
    private static final int PAGE = 8;

    private final Screen parent;
    private TextFieldWidget field;
    private String selected;
    private String status = "";
    private int page = 0;

    public AltManagerScreen(Screen parent) {
        super(Text.literal("Альт-менеджер"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int top = Math.max(30, this.height / 2 - 110);
        String keep = field == null ? "" : field.getText();

        field = new TextFieldWidget(this.textRenderer, cx - 100, top, 200, 20, Text.literal("Ник"));
        field.setMaxLength(16);
        field.setText(keep);
        field.setPlaceholder(Text.literal("Новый ник (3-16, A-Z 0-9 _)"));
        addDrawableChild(field);

        addDrawableChild(ButtonWidget.builder(Text.literal("Добавить"), b -> {
            String n = field.getText().trim();
            if (AltManager.add(n)) { status = "§aДобавлен " + n; field.setText(""); selected = n; }
            else status = AltManager.valid(n) ? "§eУже есть в списке" : "§cНик: 3-16 символов, только A-Z 0-9 _";
            clearAndInit();
        }).dimensions(cx - 100, top + 24, 98, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Случайный"), b -> {
            field.setText(AltManager.randomNick());
        }).dimensions(cx + 2, top + 24, 98, 20).build());

        // список
        int max = AltManager.ALTS.size();
        int pages = Math.max(1, (max + PAGE - 1) / PAGE);
        page = Math.max(0, Math.min(page, pages - 1));
        int y = top + 54;
        for (int i = page * PAGE; i < Math.min(max, page * PAGE + PAGE); i++) {
            String n = AltManager.ALTS.get(i);
            boolean sel = n.equals(selected);
            boolean cur = n.equals(this.client.getSession().getUsername());
            String label = (sel ? "§d» " : "") + n + (cur ? " §a(сейчас)" : "");
            addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> { selected = n; clearAndInit(); })
                    .dimensions(cx - 100, y, 200, 18).build());
            y += 20;
        }
        if (pages > 1) {
            addDrawableChild(ButtonWidget.builder(Text.literal("<"), b -> { page--; clearAndInit(); })
                    .dimensions(cx - 100, y, 30, 18).build());
            addDrawableChild(ButtonWidget.builder(Text.literal(">"), b -> { page++; clearAndInit(); })
                    .dimensions(cx + 70, y, 30, 18).build());
        }

        int by = top + 54 + PAGE * 20 + 24;
        addDrawableChild(ButtonWidget.builder(Text.literal("Войти"), b -> {
            String n = selected != null ? selected : field.getText().trim();
            if (!AltManager.valid(n)) { status = "§cВыбери ник из списка или впиши новый"; return; }
            AltManager.login(n);
            status = "§aТеперь ты " + n;
            clearAndInit();
        }).dimensions(cx - 100, by, 65, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Удалить"), b -> {
            if (selected != null) { AltManager.remove(selected); status = "§eУдалён " + selected; selected = null; clearAndInit(); }
        }).dimensions(cx - 32, by, 64, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Назад"), b -> this.close())
                .dimensions(cx + 35, by, 65, 20).build());
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int cx = this.width / 2;
        int top = Math.max(30, this.height / 2 - 110);
        ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Альт-менеджер").setStyle(Theme.TITLE),
                cx, top - 24, Theme.argb(Theme.a(), 1f));
        ctx.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("Сейчас: " + this.client.getSession().getUsername()).setStyle(Theme.FONT),
                cx, top - 12, 0xFFBBBBC4);
        if (AltManager.ALTS.isEmpty()) {
            ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Список пуст — добавь ник").setStyle(Theme.FONT),
                    cx, top + 60, 0xFF8C8C96);
        }
        int by = top + 54 + PAGE * 20 + 24;
        if (!status.isEmpty()) ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal(status), cx, by + 26, 0xFFFFFFFF);
        ctx.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("Только для серверов без лицензии (пиратские). Ник меняется до перезапуска игры.").setStyle(Theme.FONT),
                cx, by + 40, 0xFF8C8C96);
    }

    @Override
    public void close() {
        this.client.setScreen(parent);
    }
}
